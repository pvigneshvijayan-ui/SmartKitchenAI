import test from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync, createSign } from 'node:crypto';
import { createApp } from '../src/server.js';
import { createAuth } from '../src/auth.js';
import { violates } from '../src/diet.js';
import { scoreFood, calculateNutrition } from '../src/nutrition.js';

const n = (id, value) => ({ nutrientId: id, value });
const FOODS = {
  'Chicken, breast, raw': { fdcId: 1, description: 'Chicken, breast, raw', foodNutrients: [n(1008, 120), n(1003, 22.5), n(1005, 0), n(1004, 2.6), n(1093, 45)] },
  'Rice, white, raw': { fdcId: 2, description: 'Rice, white, raw', foodNutrients: [n(1008, 365), n(1003, 7), n(1005, 80), n(1004, 0.7), n(1093, 5)] },
};
const recipe = (title, ingredients) => ({ title, servings: 2, ingredients, steps: [{ text: 'Cook' }] });

function fakeFetch(recipes, calls = []) {
  return async (url, opts) => {
    calls.push({ url: String(url), body: opts?.body && JSON.parse(opts.body) });
    const ok = (body) => ({ ok: true, status: 200, json: async () => body, text: async () => '' });
    if (String(url).includes('nal.usda.gov')) {
      const food = FOODS[JSON.parse(opts.body).query];
      return ok({ foods: food ? [food] : [] });
    }
    if (String(url).includes('/interactions')) return ok({ steps: [{ type: 'model_output', content: [{ type: 'image', mime_type: 'image/png', data: 'QUJD' }] }] });
    return ok({ candidates: [{ content: { parts: [{ text: JSON.stringify({ recipes }) }] } }] });
  };
}

async function withServer(env, fetchImpl, run) {
  const server = createApp({ env, fetch: fetchImpl });
  await new Promise((r) => server.listen(0, r));
  const base = `http://127.0.0.1:${server.address().port}`;
  const post = (path, body, headers = { 'x-app-token': env.APP_TOKEN }) =>
    fetch(base + path, { method: 'POST', headers, body: JSON.stringify(body) });
  try {
    await run(post, base);
  } finally {
    server.close();
  }
}

const env = { GEMINI_API_KEY: 'k', APP_TOKEN: 'secret' };

test('recipes get nutrition calculated from grams, not from the model', async () => {
  const r = recipe('Chicken rice', [
    { name: 'chicken', usdaQuery: 'Chicken, breast, raw', grams: 200 },
    { name: 'rice', usdaQuery: 'Rice, white, raw', grams: 100 },
    { name: 'mystery spice', usdaQuery: 'zzz', grams: 2 },
  ]);
  await withServer(env, fakeFetch([r]), async (post) => {
    const res = await post('/v1/recipes', { inventory: [{ name: 'chicken', quantity: 200, unit: 'g' }] });
    assert.equal(res.status, 200);
    const { nutrition } = (await res.json()).recipes[0];
    assert.equal(nutrition.total.calories, 605);
    assert.equal(nutrition.perServing.calories, 302.5);
    assert.equal(nutrition.total.proteinG, 52);
    assert.equal(nutrition.total.cholesterolMg, null);
    assert.deepEqual(nutrition.unmatched, ['mystery spice']);
    assert.equal(nutrition.estimate, true);
  });
});

test('expired stock is not sent to the model', async () => {
  const calls = [];
  await withServer(env, fakeFetch([], calls), async (post) => {
    const res = await post('/v1/recipes', { today: '2026-12-23', inventory: [{ name: 'milk', expiry: '2026-12-01' }] });
    assert.equal(res.status, 400);
    assert.equal(calls.length, 0);
  });
});

test('recipes breaking the diet are dropped', async () => {
  const bad = recipe('Chicken', [{ name: 'chicken', grams: 100 }]);
  await withServer(env, fakeFetch([bad]), async (post) => {
    const res = await post('/v1/recipes', { inventory: [{ name: 'rice' }], preferences: { diet: ['Vegan'] } });
    assert.equal(res.status, 422);
  });
});

