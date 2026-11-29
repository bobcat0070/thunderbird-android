package com.fsck.k9.activity.compose

import android.content.Context
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.days

private const val DIRECTORY_NAME = "compose_attachments"
private const val FILE_NAME_PREFIX = "attachment"

/**
 * How long a file is kept after the message it is attached to was last on screen. Only for files that were not removed
 * when their message was done with, as happens when Android ends the app while a message is being written; the message
 * may still be opened again from the list of recent apps.
 */
private val MAXIMUM_AGE = 7.days

/**
 * The copies of attachments a message keeps while it is being written.
 *
 * They are not kept in the app's cache: when the phone's storage is nearly full Android clears that about once a
 * minute, whether or not a message needs what is in it. So they have to be removed by whoever made them.
 */
internal object ComposeAttachmentFiles {
    @JvmStatic
    @Throws(IOException::class)
    fun create(context: Context): File {
        val directory = directory(context)
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Directory for attachments could not be created")
        }

        return File.createTempFile(FILE_NAME_PREFIX, null, directory)
    }

    /**
     * Notes that the message the files are attached to is still being written.
     */
    @JvmStatic
    fun markUsed(context: Context, paths: Collection<String>) {
        val now = System.currentTimeMillis()
        ownFiles(context, paths).forEach { it.setLastModified(now) }
    }

    @JvmStatic
    fun delete(context: Context, paths: Collection<String>) {
        ownFiles(context, paths).forEach { it.delete() }
    }

    /**
     * Removes what messages that were never finished have left behind.
     */
    @JvmStatic
    @JvmOverloads
    fun deleteStale(context: Context, now: Long = System.currentTimeMillis()) {
        directory(context).listFiles().orEmpty()
            .filter { now - it.lastModified() > MAXIMUM_AGE.inWholeMilliseconds }
            .forEach { it.delete() }
    }

    /**
     * Nothing outside the directory is ever touched, whatever paths an attachment was restored with.
     */
    private fun ownFiles(context: Context, paths: Collection<String>): List<File> {
        val directory = directory(context)
        return paths.map(::File).filter { it.parentFile == directory }
    }

    private fun directory(context: Context) = File(context.noBackupFilesDir, DIRECTORY_NAME)
}
