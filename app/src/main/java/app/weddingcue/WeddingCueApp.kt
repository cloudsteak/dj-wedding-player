package app.weddingcue

import android.app.Application
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import app.weddingcue.audio.OutputRouter
import app.weddingcue.data.AppDatabase
import app.weddingcue.data.LibraryRepository
import app.weddingcue.data.PlaylistRepository
import app.weddingcue.data.SettingsBackup
import app.weddingcue.data.SettingsRepository
import app.weddingcue.drive.DriveClient
import app.weddingcue.engine.AudioEngine
import app.weddingcue.engine.TrackAnalyzer
import app.weddingcue.midi.MidiController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WeddingCueApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

class AppGraph(app: Application) {
    val settings = SettingsRepository(app)
    private val database = AppDatabase.create(app)
    private val analyzer = TrackAnalyzer(app, database)
    val library = LibraryRepository(app, database, analyzer)
    val lists = PlaylistRepository(database, library)
    val engine = AudioEngine(app, database, settings, library, lists)
    val outputs = OutputRouter(app, settings)
    val midi = MidiController(app, engine)
    val drive = DriveClient(app, library, settings)
    val backup = SettingsBackup(app, database, settings, library, engine, outputs)

    init {
        analyzer.onDone = { trackId, previousBeat -> engine.onTrackAnalyzed(trackId, previousBeat) }
        drive.onLibraryChanged = { engine.onLibraryChanged() }
        lists.onChanged = { engine.onListsChanged() }
        library.onListsChanged = { engine.onListsChanged() }
        outputs.onRoute = { device -> engine.applyOutput(device) }
        outputs.start()
        midi.start()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        if (!settings.snapshot().runInBackground) {
                            engine.pauseAudible()
                            drive.pauseOutsideApp()
                        }
                    }
                    Lifecycle.Event.ON_START -> drive.resumeOutsideApp()
                    else -> Unit
                }
            },
        )
        drive.restoreDownloads()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { library.refreshGridUpdate() }
            runCatching { library.rescanAll() }
        }
    }
}
