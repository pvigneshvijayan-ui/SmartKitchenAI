package com.smartkitchen.ai.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import com.smartkitchen.ai.AppViewModel

private val Green = Color(0xFF2E7D4F)
private val Charcoal = Color(0xFF23282B)

private val Light = lightColorScheme(
    primary = Green, onPrimary = Color.White, primaryContainer = Color(0xFFD5EEDC), onPrimaryContainer = Color(0xFF0B3A20),
    secondary = Color(0xFFE08A3C), secondaryContainer = Color(0xFFE4F1E6), onSecondaryContainer = Color(0xFF0B3A20),
    background = Color(0xFFFAF7F2), onBackground = Charcoal, surface = Color(0xFFFAF7F2), onSurface = Charcoal,
    surfaceVariant = Color(0xFFEDEAE3), onSurfaceVariant = Color(0xFF545B57),
    surfaceContainerLow = Color.White, surfaceContainerHighest = Color.White, surfaceContainer = Color(0xFFF2EFE8),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF86D5A0), onPrimary = Color(0xFF00391C), primaryContainer = Color(0xFF1C4F32), onPrimaryContainer = Color(0xFFD5EEDC),
    secondary = Color(0xFFFFB77A), background = Color(0xFF121513), surface = Color(0xFF121513),
    surfaceContainerLow = Color(0xFF1B1F1D), surfaceContainerHighest = Color(0xFF222725),
)

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Home", Icons.Outlined.Home),
    Tab("kitchen", "My Kitchen", Icons.Outlined.Kitchen),
    Tab("recipes", "AI Recipes", Icons.Outlined.AutoAwesome),
    Tab("planner", "Meal Planner", Icons.Outlined.CalendarMonth),
    Tab("profile", "Profile", Icons.Outlined.Person),
)

fun NavHostController.tab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun AppRoot(vm: AppViewModel) {
    val dark = when (vm.settings.darkMode) { "Dark" -> true; "Light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = Shapes(medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp))) {
        val nav = rememberNavController()
        val route = nav.currentBackStackEntryAsState().value?.destination?.route
        val snackbar = remember { SnackbarHostState() }
        LaunchedEffect(vm.message) {
            vm.message?.let { snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long); vm.message = null }
        }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route, onClick = { nav.tab(t.route) },
                            icon = { Icon(t.icon, null) }, label = { Text(t.label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            },
        ) { padding ->
            NavHost(nav, startDestination = "home", modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
                composable("home") { HomeScreen(vm, nav) }
                composable("kitchen") { KitchenScreen(vm, nav) }
                composable("recipes") { RecipesScreen(vm, nav) }
                composable("planner") { PlannerScreen(vm, nav) }
                composable("profile") { ProfileScreen(vm) }
                composable("shopping") { ShoppingScreen(vm, nav) }
                composable("recipe/{id}") { RecipeScreen(vm, nav, it.arguments?.getString("id").orEmpty()) }
                composable("newRecipe") { NewRecipeScreen(vm, nav) }
            }
        }
        if (vm.pending.isNotEmpty()) ConfirmIngredients(vm)
        vm.busy?.let { label ->
            Dialog(onDismissRequest = {}) {
                Surface(shape = MaterialTheme.shapes.large, tonalElevation = 6.dp) {
                    Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text(label)
                    }
                }
            }
        }
    }
}
