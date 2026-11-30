package app.weddingcue.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import app.weddingcue.model.DeckId

@Composable
fun WeddingCueNav() {
    val view = LocalView.current
    SideEffect { view.filterTouchesWhenObscured = true }
    val nav = rememberNavController()
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
        NavHost(navController = nav, startDestination = "player") {
            composable("player") {
                PlayerScreen(
                    onLibrary = { deck ->
                        nav.navigate("library/${deck?.name ?: "-"}/-")
                    },
                    onPlaylists = { nav.navigate("playlists") },
                    onQueue = { nav.navigate("queue") },
                    onSettings = { nav.navigate("settings") },
                    onHelp = { nav.navigate("help") },
                )
            }
            composable("library/{deck}/{playlist}") { entry ->
                val deck = entry.arguments?.getString("deck")?.let { runCatching { DeckId.valueOf(it) }.getOrNull() }
                val playlist = entry.arguments?.getString("playlist")?.takeIf { it != "-" && it.isNotBlank() }
                LibraryScreen(targetDeck = deck, playlistId = playlist, onBack = { nav.popBackStack() })
            }
            composable("playlists") {
                PlaylistsScreen(
                    onAddTracks = { id -> nav.navigate("library/-/$id") },
                    onBack = { nav.popBackStack() },
                )
            }
            composable("queue") {
                QueueScreen(
                    onAdd = { nav.navigate("library/-/-") },
                    onBack = { nav.popBackStack() },
                )
            }
            composable("settings") {
                SettingsScreen(onBack = { nav.popBackStack() })
            }
            composable("help") {
                HelpScreen(onBack = { nav.popBackStack() })
            }
        }
    }
}
