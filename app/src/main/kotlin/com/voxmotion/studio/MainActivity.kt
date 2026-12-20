package com.voxmotion.studio

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxMotionTheme
import com.voxmotion.feature.assets.AssetsScreen
import com.voxmotion.feature.editor.EditorScreen
import com.voxmotion.feature.export.ExportScreen
import com.voxmotion.feature.home.HomeScreen
import com.voxmotion.feature.projects.ProjectsScreen
import com.voxmotion.feature.settings.SettingsScreen
import com.voxmotion.feature.studios.AiAssistantStudioScreen
import com.voxmotion.feature.studios.AudioVoiceStudioScreen
import com.voxmotion.feature.studios.ChronologyStudioScreen
import com.voxmotion.feature.studios.EvidenceBoardStudioScreen
import com.voxmotion.feature.studios.MapStudioScreen
import com.voxmotion.feature.studios.PhotoAnimationStudioScreen
import com.voxmotion.feature.studios.SubtitleStudioScreen
import com.voxmotion.feature.studios.TypographyStudioScreen
import com.voxmotion.feature.templates.TemplatesScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE)
        )
        setContent {
            VoxMotionTheme {
                VoxMotionNavRoot()
            }
        }
    }
}

private data class BottomDest(val route: String, val label: String, val icon: ImageVector)

private val bottomDestinations = listOf(
    BottomDest("home", "Home", Icons.Rounded.Home),
    BottomDest("projects", "Projects", Icons.Rounded.Folder),
    BottomDest("templates", "Templates", Icons.Rounded.AutoAwesomeMosaic),
    BottomDest("assets", "Assets", Icons.Rounded.PermMedia),
    BottomDest("settings", "Settings", Icons.Rounded.Settings)
)

@Composable
private fun VoxMotionNavRoot() {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentDest = backStack?.destination
    val showBottomBar = bottomDestinations.any { d -> currentDest?.hierarchy?.any { it.route == d.route } == true }

    Scaffold(
        containerColor = VoxColors.BackgroundPrimary,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = VoxColors.BackgroundPrimary,
                    tonalElevation = 0.dp
                ) {
                    bottomDestinations.forEach { dest ->
                        val selected = currentDest?.hierarchy?.any { it.route == dest.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(dest.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(dest.icon, dest.label) },
                            label = { Text(dest.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = VoxColors.AccentPrimary,
                                selectedTextColor = VoxColors.AccentPrimary,
                                indicatorColor = VoxColors.AccentPrimarySoft,
                                unselectedIconColor = VoxColors.TextSecondary,
                                unselectedTextColor = VoxColors.TextSecondary
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            NavHost(navController = navController, startDestination = "home") {
                composable("home") {
                    HomeScreen(
                        onOpenProject = { id -> navController.navigate("editor/$id") },
                        onNavigateToProjects = { navController.navigate("projects") },
                        onNavigateToTemplates = { navController.navigate("templates") },
                        onNavigateToAssets = { navController.navigate("assets") },
                        onOpenQuickTool = { id, key -> navController.navigate("studio/$key/$id") },
                        onOpenExports = { navController.navigate("exports") }
                    )
                }
                composable("projects") {
                    ProjectsScreen(onOpenProject = { id -> navController.navigate("editor/$id") })
                }
                composable("templates") {
                    TemplatesScreen(onOpenProject = { id -> navController.navigate("editor/$id") })
                }
                composable("assets") {
                    AssetsScreen()
                }
                composable("settings") {
                    SettingsScreen()
                }
                composable("exports") {
                    ExportScreen(projectId = null, onBack = { navController.popBackStack() })
                }
                composable(
                    route = "export/{projectId}",
                    arguments = listOf(navArgument("projectId") { type = NavType.StringType })
                ) { entry ->
                    ExportScreen(
                        projectId = entry.arguments?.getString("projectId"),
                        onBack = { navController.popBackStack() }
                    )
                }
                composable(
                    route = "editor/{projectId}",
                    arguments = listOf(navArgument("projectId") { type = NavType.StringType })
                ) { entry ->
                    val projectId = entry.arguments?.getString("projectId").orEmpty()
                    EditorScreen(
                        projectId = projectId,
                        onBack = { navController.popBackStack() },
                        onExport = { id -> navController.navigate("export/$id") },
                        onOpenStudio = { id, key -> navController.navigate("studio/$key/$id") }
                    )
                }
                composable(
                    route = "studio/{key}/{projectId}",
                    arguments = listOf(
                        navArgument("key") { type = NavType.StringType },
                        navArgument("projectId") { type = NavType.StringType }
                    )
                ) { entry ->
                    val key = entry.arguments?.getString("key").orEmpty()
                    val projectId = entry.arguments?.getString("projectId").orEmpty()
                    val pop = { navController.popBackStack(); Unit }
                    when (key) {
                        "maps" -> MapStudioScreen(projectId = projectId, onBack = pop)
                        "typography" -> TypographyStudioScreen(projectId = projectId, onBack = pop)
                        "photos" -> PhotoAnimationStudioScreen(projectId = projectId, onBack = pop)
                        "evidence" -> EvidenceBoardStudioScreen(projectId = projectId, onBack = pop)
                        "chronology" -> ChronologyStudioScreen(projectId = projectId, onBack = pop)
                        "audio" -> AudioVoiceStudioScreen(projectId = projectId, onBack = pop)
                        "subtitles" -> SubtitleStudioScreen(projectId = projectId, onBack = pop)
                        "ai" -> AiAssistantStudioScreen(projectId = projectId, onBack = pop)
                        else -> MapStudioScreen(projectId = projectId, onBack = pop)
                    }
                }
            }
        }
    }
}
