package dev.inspecto.android.feature.photos

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

private const val MAX_IMPORT_BYTES = 64L * 1024 * 1024

/** Provides a local copy of the explicitly selected image and always releases the copy. */
internal suspend fun prepareGalleryPhoto(
    context: Context,
    uri: Uri,
    prepare: suspend (File) -> PreparedPhoto,
): PreparedPhoto =
    withContext(Dispatchers.IO) {
        val temporary = File.createTempFile("picked-photo-", ".tmp", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Image is unavailable")
            input.use { source -> temporary.outputStream().use { destination -> copyImage(source, destination) } }
            prepare(temporary)
        } finally {
            temporary.delete()
        }
    }

private fun copyImage(
    source: InputStream,
    destination: OutputStream,
) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0L
    while (true) {
        val count = source.read(buffer)
        if (count < 0) break
        total += count
        if (total > MAX_IMPORT_BYTES) throw IOException("Image is too large to import")
        destination.write(buffer, 0, count)
    }
}