test('diet rules handle look-alike names', () => {
  const r = (name) => ({ ingredients: [{ name }] });
  assert.equal(violates(r('coconut milk'), { diet: ['vegan'] }), null);
  assert.equal(violates(r('peanut butter'), { diet: ['vegan'] }), null);
  assert.equal(violates(r('eggplant'), { diet: ['vegan'] }), null);
  assert.equal(violates(r('vegetable stock'), { diet: ['vegetarian'] }), null);
  assert.equal(violates(r('rice noodles'), { diet: ['gluten-free'] }), null);
  assert.ok(violates(r('wheat noodles'), { diet: ['gluten-free'] }));
  assert.ok(violates(r('Greek yogurt'), { diet: ['vegan'] }));
  assert.ok(violates(r('shrimp'), { allergies: ['shellfish'] }));
  assert.ok(violates(r('cashews'), { allergies: ['nuts'] }));
});

test('USDA matching rejects unrelated foods and prefers raw', () => {
  assert.ok(scoreFood('Tomatoes, raw', 'Tomatoes, red, ripe, raw') > scoreFood('Tomatoes, raw', 'Tomatoes, sun-dried'));
  assert.equal(scoreFood('Onions, raw', 'Bread, wheat'), 0);
});

test('optional ingredients are excluded from totals', async () => {
  const lookup = async () => ({ fdcId: 1, description: 'x', values: { calories: 100, proteinG: 1, carbsG: 1, fatG: 1, saturatedFatG: 0, fibreG: 0, sugarG: 0, sodiumMg: 0, cholesterolMg: 0 } });
  const out = await calculateNutrition([{ name: 'a', grams: 100 }, { name: 'b', grams: 100, optional: true }], 1, lookup);
  assert.equal(out.total.calories, 100);
});

test('image endpoint returns the generated picture', async () => {
  await withServer(env, fakeFetch([]), async (post) => {
    const res = await post('/v1/image', { title: 'Soup', ingredients: ['tomato'] });
    assert.deepEqual(await res.json(), { mimeType: 'image/png', data: 'QUJD' });
  });
});

test('requests without a valid token are rejected and rate limits apply', async () => {
  await withServer({ ...env, RATE_LIMIT_PER_HOUR: '1' }, fakeFetch([]), async (post, base) => {
    assert.equal((await post('/v1/image', { title: 'a' }, {})).status, 401);
    assert.equal((await post('/v1/image', { title: 'a' }, { 'x-app-token': 'wrong!' })).status, 401);
    assert.equal((await post('/v1/image', { title: 'a' })).status, 200);
    assert.equal((await post('/v1/image', { title: 'a' })).status, 429);
    assert.equal((await fetch(`${base}/constructor`, { method: 'POST' })).status, 404);
    assert.equal((await fetch(`${base}/health`)).status, 200);
  });
});

test('Firebase ID tokens are verified', async () => {
  const { privateKey, publicKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
  const pem = publicKey.export({ type: 'spki', format: 'pem' });
  const auth = createAuth({ projectId: 'p', fetch: async () => ({ ok: true, json: async () => ({ k1: pem }) }) });
  const sign = (claims) => {
    const enc = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
    const head = `${enc({ alg: 'RS256', kid: 'k1' })}.${enc(claims)}`;
    return `${head}.${createSign('RSA-SHA256').update(head).sign(privateKey, 'base64url')}`;
  };
  const t = Math.floor(Date.now() / 1000);
  const good = { aud: 'p', iss: 'https://securetoken.google.com/p', sub: 'u1', iat: t, exp: t + 60 };
  const req = (token) => ({ headers: { authorization: `Bearer ${token}` } });
  assert.equal(await auth(req(sign(good))), 'uid:u1');
  assert.equal(await auth(req(sign({ ...good, exp: t - 1 }))), null);
  assert.equal(await auth(req(sign({ ...good, aud: 'other' }))), null);
  assert.equal(await auth(req(sign(good).slice(0, -4) + 'AAAA')), null);
});

test('personal recipes get nutrition without any AI key', async () => {
  await withServer({ APP_TOKEN: 'secret' }, fakeFetch([]), async (post) => {
    const res = await post('/v1/nutrition', { servings: 1, ingredients: [{ name: 'Chicken, breast, raw', grams: 100 }] });
    assert.equal((await res.json()).perServing.calories, 120);
  });
});
