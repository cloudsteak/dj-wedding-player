package app.weddingcue.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.weddingcue.LocalGraph
import app.weddingcue.engine.LoadPlace
import app.weddingcue.model.DeckId

@Composable
fun WeddingCueNav() {
    val view = LocalView.current
    SideEffect { view.filterTouchesWhenObscured = true }
    val nav = rememberNavController()
    val graph = LocalGraph.current
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
        NavHost(navController = nav, startDestination = "player") {
            composable("player") {
                PlayerScreen(
                    onLibrary = { deck ->
                        nav.navigate("library/${deck?.name ?: "-"}/-")
                    },
                    onBrowse = { deck -> nav.openLoad(graph.engine.loadPlace.value, deck) },
                    onPlaylists = { nav.navigate("playlists") },
                    onQueue = { nav.navigate("queue") },
                    onSettings = { section ->
                        if (section.isNullOrBlank()) nav.navigate("settings")
                        else nav.navigate("settings/$section")
                    },
                    onHelp = { nav.navigate("help") },
                )
            }
            composable("source/{deck}") { entry ->
                val deck = deckOrNull(entry.arguments?.getString("deck"))
                if (deck != null) {
                    SourceScreen(
                        targetDeck = deck,
                        onPlaylists = { nav.navigate("playlists/${deck.name}/-/-") },
                        onQueue = { nav.navigate("queue/${deck.name}/-") },
                        onLibrary = { nav.navigate("library/${deck.name}/-") },
                        onBack = { nav.popBackStack() },
                        onPlayer = { nav.popBackStack("player", false) },
                    )
                }
            }
            composable("library/{deck}/{playlist}") { entry ->
                libraryScreen(nav, entry.arguments?.getString("deck"), entry.arguments?.getString("playlist"), focusTrack = false)
            }
            composable("library/{deck}/{playlist}/here") { entry ->
                libraryScreen(nav, entry.arguments?.getString("deck"), entry.arguments?.getString("playlist"), focusTrack = true)
            }
            composable("playlists") {
                PlaylistsScreen(
                    targetDeck = null,
                    initialPlaylistId = null,
                    focusEntryId = null,
                    onAddTracks = { id -> nav.navigate("library/-/$id") },
                    onBack = { nav.popBackStack() },
                    onPlayer = { nav.popBackStack("player", false) },
                    onLoaded = { nav.popBackStack("player", false) },
                )
            }
            composable(
                "playlists/{deck}/{playlistId}/{entryId}",
                arguments = listOf(
                    navArgument("deck") { type = NavType.StringType },
                    navArgument("playlistId") { type = NavType.StringType },
                    navArgument("entryId") { type = NavType.StringType },
                ),
            ) { entry ->
                PlaylistsScreen(
                    targetDeck = deckOrNull(entry.arguments?.getString("deck")),
                    initialPlaylistId = pathOrNull(entry.arguments?.getString("playlistId")),
                    focusEntryId = pathOrNull(entry.arguments?.getString("entryId")),
                    onAddTracks = { id -> nav.navigate("library/-/$id") },
                    onBack = { nav.popBackStack() },
                    onPlayer = { nav.popBackStack("player", false) },
                    onLoaded = { nav.popBackStack("player", false) },
                )
            }
            composable("queue") {
                QueueScreen(
                    targetDeck = null,
                    focusEntryId = null,
                    onAdd = { nav.navigate("library/-/-") },
                    onBack = { nav.popBackStack() },
                    onPlayer = { nav.popBackStack("player", false) },
                    onLoaded = { nav.popBackStack("player", false) },
                )
            }
            composable("queue/{deck}/{entryId}") { entry ->
                QueueScreen(
                    targetDeck = deckOrNull(entry.arguments?.getString("deck")),
                    focusEntryId = pathOrNull(entry.arguments?.getString("entryId")),
                    onAdd = { nav.navigate("library/-/-") },
                    onBack = { nav.popBackStack() },
                    onPlayer = { nav.popBackStack("player", false) },
                    onLoaded = { nav.popBackStack("player", false) },
                )
            }
            composable("settings") {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    focusSection = null,
                    onEngineLab = { nav.navigate("engine-lab") },
                )
            }
            composable("settings/{section}") { entry ->
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    focusSection = pathOrNull(entry.arguments?.getString("section")),
                    onEngineLab = { nav.navigate("engine-lab") },
                )
            }
            composable("engine-lab") {
                EngineLabScreen(onBack = { nav.popBackStack() })
            }
            composable("help") {
                HelpScreen(onBack = { nav.popBackStack() })
            }
        }
    }
}

@Composable
private fun libraryScreen(nav: NavController, deck: String?, playlist: String?, focusTrack: Boolean) {
    LibraryScreen(
        targetDeck = deckOrNull(deck),
        playlistId = pathOrNull(playlist),
        focusTrack = focusTrack,
        onBack = { nav.popBackStack() },
        onPlayer = { nav.popBackStack("player", false) },
        onLoaded = { nav.popBackStack("player", false) },
    )
}

private fun NavController.openLoad(place: LoadPlace?, deck: DeckId) {
    when (place) {
        null -> navigate("source/${deck.name}")
        is LoadPlace.Playlist -> navigate("playlists/${deck.name}/${place.playlistId}/${place.entryId}")
        is LoadPlace.Queue -> navigate("queue/${deck.name}/${place.entryId}")
        is LoadPlace.Library -> navigate("library/${deck.name}/-/here")
    }
}

private fun deckOrNull(raw: String?): DeckId? =
    raw?.let { runCatching { DeckId.valueOf(it) }.getOrNull() }

private fun pathOrNull(raw: String?): String? = raw?.takeIf { it != "-" && it.isNotBlank() }
