package net.thunderbird.app.common.feature.sentcheck

import android.content.Context
import androidx.core.content.edit
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import net.thunderbird.core.android.testing.RobolectricTest
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test
import org.robolectric.RuntimeEnvironment

class SharedPreferencesSentMailRecordsTest : RobolectricTest() {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val testSubject = SharedPreferencesSentMailRecords(context)

    @Test
    fun `records should read back as saved`() {
        val full = createRecord(messageId = 1).copy(
            acceptedAt = QUEUED_AT + 1.minutes,
            nextCheckAt = QUEUED_AT + 6.minutes,
            isReported = true,
        )
        val sparse = createRecord(messageId = 2).copy(subject = null, nextCheckAt = null)

        testSubject.save(full)
        testSubject.save(sparse)

        assertThat(testSubject.all()).containsExactlyInAnyOrder(full, sparse)
    }

    @Test
    fun `a removed record should be gone`() {
        val kept = createRecord(messageId = 1)
        val removed = createRecord(messageId = 2)
        testSubject.save(kept)
        testSubject.save(removed)

        testSubject.remove(removed)

        assertThat(testSubject.all()).containsExactly(kept)
    }

    @Test
    fun `records of different messages with the same local ID should be kept apart`() {
        val earlier = createRecord(messageId = 1)
        val later = createRecord(messageId = 1).copy(messageIdHeader = "<later@domain.example>")

        testSubject.save(earlier)
        testSubject.save(later)

        assertThat(testSubject.all()).containsExactlyInAnyOrder(earlier, later)
    }

    @Test
    fun `a damaged record should be skipped`() {
        val record = createRecord(messageId = 1)
        testSubject.save(record)
        context.getSharedPreferences("sent_check", Context.MODE_PRIVATE).edit {
            putString("damaged", "{\"messageId\":")
            putString("incomplete", "{}")
        }

        assertThat(testSubject.all()).containsExactly(record)
    }

    private fun createRecord(messageId: Long) = SentMailRecord(
        accountId = ACCOUNT_ID,
        messageId = messageId,
        messageIdHeader = "<$messageId@domain.example>",
        subject = "Subject with \"quotes\"",
        queuedAt = QUEUED_AT,
        nextCheckAt = QUEUED_AT + 5.minutes,
    )

    private companion object {
        val ACCOUNT_ID = AccountIdFactory.create()
        val QUEUED_AT = Instant.fromEpochMilliseconds(1_000_000_000_000)
    }
}
