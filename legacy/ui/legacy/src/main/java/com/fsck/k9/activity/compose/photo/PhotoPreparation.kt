package com.fsck.k9.activity.compose.photo

import android.net.Uri
import com.fsck.k9.activity.misc.Attachment
import java.io.File
import java.io.IOException
import net.thunderbird.legacy.logging.Log

private const val TAG = "PhotoPreparation"
private const val TEMPORARY_FILE_PREFIX = "attachment"
private const val JPEG_EXTENSION = ".jpg"
private val JPEG_EXTENSIONS = setOf("jpg", "jpeg", "jpe", "jfif")

/**
 * How large a smaller copy's file is for the pixels it keeps, next to the original. Copies are saved with a lower
 * quality than cameras use, and HEIC stores the same picture in about half the space a JPEG takes.
 */
private const val JPEG_SIZE_FACTOR = 0.9
private const val HEIC_SIZE_FACTOR = 1.8

/**
 * A size photos can be sent at.
 *
 * @property longSide how many pixels the longer side has at most.
 */
@Suppress("MagicNumber")
internal enum class PhotoSize(val longSide: Int) {
    ORIGINAL(Int.MAX_VALUE),
    LARGE(2048),
    MEDIUM(1280),
    SMALL(800),
}

/**
 * The sizes tried, one after another, to fit a limit. Closer together than the ones to choose from, so that less is
 * given up than has to be.
 */
@Suppress("MagicNumber")
internal val FITTING_LONG_SIDES = listOf(
    PhotoSize.ORIGINAL.longSide,
    3072,
    2560,
    PhotoSize.LARGE.longSide,
    1600,
    PhotoSize.MEDIUM.longSide,
    1024,
    PhotoSize.SMALL.longSide,
)

/**
 * A photo that is attached to a message.
 */
internal class Photo(
    val uri: Uri,
    val file: File,
    val name: String?,
    val traits: PhotoTraits,
)

/**
 * What a message should hold in place of a photo.
 */
internal class PreparedPhoto(
    @JvmField val uri: Uri,
    @JvmField val file: File,
    @JvmField val name: String?,
)

/**
 * How large the photos of a message may be.
 */
internal sealed interface SizeChoice {
    data class UpTo(val longSide: Int) : SizeChoice

    /**
     * As large as they can be with all of the message's attachments taking up no more than [bytes].
     */
    data class Fit(val bytes: Long) : SizeChoice
}

internal sealed interface PreparationResult {
    class Ready(val photos: List<PreparedPhoto>) : PreparationResult

    /**
     * Even the smallest size is too large for the limit.
     */
    data class TooLarge(val bytes: Long) : PreparationResult

    data object Failed : PreparationResult
}

/**
 * @return the photos among the attachments.
 */
internal fun findPhotos(attachments: List<Attachment>): List<Photo> {
    return attachments.mapNotNull { attachment ->
        val file = attachment.fileName?.let(::File)
        val traits = file?.let(PhotoPreparer::inspect)

        traits?.let { Photo(attachment.uri, file, attachment.name, it) }
    }
}

/**
 * About how many bytes photos will have with at most [longSide] pixels on the longer side.
 */
internal fun estimatedSize(photos: List<Photo>, longSide: Int): Long {
    return photos.sumOf { photo ->
        val traits = photo.traits
        if (traits.longSide <= longSide) {
            traits.size
        } else {
            val scale = longSide.toDouble() / traits.longSide
            val factor = if (traits.format == PhotoFormat.HEIC) HEIC_SIZE_FACTOR else JPEG_SIZE_FACTOR
            (traits.size * minOf(1.0, scale * scale * factor)).toLong()
        }
    }
}

/**
 * Makes the copies that are sent in place of photos.
 *
 * @param directory where the copies go. What is not sent in the end is removed from it.
 */
internal class PhotoPreparation(
    private val directory: File,
    private val copier: PhotoCopier = PhotoPreparer,
) {
    /**
     * @param removeLocation whether photos may not keep the place they were taken at.
     * @param otherBytes how much of a limit is taken up by attachments that are left as they are.
     */
    fun prepare(
        photos: List<Photo>,
        removeLocation: Boolean,
        sizeChoice: SizeChoice,
        otherBytes: Long,
    ): PreparationResult {
        return try {
            when (sizeChoice) {
                is SizeChoice.UpTo -> PreparationResult.Ready(copyAll(photos, removeLocation, sizeChoice.longSide))
                is SizeChoice.Fit -> fit(photos, removeLocation, sizeChoice.bytes, otherBytes)
            }
        } catch (e: IOException) {
            Log.w(TAG, e, "A photo could not be changed")
            PreparationResult.Failed
        }
    }

    private fun fit(photos: List<Photo>, removeLocation: Boolean, limit: Long, otherBytes: Long): PreparationResult {
        var total = otherBytes + photos.sumOf { it.traits.size }
        for (longSide in longSidesWorthTrying(photos, limit - otherBytes)) {
            val copies = copyAll(photos, removeLocation, longSide)
            total = otherBytes + sizeWith(photos, copies)
            if (total <= limit) return PreparationResult.Ready(copies)

            copies.forEach { it.file.delete() }
        }

        return PreparationResult.TooLarge(total)
    }

    /**
     * Leaves out the sizes far too large for the limit: every one that is tried means saving all the photos once. The
     * smallest is always among them, as an estimate is no reason to say that nothing fits.
     */
    private fun longSidesWorthTrying(photos: List<Photo>, limit: Long): List<Int> {
        return FITTING_LONG_SIDES.filter { longSide ->
            longSide == FITTING_LONG_SIDES.last() || estimatedSize(photos, longSide) / 2 <= limit
        }
    }

    private fun sizeWith(photos: List<Photo>, copies: List<PreparedPhoto>): Long {
        val copiesByUri = copies.associateBy { it.uri }
        return photos.sumOf { photo -> copiesByUri[photo.uri]?.file?.length() ?: photo.traits.size }
    }

    /**
     * @return copies of the photos that cannot be sent as they are.
     */
    private fun copyAll(photos: List<Photo>, removeLocation: Boolean, longSide: Int): List<PreparedPhoto> {
        val files = mutableListOf<File>()
        try {
            return photos
                .filter { (removeLocation && it.traits.hasLocation) || it.traits.longSide > longSide }
                .map { photo ->
                    val target = File.createTempFile(TEMPORARY_FILE_PREFIX, null, directory)
                    files.add(target)
                    copier.copy(photo.file, target, longSide)
                    PreparedPhoto(photo.uri, target, jpegName(photo.name))
                }
        } catch (e: IOException) {
            files.forEach { it.delete() }
            throw e
        }
    }
}

private fun jpegName(name: String?): String? {
    val extension = name?.substringAfterLast('.', missingDelimiterValue = "")?.lowercase()

    return when (extension) {
        null, in JPEG_EXTENSIONS -> name
        "" -> name + JPEG_EXTENSION
        else -> name.substringBeforeLast('.') + JPEG_EXTENSION
    }
}
