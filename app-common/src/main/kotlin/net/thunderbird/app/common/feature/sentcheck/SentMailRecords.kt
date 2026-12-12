package net.thunderbird.app.common.feature.sentcheck

import android.annotation.SuppressLint
import android.content.Context
import kotlin.time.Instant
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory

private const val PREFERENCES_NAME = "sent_check"

/**
 * A message the user sent that is not known to have gone out yet.
 *
 * @property messageId its ID in the local database while it is in the Outbox. The database gives the ID of a deleted
 *   message to a new one, so it only tells apart messages that are still waiting to be sent.
 * @property messageIdHeader its Message-ID, which tells it apart from every other message.
 * @property nextCheckAt when to look for it, or `null` when there is nothing more to do than wait for it to be sent.
 * @property acceptedAt when the server took it, or `null` when it has not.
 * @property isReported whether a notification about it was shown.
 */
internal data class SentMailRecord(
    val accountId: AccountId,
    val messageId: Long,
    val messageIdHeader: String,
    val subject: String?,
    val queuedAt: Instant,
    val nextCheckAt: Instant?,
    val acceptedAt: Instant? = null,
    val isReported: Boolean = false,
)

/**
 * Keeps the messages that still have to be checked on.
 */
internal interface SentMailRecords {
    fun all(): List<SentMailRecord>

    /**
     * Adds the record, or replaces the one for the same message.
     */
    fun save(mail: SentMailRecord)
    fun remove(mail: SentMailRecord)
}

/**
 * Keeps the records in shared preferences of their own, one entry per message.
 *
 * Written to disk before returning: the record is there for when things go wrong, the app being killed right after
 * sending included. Only called from background threads.
 */
@SuppressLint("ApplySharedPref", "UseKtx")
internal class SharedPreferencesSentMailRecords(context: Context) : SentMailRecords {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun all(): List<SentMailRecord> = preferences.all.values.mapNotNull { (it as? String)?.toRecord() }

    override fun save(mail: SentMailRecord) {
        preferences.edit().putString(mail.key, mail.toJson()).commit()
    }

    override fun remove(mail: SentMailRecord) {
        preferences.edit().remove(mail.key).commit()
    }

    private val SentMailRecord.key: String
        get() = "$accountId.$messageIdHeader"

    private fun SentMailRecord.toJson(): String = buildJsonObject {
        put(ACCOUNT_ID, accountId.toString())
        put(MESSAGE_ID, messageId)
        put(MESSAGE_ID_HEADER, messageIdHeader)
        put(SUBJECT, subject)
        put(QUEUED_AT, queuedAt.toEpochMilliseconds())
        put(NEXT_CHECK_AT, nextCheckAt?.toEpochMilliseconds())
        put(ACCEPTED_AT, acceptedAt?.toEpochMilliseconds())
        put(IS_REPORTED, isReported)
    }.toString()

    private fun String.toRecord(): SentMailRecord? {
        return try {
            val json = Json.parseToJsonElement(this).jsonObject
            SentMailRecord(
                accountId = AccountIdFactory.of(requireNotNull(json.string(ACCOUNT_ID))),
                messageId = requireNotNull(json[MESSAGE_ID]?.jsonPrimitive?.longOrNull),
                messageIdHeader = requireNotNull(json.string(MESSAGE_ID_HEADER)),
                subject = json.string(SUBJECT),
                queuedAt = requireNotNull(json.instant(QUEUED_AT)),
                nextCheckAt = json.instant(NEXT_CHECK_AT),
                acceptedAt = json.instant(ACCEPTED_AT),
                isReported = json[IS_REPORTED]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun JsonObject.string(name: String): String? = get(name)?.jsonPrimitive?.contentOrNull

    private fun JsonObject.instant(name: String): Instant? =
        get(name)?.jsonPrimitive?.longOrNull?.let { Instant.fromEpochMilliseconds(it) }

    private companion object {
        const val ACCOUNT_ID = "accountId"
        const val MESSAGE_ID = "messageId"
        const val MESSAGE_ID_HEADER = "messageIdHeader"
        const val SUBJECT = "subject"
        const val QUEUED_AT = "queuedAt"
        const val NEXT_CHECK_AT = "nextCheckAt"
        const val ACCEPTED_AT = "acceptedAt"
        const val IS_REPORTED = "isReported"
    }
}
