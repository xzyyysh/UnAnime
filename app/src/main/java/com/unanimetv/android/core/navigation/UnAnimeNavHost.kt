package com.unanimetv.android.core.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.compose.ui.platform.LocalContext
import com.unanimetv.android.core.age.AdultGate
import com.unanimetv.android.feature.catalog.ui.CatalogScreen
import com.unanimetv.android.feature.episode.ui.EpisodeScreen
import com.unanimetv.android.feature.favorites.ui.FavoritesScreen
import com.unanimetv.android.feature.history.ui.HistoryScreen
import com.unanimetv.android.feature.home.ui.HomeScreen
import com.unanimetv.android.feature.settings.ui.SettingsScreen
import com.unanimetv.android.feature.title.ui.TitleScreen

private const val EPISODE_ROUTE = "episode?url={url}"
private const val TITLE_ROUTE = "title?url={url}"
private const val CATALOG_ROUTE = "catalog?url={url}&title={title}"
const val FAVORITES_ROUTE = "favorites"
const val HISTORY_ROUTE = "history"

fun episodeRoute(url: String) = "episode?url=${Uri.encode(url)}"
fun titleRoute(url: String) = "title?url=${Uri.encode(url)}"
fun catalogRoute(url: String, title: String) =
    "catalog?url=${Uri.encode(url)}&title=${Uri.encode(title)}"

@Composable
fun UnAnimeNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val navigate: (String) -> Unit = { route -> AdultGate.gate(context, route) { navController.navigate(route) } }

    NavHost(
        navController = navController,
        startDestination = TopLevelDestination.HOME.route,
        modifier = modifier,
        enterTransition = {
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)) +
                androidx.compose.animation.slideInHorizontally(
                    androidx.compose.animation.core.tween(320)
                ) { it / 8 }
        },
        exitTransition = {
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) +
                androidx.compose.animation.slideOutHorizontally(
                    androidx.compose.animation.core.tween(260)
                ) { -it / 16 }
        },
        popEnterTransition = {
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)) +
                androidx.compose.animation.slideInHorizontally(
                    androidx.compose.animation.core.tween(320)
                ) { -it / 8 }
        },
        popExitTransition = {
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) +
                androidx.compose.animation.slideOutHorizontally(
                    androidx.compose.animation.core.tween(260)
                ) { it / 8 }
        }
    ) {
        composable(TopLevelDestination.HOME.route) {
            HomeScreen(
                onEpisodeClick = { navigate(episodeRoute(it)) },
                onTitleClick = { navigate(titleRoute(it)) },
                onSeeAll = { url, title -> navigate(catalogRoute(url, title)) }
            )
        }
        composable(TopLevelDestination.SETTINGS.route) {
            SettingsScreen()
        }
        composable(FAVORITES_ROUTE) {
            FavoritesScreen(
                onTitleClick = { navigate(titleRoute(it)) },
                onEpisodeClick = { navigate(episodeRoute(it)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(HISTORY_ROUTE) {
            HistoryScreen(
                onTitleClick = { navigate(titleRoute(it)) },
                onEpisodeClick = { navigate(episodeRoute(it)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(CATALOG_ROUTE) { entry ->
            val url = entry.arguments?.getString("url").orEmpty()
            val title = entry.arguments?.getString("title").orEmpty()
            CatalogScreen(
                path = url,
                title = title,
                onTitleClick = { target ->
                    if (target.contains("/ver/")) navigate(episodeRoute(target))
                    else navigate(titleRoute(target))
                }
            )
        }
        composable(TITLE_ROUTE) { entry ->
            val url = entry.arguments?.getString("url").orEmpty()
            TitleScreen(
                url = url,
                onEpisodeClick = { navigate(episodeRoute(it)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(EPISODE_ROUTE) { entry ->
            val url = entry.arguments?.getString("url").orEmpty()
            EpisodeScreen(
                url = url,
                onTitleClick = { navigate(titleRoute(it)) },
                onBack = { navController.popBackStack() }
            )
        }
    }
}
