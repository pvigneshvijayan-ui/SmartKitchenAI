import { createPublicKey, createVerify, timingSafeEqual } from 'node:crypto';

const CERTS = 'https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com';
const b64 = (s) => JSON.parse(Buffer.from(s, 'base64url').toString('utf8'));

export function createAuth({ fetch, projectId, appToken, allowOpen, now = () => Date.now() }) {
  let certs = null;
  let expires = 0;

  async function key(kid) {
    if (!certs || now() > expires) {
      const res = await fetch(CERTS);
      if (!res.ok) throw new Error('cannot load certificates');
      certs = await res.json();
      expires = now() + 3600_000;
    }
    return certs[kid] ? createPublicKey(certs[kid]) : null;
  }

  async function firebaseUser(token) {
    const [h, p, sig] = token.split('.');
    if (!sig) return null;
    const header = b64(h);
    const claims = b64(p);
    const t = now() / 1000;
    if (header.alg !== 'RS256' || claims.aud !== projectId || claims.iss !== `https://securetoken.google.com/${projectId}`) return null;
    if (!claims.sub || claims.exp <= t || claims.iat > t + 300) return null;
    const pub = await key(header.kid);
    if (!pub) return null;
    return createVerify('RSA-SHA256').update(`${h}.${p}`).verify(pub, sig, 'base64url') ? claims.sub : null;
  }

  return async function authenticate(req) {
    const appHeader = String(req.headers['x-app-token'] ?? '');
    if (appToken && appHeader.length === appToken.length && timingSafeEqual(Buffer.from(appHeader), Buffer.from(appToken))) {
      return 'app';
    }
    const bearer = /^Bearer (.+)$/.exec(req.headers.authorization ?? '')?.[1];
    if (projectId && bearer) {
      try {
        const uid = await firebaseUser(bearer);
        if (uid) return `uid:${uid}`;
      } catch {
        return null;
      }
    }
    return allowOpen ? 'anonymous' : null;
  };
}
