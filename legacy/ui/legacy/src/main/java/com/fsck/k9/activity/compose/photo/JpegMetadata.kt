package com.fsck.k9.activity.compose.photo

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * What a JPEG says about itself besides its picture.
 *
 * @property orientation how the picture has to be turned to be seen upright, as Exif numbers it; 1 when it is upright.
 * @property hasLocation whether it says where it was taken.
 */
internal data class JpegMetadata(val orientation: Int, val hasLocation: Boolean)

private const val MARKER_PREFIX = 0xFF
private const val START_OF_IMAGE = 0xD8
private const val END_OF_IMAGE = 0xD9
private const val START_OF_SCAN = 0xDA
private const val APP0 = 0xE0
private const val APP1 = 0xE1
private const val APP2 = 0xE2
private const val APP14 = 0xEE
private const val COMMENT = 0xFE
private const val ESCAPED_DATA = 0x00
private const val APP15 = 0xEF
private const val FIRST_RESTART = 0xD0
private const val LAST_RESTART = 0xD7
private val APPLICATION_SEGMENTS = APP0..APP15
private val RESTART_MARKERS = FIRST_RESTART..LAST_RESTART

/**
 * Markers without a length or content: a temporary one, and the restarts.
 */
private val BARE_MARKERS = RESTART_MARKERS.toSet() + 0x01

private val EXIF_HEADER = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1)
private val XMP_HEADER = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)
private val COLOR_PROFILE_HEADER = "ICC_PROFILE\u0000".toByteArray(Charsets.ISO_8859_1)
private val JFIF_HEADER = "JFIF\u0000".toByteArray(Charsets.ISO_8859_1)
private val ADOBE_HEADER = "Adobe".toByteArray(Charsets.ISO_8859_1)
private val XMP_LOCATION = Regex("GPSL(?:at|ong)itude")

private const val JFIF_SIZE_WITHOUT_THUMBNAIL = 14
private const val LENGTH_SIZE = 2
private const val MAXIMUM_SEGMENT_LENGTH = 0xFFFF
private const val BYTE_MASK = 0xFF
private const val BITS_PER_BYTE = 8

/**
 * @throws IOException when this is not a JPEG, or is one that is cut off before its picture begins.
 */
@Throws(IOException::class)
internal fun readJpegMetadata(input: InputStream): JpegMetadata {
    var orientation = ExifTags.UPRIGHT
    var hasLocation = false

    input.requireStartOfImage()
    var marker = input.readMarker()
    while (marker != START_OF_SCAN && marker != END_OF_IMAGE) {
        val content = if (marker in BARE_MARKERS) ByteArray(0) else input.readSegment()
        if (marker == APP1 && content.startsWith(EXIF_HEADER)) {
            val tags = readExifTags(content.copyOfRange(EXIF_HEADER.size, content.size))
            orientation = tags.orientation
            hasLocation = hasLocation || tags.hasLocation
        } else if (marker == APP1 && content.startsWith(XMP_HEADER)) {
            hasLocation = hasLocation || XMP_LOCATION.containsMatchIn(String(content, Charsets.UTF_8))
        }
        marker = input.readMarker()
    }

    return JpegMetadata(orientation, hasLocation)
}

/**
 * Copies a JPEG without anything that is not needed to show it, the picture itself untouched. What goes is everything
 * that can say where, when and with what it was taken: Exif, XMP, IPTC, comments and thumbnails, and whatever follows
 * the picture in the file, where phones put a moving version of it with a location of its own. What stays is the color
 * profile and which way up it goes.
 *
 * @throws IOException when this is not a JPEG, or is one that is cut off.
 */
@Throws(IOException::class)
internal fun copyJpegWithoutMetadata(input: InputStream, output: OutputStream, orientation: Int) {
    input.requireStartOfImage()
    output.writeMarker(START_OF_IMAGE)
    if (orientation != ExifTags.UPRIGHT) {
        output.writeSegment(APP1, EXIF_HEADER + exifWithOrientation(orientation))
    }

    var marker = input.readMarker()
    while (marker != END_OF_IMAGE) {
        when {
            marker in BARE_MARKERS -> output.writeMarker(marker)

            else -> {
                val content = input.readSegment()
                if (isNeededToShow(marker, content)) output.writeSegment(marker, content)
            }
        }
        marker = if (marker == START_OF_SCAN) input.copyScan(output) else input.readMarker()
    }
    output.writeMarker(END_OF_IMAGE)
}

private fun isNeededToShow(marker: Int, content: ByteArray): Boolean = when (marker) {
    // A longer one carries a thumbnail of its own.
    APP0 -> content.size == JFIF_SIZE_WITHOUT_THUMBNAIL && content.startsWith(JFIF_HEADER)
    APP2 -> content.startsWith(COLOR_PROFILE_HEADER)
    APP14 -> content.startsWith(ADOBE_HEADER)
    COMMENT, in APPLICATION_SEGMENTS -> false
    else -> true
}

/**
 * Copies the picture data that follows a start of scan.
 *
 * @return the marker that ended it: of another segment or scan, or the end of the picture.
 */
private fun InputStream.copyScan(output: OutputStream): Int {
    while (true) {
        val value = readByte()
        if (value != MARKER_PREFIX) {
            output.write(value)
            continue
        }

        var next = readByte()
        while (next == MARKER_PREFIX) next = readByte()

        if (next == ESCAPED_DATA || next in RESTART_MARKERS) {
            output.write(MARKER_PREFIX)
            output.write(next)
        } else {
            return next
        }
    }
}

private fun InputStream.requireStartOfImage() {
    if (readByte() != MARKER_PREFIX || readByte() != START_OF_IMAGE) throw IOException("Not a JPEG")
}

private fun InputStream.readMarker(): Int {
    if (readByte() != MARKER_PREFIX) throw IOException("Expected a JPEG marker")

    var marker = readByte()
    while (marker == MARKER_PREFIX) marker = readByte()
    return marker
}

private fun InputStream.readSegment(): ByteArray {
    val length = (readByte() shl BITS_PER_BYTE) or readByte()
    if (length < LENGTH_SIZE) throw IOException("Invalid JPEG segment length")

    val content = ByteArray(length - LENGTH_SIZE)
    var offset = 0
    while (offset < content.size) {
        val count = read(content, offset, content.size - offset)
        if (count < 0) throw EOFException("JPEG cut off")
        offset += count
    }
    return content
}

private fun InputStream.readByte(): Int {
    return read().also { if (it < 0) throw EOFException("JPEG cut off") }
}

private fun OutputStream.writeMarker(marker: Int) {
    write(MARKER_PREFIX)
    write(marker)
}

private fun OutputStream.writeSegment(marker: Int, content: ByteArray) {
    val length = content.size + LENGTH_SIZE
    check(length <= MAXIMUM_SEGMENT_LENGTH)

    writeMarker(marker)
    write(length shr BITS_PER_BYTE)
    write(length and BYTE_MASK)
    write(content)
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
    return size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
}
