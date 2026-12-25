package app.lawnchair.web

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import java.io.File

/** Atomic PNG previews. Snapshots are disposable and regenerated after restore. */
object WebSnapshotStore {
    private fun file(context: Context, widgetId: Int) = File(File(context.filesDir, "web-snapshots"), "$widgetId.png")

    fun load(context: Context, widgetId: Int): Bitmap? = runCatching {
        val target = file(context, widgetId)
        if (!target.exists()) {
            null
        } else {
            AtomicFile(target).openRead().use {
                BitmapFactory.decodeStream(it)
            }
        }
    }.getOrNull()

    fun save(context: Context, widgetId: Int, bitmap: Bitmap) {
        val destination = file(context, widgetId)
        destination.parentFile?.mkdirs()
        val atomic = AtomicFile(destination)
        val output = atomic.startWrite()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                "Could not encode web preview"
            }
            atomic.finishWrite(output)
        } catch (error: Throwable) {
            atomic.failWrite(output)
            throw error
        }
    }

    fun remove(context: Context, widgetId: Int) {
        file(context, widgetId).delete()
    }

    fun retain(context: Context, widgetIds: Set<Int>) {
        File(context.filesDir, "web-snapshots").listFiles().orEmpty()
            .filter { file ->
                val id = file.name.removeSuffix(".png").toIntOrNull()
                file.isFile && (id == null || id !in widgetIds)
            }
            .forEach { it.delete() }
    }
}
