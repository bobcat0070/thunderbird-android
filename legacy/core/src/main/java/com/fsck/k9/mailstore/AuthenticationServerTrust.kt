package com.fsck.k9.mailstore

import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime
import net.thunderbird.core.preference.storage.StorageProvider
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.common.mail.Protocols
import net.thunderbird.feature.account.AccountIdFactory

/**
 * How many recent messages the learned server name is judged over.
 */
private const val SAMPLE_SIZE = 50

/**
 * The fewest messages a name is learned from.
 */
private const val MINIMUM_SAMPLES = 20

/**
 * The share of recent messages whose topmost header must carry one name for it to be learned. A server that
 * stamps its mail stamps every message; the headers a sender writes, or a list server added on the way, are a
 * scattering of other names well below this.
 */
private const val REQUIRED_SHARE = 0.9

/**
 * How long a name must stay on top of nearly every arriving message before it is believed.
 *
 * On a server that stamps nothing, the topmost header is whatever the sender wrote, so someone who sends enough
 * forged messages in a row could otherwise have their own name learned within minutes and from then on have their
 * forged passes believed. Holding the share for a day means drowning out every other message the reader gets for a
 * whole day - a flood nobody misses - while a server that stamps its mail holds it without trying.
 */
private val LEARNING_PERIOD = 24.hours

private const val KEY_SUFFIX = "authenticationServerId"
private const val CANDIDATE_KEY_SUFFIX = "authenticationServerCandidate"
private const val CANDIDATE_SINCE_KEY_SUFFIX = "authenticationServerCandidateSince"

private const val GOOGLE_AUTHENTICATION_SERVER = "mx.google.com"

/**
 * Which receiving server's `Authentication-Results` an account believes.
 *
 * Any sender can write that header into their own message, and a mailbox server that adds none of its own leaves
 * the forgery on top. RFC 8601 section 5 answers this by having the reader trust only headers naming a server it
 * was told about, by its authserv-id. Nobody tells the app that, so it is known up front for the providers whose
 * name is fixed and otherwise learned from the mail itself: a server that stamps its mail puts the same name on
 * top of every message, day in, day out. A server that stamps nothing never produces such a name, and then nothing
 * is believed - no brand logos and no ticks, which is the safe way round.
 */
interface AuthenticationServerTrust {
    /**
     * @return the authserv-id this account's server writes, or `null` while none is known.
     */
    fun trustedServerId(accountUuid: String): String?

    /**
     * Records the headers of a message that just arrived, to learn from.
     */
    fun observe(accountUuid: String, headerValues: List<String>)
}

@OptIn(ExperimentalTime::class)
internal class DefaultAuthenticationServerTrust(
    private val storageProvider: StorageProvider,
    private val accountManager: LegacyAccountManager,
    private val clock: Clock,
) : AuthenticationServerTrust {
    private val lock = Any()

    /**
     * Recent topmost server names per account, `null` for a message without the header. Kept in memory: after a
     * restart they are gathered again. What is written is the learned name, and the name on its way to being
     * learned with the time it took the lead, so the [LEARNING_PERIOD] is not started over by every restart.
     */
    private val samples = mutableMapOf<String, ArrayDeque<String?>>()

    /**
     * A provider's fixed name comes first: what was learned from the mail can only ever add trust where none was
     * known, never move it away from the name the provider is known to write.
     */
    override fun trustedServerId(accountUuid: String): String? {
        return knownServerId(accountUuid) ?: storageProvider.storage.getStringOrNull(key(accountUuid))
    }

    override fun observe(accountUuid: String, headerValues: List<String>) {
        synchronized(lock) {
            val recent = samples.getOrPut(accountUuid) { ArrayDeque() }
            recent.addLast(headerValues.firstOrNull()?.let(::authenticationServerIdOf))
            if (recent.size > SAMPLE_SIZE) recent.removeFirst()
            if (recent.size < MINIMUM_SAMPLES) return

            learn(accountUuid, recent.dominantName())
        }
    }

    /**
     * Moves the learning on by what the recent messages say: [dominant] is the name nearly all of them carry, or
     * `null` when no name does. A name is learned once it has held that lead for the [LEARNING_PERIOD]; losing the
     * lead at any point in between starts it over.
     */
    private fun learn(accountUuid: String, dominant: String?) {
        val storage = storageProvider.storage
        val learned = storage.getStringOrNull(key(accountUuid))
        val candidate = storage.getStringOrNull(candidateKey(accountUuid))
        val now = clock.now().toEpochMilliseconds()

        when {
            dominant == null || dominant == learned -> {
                if (candidate != null) forgetCandidate(accountUuid)
            }

            dominant != candidate -> {
                storageProvider.createStorageEditor()
                    .putString(candidateKey(accountUuid), dominant)
                    .putLong(candidateSinceKey(accountUuid), now)
                    .commit()
            }

            now - storage.getLong(candidateSinceKey(accountUuid), now) >= LEARNING_PERIOD.inWholeMilliseconds -> {
                storageProvider.createStorageEditor()
                    .putString(key(accountUuid), dominant)
                    .remove(candidateKey(accountUuid))
                    .remove(candidateSinceKey(accountUuid))
                    .commit()
            }
        }
    }

    private fun forgetCandidate(accountUuid: String) {
        storageProvider.createStorageEditor()
            .remove(candidateKey(accountUuid))
            .remove(candidateSinceKey(accountUuid))
            .commit()
    }

    private fun ArrayDeque<String?>.dominantName(): String? {
        val mostCommon = filterNotNull().groupingBy { it }.eachCount().maxByOrNull { it.value }

        return mostCommon
            ?.takeIf { it.value >= size * REQUIRED_SHARE }
            ?.key
    }

    /**
     * The name for providers where it is fixed, so their accounts are trusted from the first message rather than
     * after the fiftieth.
     */
    private fun knownServerId(accountUuid: String): String? {
        val server = runCatching { AccountIdFactory.of(accountUuid) }.getOrNull()
            ?.let(accountManager::findById)
            ?.incomingServerSettings
            ?: return null
        val host = server.host?.lowercase().orEmpty()

        return when {
            server.type == Protocols.GRAPH -> UNNAMED_AUTHENTICATION_SERVER
            MICROSOFT_HOSTS.any { host == it || host.endsWith(".$it") } -> UNNAMED_AUTHENTICATION_SERVER
            GOOGLE_HOSTS.any { host == it || host.endsWith(".$it") } -> GOOGLE_AUTHENTICATION_SERVER
            else -> null
        }
    }

    private fun key(accountUuid: String) = "$accountUuid.$KEY_SUFFIX"
    private fun candidateKey(accountUuid: String) = "$accountUuid.$CANDIDATE_KEY_SUFFIX"
    private fun candidateSinceKey(accountUuid: String) = "$accountUuid.$CANDIDATE_SINCE_KEY_SUFFIX"

    private companion object {
        val MICROSOFT_HOSTS = listOf("office365.com", "outlook.com", "hotmail.com", "live.com")
        val GOOGLE_HOSTS = listOf("gmail.com", "googlemail.com")
    }
}
