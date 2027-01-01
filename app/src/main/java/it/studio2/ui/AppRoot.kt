package it.studio2.ui

import it.studio2.ui.theme.LocalStudioColors

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import it.studio2.StudioApplication
import it.studio2.ui.insegnante.InsegnanteScreen
import it.studio2.ui.interrogazione.InterrogazioneScreen
import it.studio2.ui.settings.SettingsScreen
import it.studio2.ui.study.StudyScreen
import it.studio2.ui.theme.StudioTheme

private data class Tab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val tabs = listOf(
    Tab("study", "Studio", Icons.AutoMirrored.Filled.MenuBook),
    Tab("interrogazione", "Esame", Icons.Filled.Quiz),
    Tab("insegnante", "Insegnante", Icons.Filled.School),
    Tab("settings", "Impostazioni", Icons.Filled.Settings),
)

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as StudioApplication
    val vm: AppViewModel = viewModel(factory = AppViewModelFactory(app.container))

    val message by vm.message.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        if (message != null) {
            snackbarHostState.showSnackbar(message!!)
            vm.consumeMessage()
        }
    }

    val darkTheme = when (settings.theme) {
        "light" -> false
        "dark" -> true
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }

    // Barre di sistema coerenti col tema (con edge-to-edge le barre sono trasparenti,
    // ma le icone devono essere scure/chiare in base al tema).
    val view = LocalView.current
    SideEffect {
        if (!view.isInEditMode) {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            val insets = WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = !darkTheme
            insets.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    StudioTheme(darkTheme = darkTheme) {
        val navController = rememberNavController()
        val backStack by navController.currentBackStackEntryAsState()
        val currentRoute = backStack?.destination?.route

        Scaffold(
            containerColor = LocalStudioColors.current.background,
            snackbarHost = {
                SnackbarHost(snackbarHostState) {
                    androidx.compose.material3.Snackbar(
                        snackbarData = it,
                        shape = RoundedCornerShape(14.dp),
                        containerColor = LocalStudioColors.current.surfaceHi,
                        contentColor = LocalStudioColors.current.textHi,
                    )
                }
            },
            bottomBar = {
                Column {
                    HorizontalDivider(color = LocalStudioColors.current.line.copy(alpha = 0.7f))
                    NavigationBar(containerColor = LocalStudioColors.current.background, tonalElevation = androidx.compose.ui.unit.Dp(0f)) {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        tab.icon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = LocalStudioColors.current.primary,
                                    selectedTextColor = LocalStudioColors.current.primary,
                                    unselectedIconColor = LocalStudioColors.current.textLo,
                                    unselectedTextColor = LocalStudioColors.current.textLo,
                                    indicatorColor = LocalStudioColors.current.primary.copy(alpha = 0.16f),
                                ),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = "study",
                modifier = Modifier.padding(innerPadding),
            ) {
                composable("study") { StudyScreen(vm) }
                composable("interrogazione") { InterrogazioneScreen(vm) }
                composable("insegnante") { InsegnanteScreen(vm) }
                composable("settings") { SettingsScreen(vm) }
            }
        }
    }
}
