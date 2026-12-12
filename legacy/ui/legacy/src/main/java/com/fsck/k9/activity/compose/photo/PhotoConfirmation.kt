package com.fsck.k9.activity.compose.photo

import android.content.Context
import android.view.View
import android.widget.CheckBox
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.isVisible
import com.fsck.k9.activity.compose.ComposeAttachmentFiles
import com.fsck.k9.activity.compose.SendChecks
import com.fsck.k9.activity.misc.Attachment
import com.fsck.k9.ui.R
import com.fsck.k9.ui.base.R as BaseR
import com.fsck.k9.ui.helper.SizeFormatter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import net.thunderbird.components.core.logging.Logger

private const val PREFERENCES_NAME = "photo_confirmation"
private const val KEY_LIMIT = "limit_megabytes"
private const val DEFAULT_LIMIT_MEGABYTES = 10
private const val BYTES_PER_MEGABYTE = 1_000_000L

/**
 * Asks, before a message is sent, whether its photos should keep the place they were taken at, and how large they
 * should be.
 */
internal object PhotoConfirmation {
    /**
     * Called on the main thread.
     */
    interface Callback {
        /**
         * The message can be sent, with [photos] in place of the originals.
         */
        fun onPhotosReady(photos: List<PreparedPhoto>)

        /**
         * The photos are being worked on, which takes a moment.
         */
        fun onPreparing()

        /**
         * The photos could not be changed, or the reader went back to the message.
         */
        fun onCancelled()
    }

    private class Request(
        val photos: List<Photo>,
        val otherBytes: Long,
        val callback: Callback,
        val logger: Logger,
    )

    /**
     * @param attachments the ones that may be changed.
     * @param allAttachments every one the message has, which is what a limit is for.
     */
    @JvmStatic
    fun check(
        activity: AppCompatActivity,
        attachments: List<Attachment>,
        allAttachments: List<Attachment>,
        logger: Logger,
        callback: Callback,
    ) {
        SendChecks.run(activity, { findPhotos(attachments) }) { photos ->
            if (photos.none { it.traits.hasLocation || it.traits.isLarge }) {
                callback.onPhotosReady(emptyList())
            } else {
                val photoFiles = photos.mapTo(mutableSetOf()) { it.file.path }
                val otherBytes = allAttachments.mapNotNull { it.fileName }
                    .filter { it !in photoFiles }
                    .sumOf { File(it).length() }
                showDialog(activity, Request(photos, otherBytes, callback, logger))
            }
        }
    }

    private fun showDialog(activity: AppCompatActivity, request: Request) {
        val located = request.photos.count { it.traits.hasLocation }
        val hasLarge = request.photos.any { it.traits.isLarge }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.compose_photos_title)
            .setView(R.layout.dialog_compose_photos)
            .setPositiveButton(R.string.compose_photos_send, null)
            .setNegativeButton(R.string.compose_photos_back) { _, _ -> request.callback.onCancelled() }
            .setOnCancelListener { request.callback.onCancelled() }
            .show()
        SendChecks.dismissWith(activity, dialog)

        val view = PhotoDialogView(dialog)
        view.removeLocation.isVisible = located > 0
        // The place is what a reader most likely did not mean to send.
        view.removeLocation.isChecked = located > 0
        view.removeLocation.text = activity.resources.getQuantityString(
            R.plurals.compose_photos_remove_location,
            located,
            located,
        )
        view.sizeSection.isVisible = hasLarge
        view.showSizes(activity, request.photos)
        view.limit.editText?.setText(savedLimit(activity).toString())

