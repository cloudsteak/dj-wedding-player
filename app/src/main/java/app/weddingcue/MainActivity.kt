package app.weddingcue

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import app.weddingcue.ui.WeddingCueNav
import app.weddingcue.ui.WeddingCueTheme

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("WeddingCue graph is missing") }

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.decorView.filterTouchesWhenObscured = true
        val graph = (application as WeddingCueApp).graph
        setContent {
            val settings by graph.settings.state.collectAsState()
            WeddingCueTheme(dark = settings.darkTheme) {
                KeepAwake(settings.keepAwake)
                androidx.compose.runtime.CompositionLocalProvider(LocalGraph provides graph) {
                    WeddingCueNav()
                }
            }
        }
    }
}

@Composable
private fun KeepAwake(enabled: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(enabled, lifecycleOwner) {
        val window = (context as? ComponentActivity)?.window
        val observer = LifecycleEventObserver { _, event ->
            if (window == null) return@LifecycleEventObserver
            val show = enabled && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (event == Lifecycle.Event.ON_RESUME && enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            if (event == Lifecycle.Event.ON_PAUSE || !show) {
                if (event == Lifecycle.Event.ON_PAUSE || !enabled) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (enabled && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}
