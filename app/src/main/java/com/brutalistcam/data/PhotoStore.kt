package com.brutalistcam.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.brutalistcam.camera.Exposure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Technical stamp rendered over each gallery item. */
data class PhotoStamp(
    val aspect: String,
    val focal: String,
    val iso: Int,
    val shutter: String,
    val ev: String,
) {
    /** Formatted exactly as: `4:3 | 24MM | ISO 50 | S 1/649 | EV 0`. */
    override fun toString(): String = "$aspect | $focal | ISO $iso | S $shutter | EV $ev"
}

/** A single saved frame plus the data needed for its gallery cell. */
data class CapturedPhoto(
    val uri: Uri,
    val takenAtMillis: Long,
    val stamp: PhotoStamp,
)

/** Settings carried from the capture request into EXIF for the stamp. */
data class CaptureMetadata(
    val aspectLabel: String,
    val focalLabel: String,
    val iso: Int,
    val shutterNanos: Long,
    val fNumber: Float,
    val focalLengthMm: Float,
    val evLabel: String,
)

/**
 * Persists captures into the shared MediaStore (Pictures/BrutalistCam) and
 * reads them back for the gallery. The technical stamp is stored in the EXIF
 * UserComment so it survives app restarts.
 */
class PhotoStore(private val context: Context) {

    private val resolver get() = context.contentResolver
    private val collection: Uri =
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    suspend fun saveJpeg(bytes: ByteArray, meta: CaptureMetadata): Uri? =
        withContext(Dispatchers.IO) {
            val name = "BCAM_${System.currentTimeMillis()}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_PATH)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return@withContext null

            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            writeExif(uri, meta)

            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        }

    private fun writeExif(uri: Uri, meta: CaptureMetadata) {
        runCatching {
            resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                exif.setAttribute(
                    ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                    meta.iso.toString(),
                )
                exif.setAttribute(
                    ExifInterface.TAG_EXPOSURE_TIME,
                    (meta.shutterNanos / 1_000_000_000.0).toString(),
                )
                if (meta.fNumber > 0f) {
                    exif.setAttribute(ExifInterface.TAG_F_NUMBER, meta.fNumber.toString())
                }
                if (meta.focalLengthMm > 0f) {
                    exif.setAttribute(
                        ExifInterface.TAG_FOCAL_LENGTH,
                        "${(meta.focalLengthMm * 100).toInt()}/100",
                    )
                }
                exif.setAttribute(ExifInterface.TAG_USER_COMMENT, encode(meta))
                exif.saveAttributes()
            }
        }
    }

    suspend fun loadAll(): List<CapturedPhoto> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
        )
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("$RELATIVE_PATH%")
        val sort = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        val out = mutableListOf<CapturedPhoto>()
        resolver.query(collection, projection, selection, args, sort)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(collection, id)
                val takenAt = cursor.getLong(dateCol) * 1000L
                val width = cursor.getInt(wCol)
                val height = cursor.getInt(hCol)
                out += CapturedPhoto(uri, takenAt, readStamp(uri, width, height))
            }
        }
        out
    }

    suspend fun destroyAll(): Int = withContext(Dispatchers.IO) {
        val ids = mutableListOf<Long>()
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("$RELATIVE_PATH%")
        resolver.query(
            collection,
            arrayOf(MediaStore.Images.Media._ID),
            selection,
            args,
            null,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext()) ids += cursor.getLong(idCol)
        }
        var deleted = 0
        ids.forEach { id ->
            val uri = ContentUris.withAppendedId(collection, id)
            deleted += runCatching { resolver.delete(uri, null, null) }.getOrDefault(0)
        }
        deleted
    }

    private fun readStamp(uri: Uri, width: Int, height: Int): PhotoStamp {
        val exif = runCatching {
            resolver.openInputStream(uri)?.use { ExifInterface(it) }
        }.getOrNull()
        val decoded = exif?.getAttribute(ExifInterface.TAG_USER_COMMENT)?.let(::decode)
        if (decoded != null) return decoded

        // Fallback: reconstruct from standard EXIF tags / dimensions.
        val iso = exif?.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0) ?: 0
        val exposureSeconds = exif?.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0) ?: 0.0
        val shutter = if (exposureSeconds > 0.0) {
            Exposure.shutterFullLabel(Exposure.secondsToNanos(exposureSeconds))
        } else {
            "--"
        }
        return PhotoStamp(
            aspect = aspectFromDimensions(width, height),
            focal = "24MM",
            iso = iso,
            shutter = shutter,
            ev = "0",
        )
    }

    private fun aspectFromDimensions(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "3:2"
        val portrait = height > width
        return AspectRatioOption.entries.minByOrNull {
            kotlin.math.abs(it.ratio - maxOf(width, height).toFloat() / minOf(width, height))
        }?.label(portrait) ?: "3:2"
    }

    private fun encode(meta: CaptureMetadata): String = buildString {
        append(MARKER)
        append(";aspect=").append(meta.aspectLabel)
        append(";focal=").append(meta.focalLabel)
        append(";iso=").append(meta.iso)
        append(";shutter=").append(meta.shutterNanos)
        append(";ev=").append(meta.evLabel)
    }

    private fun decode(raw: String): PhotoStamp? {
        if (!raw.startsWith(MARKER)) return null
        val fields = raw.removePrefix(MARKER).split(";")
            .mapNotNull { part ->
                val kv = part.split("=", limit = 2)
                if (kv.size == 2) kv[0] to kv[1] else null
            }.toMap()
        val shutterNanos = fields["shutter"]?.toLongOrNull() ?: return null
        return PhotoStamp(
            aspect = fields["aspect"] ?: "3:2",
            focal = fields["focal"] ?: "24MM",
            iso = fields["iso"]?.toIntOrNull() ?: 0,
            shutter = Exposure.shutterFullLabel(shutterNanos),
            ev = fields["ev"] ?: "0",
        )
    }

    companion object {
        private const val MARKER = "BCAM"
        private val RELATIVE_PATH = "${Environment.DIRECTORY_PICTURES}/BrutalistCam/"
    }
}
