package dev.reader.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import dev.reader.core.designsystem.theme.ReaderTheme
import dev.reader.core.designsystem.theme.ReaderThemeId
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.SettingsRepository
import dev.reader.feature.assistant.AssistantScreen
import dev.reader.feature.catalog.CatalogScreen
import dev.reader.feature.library.LibraryScreen
import dev.reader.feature.reader.ReaderScreen
import dev.reader.feature.settings.SettingsScreen
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = ReaderSettings(),
            )
            ReaderTheme(themeId = ReaderThemeId.fromStorageKey(settings.themeId)) {
                ReaderNavHost(
                    fontFamilyId = settings.fontFamilyId,
                    fontScale = settings.fontScale,
                )
            }
        }
    }
}

@Composable
private fun ReaderNavHost(fontFamilyId: String, fontScale: Float) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        bottomBar = {
            // На странице читалки нижняя панель скрыта — максимум внимания тексту.
            if (currentRoute != ROUTE_READER) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentRoute == ROUTE_LIBRARY,
                        onClick = { navigateTab(navController, ROUTE_LIBRARY) },
                        icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                        label = { Text("Библиотека") },
                    )
                    NavigationBarItem(
                        selected = currentRoute == ROUTE_CATALOG,
                        onClick = { navigateTab(navController, ROUTE_CATALOG) },
                        icon = { Icon(Icons.Default.Search, contentDescription = null) },
                        label = { Text("Каталоги") },
                    )
                    NavigationBarItem(
                        selected = currentRoute == ROUTE_ASSISTANT,
                        onClick = { navigateTab(navController, ROUTE_ASSISTANT) },
                        icon = { Icon(Icons.Default.Info, contentDescription = null) },
                        label = { Text("Ассистент") },
                    )
                    NavigationBarItem(
                        selected = currentRoute == ROUTE_SETTINGS,
                        onClick = { navigateTab(navController, ROUTE_SETTINGS) },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Настройки") },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = ROUTE_LIBRARY,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(ROUTE_LIBRARY) {
                LibraryScreen(onOpenBook = { bookId -> navController.navigate(ReaderRoutes.routeFor(bookId)) })
            }
            composable(ROUTE_CATALOG) {
                CatalogScreen()
            }
            composable(ROUTE_ASSISTANT) {
                AssistantScreen()
            }
            composable(ROUTE_SETTINGS) {
                SettingsScreen(aiAvailable = FlavorFlags.aiAvailable)
            }
            composable(ROUTE_READER) { entry ->
                val bookId = ReaderRoutes.bookIdFrom(entry.arguments?.getString("bookId").orEmpty())
                ReaderScreen(
                    bookId = bookId,
                    onBack = { navController.popBackStack() },
                    fontFamilyId = fontFamilyId,
                    fontScale = fontScale,
                )
            }
        }
    }
}

private fun navigateTab(navController: NavHostController, route: String) {
    navController.navigate(route) {
        popUpTo(navController.graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private const val ROUTE_LIBRARY = "library"
private const val ROUTE_CATALOG = "catalog"
private const val ROUTE_ASSISTANT = "assistant"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_READER = "reader/{bookId}"