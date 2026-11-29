package com.fsck.k9.activity.compose

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.exists
import assertk.assertions.isBetween
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.K9RobolectricTest
import java.io.File
import kotlin.time.Duration.Companion.days
import org.junit.Test

class ComposeAttachmentFilesTest : K9RobolectricTest() {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `files should not be in the cache`() {
        val file = ComposeAttachmentFiles.create(context)

        assertThat(file).exists()
        assertThat(file.startsWith(context.cacheDir)).isFalse()
        assertThat(ComposeAttachmentFiles.create(context)).isNotEqualTo(file)
    }

    @Test
    fun `only files of the directory should be deleted`() {
        val file = ComposeAttachmentFiles.create(context)
        val outside = File.createTempFile("outside", null, context.filesDir)
        val disguised = "${file.parent}/../../files/${outside.name}"

        ComposeAttachmentFiles.delete(context, listOf(file.path, outside.path, disguised))

        assertThat(file.exists()).isFalse()
        assertThat(outside.exists()).isTrue()
    }

    @Test
    fun `files of messages that were never finished should be deleted after a week`() {
        val now = System.currentTimeMillis()
        val old = ComposeAttachmentFiles.create(context).apply { setLastModified(now - 8.days.inWholeMilliseconds) }
        val recent = ComposeAttachmentFiles.create(context).apply { setLastModified(now - 6.days.inWholeMilliseconds) }

        ComposeAttachmentFiles.deleteStale(context, now)

        assertThat(old.exists()).isFalse()
        assertThat(recent.exists()).isTrue()
    }

    @Test
    fun `files of a message that is still being written should count as new`() {
        val now = System.currentTimeMillis()
        val file = ComposeAttachmentFiles.create(context).apply { setLastModified(now - 8.days.inWholeMilliseconds) }

        ComposeAttachmentFiles.markUsed(context, listOf(file.path))

        assertThat(file.lastModified()).isBetween(now - 2_000, now + 60_000)
    }
}
