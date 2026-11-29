package com.fsck.k9.activity.compose.photo

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test

private const val ORIENTATION = 0x0112
private const val GPS_DIRECTORY = 0x8825
private const val TURNED_RIGHT = 6

class JpegMetadataTest {
    @Test
    fun `a photo's orientation and location should be read in both byte orders`() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            val photo = jpeg(exif(order, TURNED_RIGHT, degrees = 47))

            assertThat(photo.inputStream().let(::readJpegMetadata), order.toString())
                .isEqualTo(JpegMetadata(orientation = TURNED_RIGHT, hasLocation = true))
        }
    }

    @Test
    fun `a location that was blanked out should not count`() {
        val photo = jpeg(exif(ByteOrder.LITTLE_ENDIAN, TURNED_RIGHT, degrees = 0))

        assertThat(readJpegMetadata(photo.inputStream()).hasLocation).isFalse()
    }

    @Test
    fun `a location in XMP should count`() {
        val photo = jpeg(segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x exif:GPSLatitude=\"47,36N\"/>".latin1()))

        assertThat(readJpegMetadata(photo.inputStream()).hasLocation).isTrue()
    }

    @Test
    fun `a photo without metadata should be upright and nowhere`() {
        assertThat(readJpegMetadata(jpeg().inputStream()))
            .isEqualTo(JpegMetadata(orientation = 1, hasLocation = false))
    }

    @Test
    fun `damaged Exif data should read as far as it can`() {
        val exif = exif(ByteOrder.BIG_ENDIAN, TURNED_RIGHT, degrees = 47)
        for (length in 0 until exif.size - 4) {
            readJpegMetadata(jpeg(segment(0xE1, exif.copyOfRange(4, 4 + length))).inputStream())
        }
    }

    @Test
    fun `a directory that points at nowhere should be ignored`() {
        for (offset in listOf(-1, 0, Int.MAX_VALUE, Int.MIN_VALUE, 1_000_000)) {
            val tiff = ByteBuffer.allocate(8).putShort(0x4D4D).putShort(42).putInt(offset).array()

            assertThat(readExifTags(tiff)).isEqualTo(ExifTags(orientation = 1, hasLocation = false))
        }
    }

    @Test
    fun `a copy should keep the picture, its color profile and which way up it goes`() {
        val profile = segment(0xE2, "ICC_PROFILE\u0000 sRGB".latin1())
        val jfif = segment(0xE0, "JFIF\u0000".latin1() + ByteArray(9))
        val photo = jpeg(
            jfif,
            exif(ByteOrder.LITTLE_ENDIAN, TURNED_RIGHT, degrees = 47),
            segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x/>".latin1()),
            profile,
            segment(0xE2, "MPF\u0000".latin1() + ByteArray(40)),
            segment(0xED, "Photoshop 3.0\u0000Seattle".latin1()),
            segment(0xFE, "taken at home".latin1()),
        )

        val copy = copyOf(photo + "ftypmp42 a moving picture".latin1())

        val orientationOnly = segment(0xE1, "Exif\u0000\u0000".latin1() + exifWithOrientation(TURNED_RIGHT))
        assertThat(copy.hex()).isEqualTo(jpeg(orientationOnly, jfif, profile).hex())
        assertThat(readJpegMetadata(copy.inputStream()))
            .isEqualTo(JpegMetadata(orientation = TURNED_RIGHT, hasLocation = false))
    }

    @Test
    fun `an upright photo's copy should carry no Exif data at all`() {
        val copy = copyOf(jpeg(exif(ByteOrder.BIG_ENDIAN, orientation = 1, degrees = 47)))

        assertThat(copy.hex()).isEqualTo(jpeg().hex())
    }

    @Test
    fun `a thumbnail should be left out`() {
        val copy = copyOf(jpeg(segment(0xE0, "JFIF\u0000".latin1() + ByteArray(9) + ByteArray(300))))

        assertThat(copy.hex()).isEqualTo(jpeg().hex())
    }

    @Test
    fun `a picture in several scans should be copied whole`() {
        val scans = bytes(0xFF, 0xD8) + segment(0xDB, ByteArray(65)) + scan(1, 2, 3) + segment(0xC4, ByteArray(20)) +
            scan(4, 0xFF, 0x00, 5, 0xFF, 0xD0, 6) + segment(0xDD, ByteArray(2)) + scan(7) + bytes(0xFF, 0xD9)

        assertThat(copyOf(scans).hex()).isEqualTo(scans.hex())
    }

    @Test
    fun `a photo that is cut off, or is none, should not be copied`() {
        val photo = jpeg(exif(ByteOrder.BIG_ENDIAN, TURNED_RIGHT, degrees = 47))

        for (length in 0 until photo.size) {
            assertFailure { copyOf(photo.copyOf(length)) }.isInstanceOf<IOException>()
        }
        assertFailure { copyOf("GIF89a, not a photo".latin1()) }.isInstanceOf<IOException>()
    }

    private fun copyOf(photo: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        val orientation = readJpegMetadata(photo.inputStream()).orientation
        copyJpegWithoutMetadata(photo.inputStream(), output, orientation)
        return output.toByteArray()
    }

    private fun jpeg(vararg segments: ByteArray): ByteArray {
        return bytes(0xFF, 0xD8) + segments.fold(ByteArray(0), ByteArray::plus) + segment(0xDB, ByteArray(65)) +
            scan(0x12, 0xFF, 0x00, 0x34, 0xFF, 0xD3, 0x56) + bytes(0xFF, 0xD9)
    }

    private fun scan(vararg data: Int) = segment(0xDA, ByteArray(10)) + bytes(*data)

    private fun segment(marker: Int, content: ByteArray): ByteArray {
        val length = content.size + 2
        return bytes(0xFF, marker, length shr 8, length and 0xFF) + content
    }

    private fun exif(order: ByteOrder, orientation: Int, degrees: Int): ByteArray {
        val mark = if (order == ByteOrder.LITTLE_ENDIAN) 0x4949 else 0x4D4D
        val gpsOffset = 8 + 2 + 2 * 12 + 4
        val coordinateOffset = gpsOffset + 2 + 12 + 4
        val tiff = ByteBuffer.allocate(coordinateOffset + 24).order(order)
            .putShort(mark.toShort()).putShort(42).putInt(8)
            .putShort(2)
            .putShort(ORIENTATION.toShort()).putShort(3).putInt(1).putShort(orientation.toShort()).putShort(0)
            .putShort(GPS_DIRECTORY.toShort()).putShort(4).putInt(1).putInt(gpsOffset)
            .putInt(0)
            .putShort(1)
            .putShort(2).putShort(5).putInt(3).putInt(coordinateOffset)
            .putInt(0)
            .putInt(degrees).putInt(1).putInt(0).putInt(1).putInt(0).putInt(1)

        return segment(0xE1, "Exif\u0000\u0000".latin1() + tiff.array())
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun String.latin1() = toByteArray(Charsets.ISO_8859_1)

    private fun ByteArray.hex() = joinToString(" ") { "%02x".format(it) }
}
