package com.fsck.k9.mailstore

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import net.thunderbird.core.common.exception.MessagingException
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class TempFileBodyTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `a body should have its file's content`() {
        val file = temporaryFolder.newFile().apply { writeText("content") }

        val testSubject = TempFileBody(file.path)

        assertThat(testSubject.inputStream.use { it.readBytes().decodeToString() }).isEqualTo("content")
        assertThat(testSubject.size).isEqualTo(7L)
    }

    @Test
    fun `a body whose file is gone should not pass for an empty one`() {
        val testSubject = TempFileBody(File(temporaryFolder.root, "gone").path)

        assertFailure { testSubject.inputStream }.isInstanceOf<MessagingException>()
        assertFailure { testSubject.writeTo(ByteArrayOutputStream()) }.isInstanceOf<MessagingException>()
    }
}
