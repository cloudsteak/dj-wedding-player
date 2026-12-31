package app.weddingcue

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal object AndroidTestAssets {
    fun copyToCache(name: String, destName: String = name): File {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dest = File(instrumentation.targetContext.cacheDir, destName)
        instrumentation.context.assets.open(name).use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        }
        return dest
    }
}
