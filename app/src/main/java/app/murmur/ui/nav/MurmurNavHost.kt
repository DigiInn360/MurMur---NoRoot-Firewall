package app.murmur.ui.nav

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.murmur.MurmurApp
import app.murmur.ui.apps.AppDetailScreen
import app.murmur.ui.apps.AppsScreen
import app.murmur.ui.board.BoardScreen
import app.murmur.ui.board.ConnectionDetailScreen
import app.murmur.ui.onboarding.OnboardingScreen
import app.murmur.ui.settings.SettingsScreen
import app.murmur.ui.shield.ShieldScreen
import app.murmur.ui.stats.StatsScreen
import app.murmur.ui.theme.signals

private data class Dest(val route: String, val label: String, val icon: ImageVector)

private val topLevel = listOf(
    Dest(Routes.BOARD, "Board", Icons.Outlined.ViewList),
    Dest(Routes.APPS, "Apps", Icons.Outlined.Apps),
    Dest(Routes.SHIELD, "Shield", Icons.Outlined.GppMaybe),
    Dest(Routes.STATS, "Stats", Icons.Outlined.BarChart),
)

@Composable
fun MurmurNavHost() {
    val nav = rememberNavController()
    val onboarded by MurmurApp.container.settings.onboarded.collectAsState()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = topLevel.any { it.route == route }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (showBar) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    topLevel.forEach { d ->
                        NavigationBarItem(
                            selected = route == d.route,
                            onClick = {
                                nav.navigate(d.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(d.icon, contentDescription = null) },
                            label = { Text(d.label) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.signals.inkMuted,
                                unselectedTextColor = MaterialTheme.signals.inkMuted,
                            ),
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(
            navController = nav,
            startDestination = if (onboarded) Routes.BOARD else Routes.ONBOARDING,
            modifier = Modifier.padding(pad),
            enterTransition = { fadeIn(tween(220)) },
            exitTransition = { fadeOut(tween(120)) },
        ) {
            composable(Routes.ONBOARDING) {
                OnboardingScreen(onDone = {
                    nav.navigate(Routes.BOARD) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
                })
            }
            composable(Routes.BOARD) {
                BoardScreen(
                    onOpenConnection = { nav.navigate(Routes.connection(it)) },
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.APPS) {
                AppsScreen(onOpenApp = { nav.navigate(Routes.app(it)) })
            }
            composable(Routes.SHIELD) {
                ShieldScreen(onOpenConnection = { nav.navigate(Routes.connection(it)) })
            }
            composable(Routes.STATS) {
                StatsScreen(onOpenApp = { nav.navigate(Routes.app(it)) })
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(onBack = { nav.popBackStack() })
            }
            composable(Routes.CONNECTION, arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                ConnectionDetailScreen(
                    id = it.arguments!!.getLong("id"),
                    onBack = { nav.popBackStack() },
                    onOpenApp = { uid -> nav.navigate(Routes.app(uid)) },
                )
            }
            composable(Routes.APP_DETAIL, arguments = listOf(navArgument("uid") { type = NavType.IntType })) {
                AppDetailScreen(
                    uid = it.arguments!!.getInt("uid"),
                    onBack = { nav.popBackStack() },
                    onOpenConnection = { id -> nav.navigate(Routes.connection(id)) },
                )
            }
        }
    }
}
