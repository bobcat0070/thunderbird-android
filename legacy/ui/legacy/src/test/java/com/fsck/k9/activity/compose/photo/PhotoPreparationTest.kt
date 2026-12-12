package com.fsck.k9.activity.compose.photo

import android.net.Uri
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.extracting
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import com.fsck.k9.K9RobolectricTest
import com.fsck.k9.activity.misc.Attachment
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.imageio.ImageIO
import net.thunderbird.components.core.logging.testing.TestLogger
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PhotoPreparationTest : K9RobolectricTest() {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val directory by lazy { temporaryFolder.newFolder() }
    private val copier = FakePhotoCopier()
    private val testSubject by lazy { PhotoPreparation(createFile = ::createFile, TestLogger(), copier) }

    @Test
    fun `photos should be told by their content rather than their name`() {
        val photos = findPhotos(
            listOf(
                attachment("located.jpg", jpegWithLocation()),
                attachment("document.pdf", jpeg()),
                attachment("notes.txt", "Just text, long enough to look at".toByteArray()),
                attachment("empty.jpg", ByteArray(0)),
                attachment("broken.jpg", jpegWithLocation().copyOf(20)),
            ),
        )

        assertThat(photos).extracting { it.name to it.traits.hasLocation }
            .containsExactly("located.jpg" to true, "document.pdf" to false)
    }

    @Test
    fun `a photo that cannot lose its location any other way should be copied without it`() {
        val photos = findPhotos(listOf(attachment("Holiday.JPG", jpegWithLocation())))

        val result = PhotoPreparation(createFile = ::createFile, TestLogger())
            .prepare(photos, true, SizeChoice.UpTo(ORIGINAL), otherBytes = 0)

        val photo = result.ready().single()
        assertThat(photo.name).isEqualTo("Holiday.JPG")
        assertThat(photo.file.inputStream().use(::readJpegMetadata).hasLocation).isFalse()
    }

    @Test
    fun `photos with nothing to change should be left alone`() {
        val photos = listOf(photo("plain.jpg", longSide = 4000), photo("located.jpg", hasLocation = true))

        val result = testSubject.prepare(photos, false, SizeChoice.UpTo(ORIGINAL), otherBytes = 0)

        assertThat(result.ready()).isEmpty()
    }

    @Test
    fun `a size should only be applied to photos that are larger`() {
        val photos = listOf(photo("large.jpg", longSide = 4000), photo("small.jpg", longSide = 1200))

        val result = testSubject.prepare(photos, false, SizeChoice.UpTo(1280), otherBytes = 0)

        assertThat(result.ready()).extracting { it.name }.containsExactly("large.jpg")
        assertThat(copier.longSides).containsExactly(1280)
    }

    @Test
    fun `copies should be named as the JPEGs they are`() {
        val photos = listOf("a.heic", "b.jpeg", "c", "d.HEIF").map { photo(it, longSide = 4000) }

        val result = testSubject.prepare(photos, false, SizeChoice.UpTo(800), otherBytes = 0)

        assertThat(result.ready()).extracting { it.name }.containsExactly("a.jpg", "b.jpeg", "c.jpg", "d.jpg")
    }

    @Test
    fun `photos that fit a limit should be left alone`() {
        val photos = listOf(photo("large.jpg", longSide = 4000, size = 4_000))

        val result = testSubject.prepare(photos, false, SizeChoice.Fit(5_000), otherBytes = 1_000)

        assertThat(result.ready()).isEmpty()
    }

    @Test
    fun `a limit should be kept with the largest size that fits it`() {
        val photos = listOf(photo("large.jpg", longSide = 4000, size = 4_000))

        // The copies have one byte for each pixel of the longer side.
        val result = testSubject.prepare(photos, false, SizeChoice.Fit(1_500), otherBytes = 0)

        assertThat(result.ready().single().file.length()).isEqualTo(1280L)
    }

    @Test
    fun `other attachments should take up part of the limit`() {
        val photos = listOf(photo("large.jpg", longSide = 4000, size = 4_000))

        val result = testSubject.prepare(photos, false, SizeChoice.Fit(1_500), otherBytes = 300)

        assertThat(result.ready().single().file.length()).isEqualTo(1024L)
    }

    @Test
    fun `a copy that only lost its location should count with the size it came out at`() {
        val photos = listOf(photo("located.jpg", longSide = 1200, size = 2_000, hasLocation = true))

        val result = testSubject.prepare(photos, true, SizeChoice.Fit(1_500), otherBytes = 0)

        assertThat(result.ready().single().file.length()).isEqualTo(1200L)
    }

    @Test
    fun `photos that fit at no size should say how large they are and leave no copies behind`() {
        val photos = listOf("a.jpg", "b.jpg").map { photo(it, longSide = 4000, size = 4_000) }

        val result = testSubject.prepare(photos, false, SizeChoice.Fit(1_500), otherBytes = 100)

        assertThat(result).isEqualTo(PreparationResult.TooLarge(1_700))
        assertThat(directory.listFiles().orEmpty().toList()).isEmpty()
    }

    @Test
    fun `sizes far too large for a limit should not be tried`() {
        val photos = listOf(photo("large.jpg", longSide = 4000, size = 40_000))

        testSubject.prepare(photos, false, SizeChoice.Fit(1_000), otherBytes = 0)

        assertThat(copier.longSides).containsExactly(800)
    }

    @Test
    fun `other attachments over the limit should not be an excuse to try every size`() {
        val photos = listOf(photo("large.jpg", longSide = 4000, size = 4_000))

        val result = testSubject.prepare(photos, false, SizeChoice.Fit(1_000), otherBytes = 5_000)

        assertThat(result).isEqualTo(PreparationResult.TooLarge(5_800))
        assertThat(copier.longSides).containsExactly(800)
    }

    @Test
    fun `a photo that cannot be changed should fail the lot and leave no copies behind`() {
        val photos = listOf(photo("first.jpg", longSide = 4000), photo("broken.jpg", longSide = 4000))
        copier.failingName = "broken.jpg"

        val result = testSubject.prepare(photos, false, SizeChoice.UpTo(800), otherBytes = 0)

        assertThat(result).isEqualTo(PreparationResult.Failed)
        assertThat(directory.listFiles().orEmpty().toList()).isEmpty()
    }

    @Test
    fun `a size should be estimated from the pixels that are kept`() {
        val photos = listOf(
            photo("large.jpg", longSide = 4000, size = 4_000_000),
            photo("small.jpg", longSide = 1000, size = 100_000),
        )

        assertThat(estimatedSize(photos, 2000)).isEqualTo(900_000L + 100_000L)
        assertThat(estimatedSize(photos, ORIGINAL)).isEqualTo(4_100_000L)
    }

    private fun createFile(): File = File.createTempFile("copy", null, directory)

    private fun PreparationResult.ready(): List<PreparedPhoto> {
        assertThat(this).isInstanceOf<PreparationResult.Ready>()
        return (this as PreparationResult.Ready).photos
    }

    private fun photo(
        name: String,
        longSide: Int = 1000,
        size: Long = 4_000,
        hasLocation: Boolean = false,
    ) = Photo(
        uri = Uri.parse("content://photos/$name"),
        file = File(temporaryFolder.root, name),
        name = name,
        traits = PhotoTraits(PhotoFormat.JPEG, hasLocation, width = longSide, height = longSide * 3 / 4, size = size),
    )

    private fun attachment(name: String, content: ByteArray): Attachment {
        val file = File(temporaryFolder.root, name).apply { writeBytes(content) }

        return Attachment.createAttachment(Uri.parse("content://photos/$name"), 1, "image/jpeg", false, false)
            .deriveWithMetadataLoaded("image/jpeg", name, content.size.toLong())
            .deriveWithLoadComplete(file.absolutePath)
    }

    private fun jpeg(): ByteArray {
        val output = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(16, 8, BufferedImage.TYPE_INT_RGB), "jpg", output)
        return output.toByteArray()
    }

    private fun jpegWithLocation(): ByteArray {
        val xmp = "http://ns.adobe.com/xap/1.0/\u0000<x exif:GPSLatitude=\"47,36N\"/>".toByteArray()

        return bytes(0xFF, 0xD8) + bytes(0xFF, 0xE1, 0, xmp.size + 2) + xmp + jpeg().drop(2)
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private companion object {
        val ORIGINAL = PhotoSize.ORIGINAL.longSide
    }
}

/**
 * Writes copies with one byte for each pixel of the longer side.
 */
private class FakePhotoCopier : PhotoCopier {
    val longSides = mutableListOf<Int>()
    var failingName: String? = null

    override fun copy(source: File, target: File, longSide: Int) {
        if (source.name == failingName) throw IOException("Broken photo")

        longSides.add(longSide)
        target.writeBytes(ByteArray(longSide.coerceAtMost(1200.takeIf { source.name == "located.jpg" } ?: 4000)))
    }
}