        // Set here rather than on the builder, which would close the dialog even when the limit is no number.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val sizeChoice = view.sizeChoice()
            if (sizeChoice == null) {
                view.limit.error = activity.getString(R.string.compose_photos_limit_invalid)
            } else {
                dialog.dismiss()
                if (sizeChoice is SizeChoice.Fit) saveLimit(activity, sizeChoice.bytes / BYTES_PER_MEGABYTE)
                prepare(activity, request, view.removeLocation.isChecked, sizeChoice)
            }
        }
    }

    private fun prepare(
        activity: AppCompatActivity,
        request: Request,
        removeLocation: Boolean,
        sizeChoice: SizeChoice,
    ) {
        val callback = request.callback
        if (!removeLocation && sizeChoice == SizeChoice.UpTo(PhotoSize.ORIGINAL.longSide)) {
            callback.onPhotosReady(emptyList())
            return
        }

        val preparation = PhotoPreparation(
            createFile = { ComposeAttachmentFiles.create(activity) },
            logger = request.logger,
        )
        callback.onPreparing()
        SendChecks.run(
            activity,
            { preparation.prepare(request.photos, removeLocation, sizeChoice, request.otherBytes) },
        ) { result ->
            when (result) {
                is PreparationResult.Ready -> callback.onPhotosReady(result.photos)

                is PreparationResult.TooLarge -> {
                    callback.onCancelled()
                    val size = SizeFormatter(activity.resources).formatSize(result.bytes)
                    val longSide = FITTING_LONG_SIDES.last()
                    showNotSent(activity, activity.getString(R.string.compose_photos_too_large_message, longSide, size))
                }

                // Never sent as they are: the reader asked for the place to be taken out.
                PreparationResult.Failed -> {
                    callback.onCancelled()
                    showNotSent(activity, activity.getString(R.string.compose_photos_failed_message))
                }
            }
        }
    }

    private fun showNotSent(activity: AppCompatActivity, message: String) {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.compose_photos_failed_title)
            .setMessage(message)
            .setPositiveButton(BaseR.string.okay_action, null)
            .show()
        SendChecks.dismissWith(activity, dialog)
    }

    private fun savedLimit(context: Context): Int = preferences(context).getInt(KEY_LIMIT, DEFAULT_LIMIT_MEGABYTES)

    private fun saveLimit(context: Context, megabytes: Long) {
        preferences(context).edit { putInt(KEY_LIMIT, megabytes.toInt()) }
    }

    private fun preferences(context: Context) = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}

/**
 * The dialog's own content.
 */
private class PhotoDialogView(dialog: AlertDialog) {
    val removeLocation: CheckBox = dialog.requireView(R.id.photos_remove_location)
    val sizeSection: View = dialog.requireView(R.id.photos_size_section)
    val limit: TextInputLayout = dialog.requireView(R.id.photos_limit)

    private val sizes: RadioGroup = dialog.requireView(R.id.photos_sizes)
    private val original: RadioButton = dialog.requireView(R.id.photos_size_original)
    private val large: RadioButton = dialog.requireView(R.id.photos_size_large)
    private val medium: RadioButton = dialog.requireView(R.id.photos_size_medium)
    private val small: RadioButton = dialog.requireView(R.id.photos_size_small)
    private val limitHint: View = dialog.requireView(R.id.photos_limit_hint)

    init {
        sizes.setOnCheckedChangeListener { _, checkedId ->
            limit.isVisible = checkedId == R.id.photos_size_limit
            limitHint.isVisible = limit.isVisible
        }
    }

    fun showSizes(context: Context, photos: List<Photo>) {
        val formatter = SizeFormatter(context.resources)
        fun text(id: Int, size: PhotoSize): String {
            return context.getString(id, size.longSide, formatter.formatSize(estimatedSize(photos, size.longSide)))
        }

        original.text = context.getString(
            R.string.compose_photos_size_original,
            formatter.formatSize(photos.sumOf { it.traits.size }),
        )
        large.text = text(R.string.compose_photos_size_large, PhotoSize.LARGE)
        medium.text = text(R.string.compose_photos_size_medium, PhotoSize.MEDIUM)
        small.text = text(R.string.compose_photos_size_small, PhotoSize.SMALL)
    }

    /**
     * @return `null` when a limit is to be kept that is no number.
     */
    fun sizeChoice(): SizeChoice? = when (sizes.checkedRadioButtonId) {
        R.id.photos_size_large -> SizeChoice.UpTo(PhotoSize.LARGE.longSide)

        R.id.photos_size_medium -> SizeChoice.UpTo(PhotoSize.MEDIUM.longSide)

        R.id.photos_size_small -> SizeChoice.UpTo(PhotoSize.SMALL.longSide)

        R.id.photos_size_limit ->
            limit.editText?.text?.toString()?.trim()?.toIntOrNull()
                ?.takeIf { it > 0 }
                ?.let { SizeChoice.Fit(it * BYTES_PER_MEGABYTE) }

        else -> SizeChoice.UpTo(PhotoSize.ORIGINAL.longSide)
    }

    private fun <T : View> AlertDialog.requireView(id: Int): T = requireNotNull(findViewById(id))
}
