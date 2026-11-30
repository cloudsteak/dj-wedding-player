package app.weddingcue.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.weddingcue.R

private val helpSections = listOf(
    R.string.help_intro_title to R.string.help_intro_body,
    R.string.help_mode_title to R.string.help_mode_body,
    R.string.help_mix_title to R.string.help_mix_body,
    R.string.help_view_title to R.string.help_view_body,
    R.string.help_deck_title to R.string.help_deck_body,
    R.string.help_music_title to R.string.help_music_body,
    R.string.help_mixer_title to R.string.help_mixer_body,
    R.string.help_settings_title to R.string.help_settings_body,
    R.string.help_status_title to R.string.help_status_body,
    R.string.help_limits_title to R.string.help_limits_body,
)

@Composable
fun HelpScreen(onBack: () -> Unit) {
    ScreenColumn(onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BackTitle(stringResource(R.string.help), onBack)
            helpSections.forEach { (title, body) ->
                HelpBlock(title, body)
            }
        }
    }
}

@Composable
private fun HelpBlock(@StringRes title: Int, @StringRes body: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(body), style = MaterialTheme.typography.bodyLarge)
    }
}
