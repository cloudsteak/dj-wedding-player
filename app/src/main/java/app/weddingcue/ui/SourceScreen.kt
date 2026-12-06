package app.weddingcue.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.weddingcue.R
import app.weddingcue.model.DeckId

@Composable
fun SourceScreen(
    targetDeck: DeckId,
    onPlaylists: () -> Unit,
    onQueue: () -> Unit,
    onLibrary: () -> Unit,
    onBack: () -> Unit,
    onPlayer: () -> Unit,
) {
    ScreenColumn(onPlayer) {
        Column(
            Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BackTitle(stringResource(R.string.load), onBack)
            Text(stringResource(R.string.load_on_deck, targetDeck.name))
            Text(stringResource(R.string.load_choose))
            Button(onClick = onPlaylists, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.playlists_title))
            }
            Button(onClick = onQueue, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.mode_queue))
            }
            Button(onClick = onLibrary, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.library))
            }
        }
    }
}
