package com.fsck.k9.activity.compose.photo

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import java.io.File
import java.io.IOException

private const val WORTH_MAKING_SMALLER_SIZE = 1_000_000L
private const val SMALLER_QUALITY = 85
private const val CONVERTED_QUALITY = 95
private const val COORDINATE_COUNT = 2
private const val MAGIC_SIZE = 12
private const val BRAND_OFFSET = 8
private const val HALF_TURN = 180f
private const val QUARTER_TURN = 90f
private const val THREE_QUARTER_TURN = 270f

private val HEIC_BRANDS = setOf("heic", "heix", "heim", "heis", "mif1", "msf1")

internal enum class PhotoFormat { JPEG, HEIC }

/**
 * What can be done to a photo before it is sent.
 *
 * @property hasLocation whether it says where it was taken.
 * @property width how many pixels it has from side to side the way it is stored; 0 when that cannot be told.
 * @property height how many pixels it has from top to bottom the way it is stored; 0 when that cannot be told.
 * @property size how many bytes it has.
 */
internal data class PhotoTraits(
    val format: PhotoFormat,
    val hasLocation: Boolean,
    val width: Int,
    val height: Int,
    val size: Long,
) {
    val longSide: Int = maxOf(width, height)

    /**
     * Whether it has more pixels, and more bytes, than a screen needs.
     */
    val isLarge: Boolean = size >= WORTH_MAKING_SMALLER_SIZE && longSide > PhotoSize.LARGE.longSide
}

/**
 * Makes the copy of a photo that is sent in its place.
 */
internal fun interface PhotoCopier {
    /**
     * Writes a copy of [source] to [target] that says nothing about the photo, the place it was taken at included.
     *
     * @param longSide how many pixels the longer side has at most. A copy made smaller, and one of a HEIC photo, is
     *   always a JPEG.
     * @throws IOException when the photo cannot be read or is too large for the memory there is. [target] may have been
     *   written to by then.
     */
    @Throws(IOException::class)
    fun copy(source: File, target: File, longSide: Int)
}

/**
 * Looks into photos that are about to be sent, and makes copies of them without their location or with fewer pixels.
 *
 * Only JPEG and HEIC, which is what cameras write: a screenshot says nothing about where it was taken, and loses its
 * sharp edges when it is made smaller.
 */
internal object PhotoPreparer : PhotoCopier {

    /**
     * @return `null` when [file] is not a photo, or nothing can be read from it.
     */
    fun inspect(file: File): PhotoTraits? {
        return try {
            formatOf(file)?.let { format ->
                val hasLocation = when (format) {
                    PhotoFormat.JPEG -> file.inputStream().buffered().use(::readJpegMetadata).hasLocation
                    PhotoFormat.HEIC -> hasHeicLocation(file)
                }
                val bounds = boundsOf(file)
                PhotoTraits(
                    format = format,
                    hasLocation = hasLocation,
                    width = bounds.outWidth.coerceAtLeast(0),
                    height = bounds.outHeight.coerceAtLeast(0),
                    size = file.length(),
                )
            }
        } catch (_: IOException) {
            null
        }
    }

    @Throws(IOException::class)
    override fun copy(source: File, target: File, longSide: Int) {
        val format = formatOf(source) ?: throw IOException("Not a photo")

        if (format == PhotoFormat.HEIC || longSideOf(source) > longSide) {
            copyAsNewJpeg(source, target, format, longSide)
        }

        // A JPEG that was saved with a low quality can grow when it is made smaller.
        val isSmaller = target.length() in 1 until source.length()
        if (format == PhotoFormat.JPEG && !isSmaller) copyWithoutMetadata(source, target)
    }

    private fun copyWithoutMetadata(source: File, target: File) {
        val orientation = source.inputStream().buffered().use(::readJpegMetadata).orientation

        source.inputStream().buffered().use { input ->
            target.outputStream().buffered().use { output -> copyJpegWithoutMetadata(input, output, orientation) }
        }
    }

    private fun copyAsNewJpeg(source: File, target: File, format: PhotoFormat, longSide: Int) {
        try {
            val sourceLongSide = longSideOf(source)
            val decoded = decode(source, sourceLongSide / longSide)
            // The decoder turns a HEIC photo upright by itself.
            val orientation = when (format) {
                PhotoFormat.JPEG -> source.inputStream().buffered().use(::readJpegMetadata).orientation
                PhotoFormat.HEIC -> ExifTags.UPRIGHT
            }
            val upright = transform(decoded, orientation, longSide)
            val quality = if (sourceLongSide > longSide) SMALLER_QUALITY else CONVERTED_QUALITY

            target.outputStream().buffered().use { output ->
                if (!upright.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
                    throw IOException("Photo could not be written")
                }
            }
            decoded.recycle()
            upright.recycle()
        } catch (e: OutOfMemoryError) {
            throw IOException("Photo too large", e)
        }
    }

    /**
     * @param reduction how many times too large the photo is. It is read at up to that many times fewer pixels, which
     *   takes less memory than reading it whole.
     */
    private fun decode(source: File, reduction: Int): Bitmap {
        val options = BitmapFactory.Options().apply {
            inSampleSize = Integer.highestOneBit(reduction.coerceAtLeast(1))
        }

        return BitmapFactory.decodeFile(source.path, options) ?: throw IOException("Photo could not be read")
    }

    private fun transform(bitmap: Bitmap, orientation: Int, longSide: Int): Bitmap {
        val scale = longSide.toFloat() / maxOf(bitmap.width, bitmap.height)
        val matrix = uprightMatrix(orientation)
        if (scale < 1) matrix.postScale(scale, scale)

        return if (matrix.isIdentity) {
            bitmap
        } else {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
    }

    /**
     * What turns a picture upright that is stored in one of Exif's eight orientations.
     */
    @Suppress("MagicNumber")
    private fun uprightMatrix(orientation: Int) = Matrix().apply {
        val turn = when (orientation) {
            3, 4 -> HALF_TURN
            5, 6 -> QUARTER_TURN
            7, 8 -> THREE_QUARTER_TURN
            else -> 0f
        }
        val isMirrored = orientation == 2 || orientation == 4 || orientation == 5 || orientation == 7

        postRotate(turn)
        if (isMirrored) postScale(-1f, 1f)
    }

    private fun longSideOf(file: File): Int = boundsOf(file).let { maxOf(it.outWidth, it.outHeight) }

    private fun boundsOf(file: File): BitmapFactory.Options {
        return BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            BitmapFactory.decodeFile(file.path, this)
        }
    }

    // The platform's class reads all that is needed here, and is the only one the app would use.
    @SuppressLint("ExifInterface")
    private fun hasHeicLocation(file: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false

        val coordinates = FloatArray(COORDINATE_COUNT)
        return ExifInterface(file.path).getLatLong(coordinates) && coordinates.any { it != 0f }
    }

    /**
     * Told by what the file holds: its name and declared type are whatever the app that handed it over made of them.
     */
    private fun formatOf(file: File): PhotoFormat? {
        val magic = ByteArray(MAGIC_SIZE)
        val length = file.inputStream().use { it.read(magic) }
        val text = String(magic, Charsets.ISO_8859_1)

        return when {
            length < MAGIC_SIZE -> null
            text.startsWith("ÿØÿ") -> PhotoFormat.JPEG
            text.substring(BRAND_OFFSET) in HEIC_BRANDS && "ftyp" in text -> PhotoFormat.HEIC
            else -> null
        }
    }
}
