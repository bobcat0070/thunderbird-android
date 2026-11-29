package com.fsck.k9.activity.compose.photo

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The two things about a photo's Exif data that matter here.
 */
internal data class ExifTags(val orientation: Int, val hasLocation: Boolean) {
    companion object {
        /**
         * The orientation of a picture that is stored the way it is seen.
         */
        const val UPRIGHT = 1
    }
}

private const val LITTLE_ENDIAN_MARK = 0x4949
private const val BIG_ENDIAN_MARK = 0x4D4D
private const val TIFF_MARK: Short = 42
private const val TIFF_HEADER_SIZE = 8

private const val TAG_ORIENTATION = 0x0112
private const val TAG_GPS_DIRECTORY = 0x8825
private const val TAG_GPS_LATITUDE = 2
private const val TAG_GPS_LONGITUDE = 4

private const val TYPE_SHORT: Short = 3
private const val ENTRY_COUNT_SIZE = 2
private const val ENTRY_SIZE = 12
private const val ENTRY_TYPE_OFFSET = 2
private const val ENTRY_COUNT_OFFSET = 4
private const val ENTRY_VALUE_OFFSET = 8
private const val RATIONAL_SIZE = 8
private const val COORDINATE_RATIONALS = 3
private const val UNSIGNED_SHORT = 0xFFFF
private const val LAST_ORIENTATION = 8
private val ORIENTATIONS = ExifTags.UPRIGHT..LAST_ORIENTATION

/**
 * Reads Exif data without its header. Damaged data reads as far as it can be read.
 */
internal fun readExifTags(exif: ByteArray): ExifTags {
    val buffer = exifBuffer(exif) ?: return ExifTags(ExifTags.UPRIGHT, hasLocation = false)
    val entries = buffer.entriesAt(buffer.getInt(ENTRY_COUNT_OFFSET))

    val orientation = entries[TAG_ORIENTATION]
        ?.let { entry -> buffer.getShort(entry + ENTRY_VALUE_OFFSET).toInt() }
        ?.takeIf { it in ORIENTATIONS }
        ?: ExifTags.UPRIGHT

    val gpsEntries = entries[TAG_GPS_DIRECTORY]
        ?.let { entry -> buffer.entriesAt(buffer.getInt(entry + ENTRY_VALUE_OFFSET)) }
        .orEmpty()
    val hasLocation = listOf(TAG_GPS_LATITUDE, TAG_GPS_LONGITUDE)
        .mapNotNull { gpsEntries[it] }
        .any { entry -> buffer.hasCoordinateAt(buffer.getInt(entry + ENTRY_VALUE_OFFSET)) }

    return ExifTags(orientation, hasLocation)
}

private fun exifBuffer(exif: ByteArray): ByteBuffer? {
    if (exif.size < TIFF_HEADER_SIZE) return null

    val buffer = ByteBuffer.wrap(exif)
    val order = when (buffer.getShort(0).toInt()) {
        LITTLE_ENDIAN_MARK -> ByteOrder.LITTLE_ENDIAN
        BIG_ENDIAN_MARK -> ByteOrder.BIG_ENDIAN
        else -> null
    }

    return order?.let { buffer.order(it) }?.takeIf { it.getShort(ENTRY_COUNT_SIZE) == TIFF_MARK }
}

/**
 * Where each entry of a directory begins, by its tag.
 */
private fun ByteBuffer.entriesAt(directory: Int): Map<Int, Int> {
    if (directory < TIFF_HEADER_SIZE || directory > limit() - ENTRY_COUNT_SIZE) return emptyMap()

    val count = getShort(directory).toInt() and UNSIGNED_SHORT
    val first = directory + ENTRY_COUNT_SIZE
    val available = (limit() - first) / ENTRY_SIZE

    return (0 until minOf(count, available)).associate { index ->
        val entry = first + index * ENTRY_SIZE
        (getShort(entry).toInt() and UNSIGNED_SHORT) to entry
    }
}

/**
 * Whether there are degrees, minutes or seconds other than zero. Android blanks them out rather than removing them when
 * it hands a photo to an app that may not know where it was taken.
 */
private fun ByteBuffer.hasCoordinateAt(offset: Int): Boolean {
    if (offset < TIFF_HEADER_SIZE || offset > limit() - RATIONAL_SIZE * COORDINATE_RATIONALS) return false

    return (0 until COORDINATE_RATIONALS).any { index -> getInt(offset + index * RATIONAL_SIZE) != 0 }
}

/**
 * Exif data, without its header, that says which way up a picture goes and nothing else.
 */
@Suppress("MagicNumber")
internal fun exifWithOrientation(orientation: Int): ByteArray {
    val size = TIFF_HEADER_SIZE + ENTRY_COUNT_SIZE + ENTRY_SIZE + Int.SIZE_BYTES

    return ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        .putShort(BIG_ENDIAN_MARK.toShort())
        .putShort(TIFF_MARK)
        .putInt(TIFF_HEADER_SIZE)
        .putShort(1)
        .putShort(TAG_ORIENTATION.toShort())
        .putShort(TYPE_SHORT)
        .putInt(1)
        .putShort(orientation.toShort())
        .putShort(0)
        .putInt(0)
        .array()
}
