package net.thunderbird.app.common.feature.packages

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.k9mail.legacy.mailstore.MessageStoreManager
import com.fsck.k9.activity.MessageSearchActivity
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.mail.internet.MessageExtractor
import com.fsck.k9.mailstore.LocalStoreProvider
import com.fsck.k9.message.extractors.Carrier
import com.fsck.k9.message.extractors.findTrackingNumbersInText
import com.fsck.k9.message.extractors.messagePlainText
import com.fsck.k9.view.LinkConfirmation
import com.fsck.k9.view.LinkConfirmationActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import net.thunderbird.app.common.feature.mailscan.DOWNLOADED_CONDITION
import net.thunderbird.app.common.feature.mailscan.NOT_DOWNLOADED_CONDITION
import net.thunderbird.app.common.feature.mailscan.StoredMailHeader
import net.thunderbird.app.common.feature.mailscan.containsAny
import net.thunderbird.app.common.feature.mailscan.downloadStoredMessage
import net.thunderbird.app.common.feature.mailscan.loadStoredMessage
import net.thunderbird.app.common.feature.mailscan.openStoredMessage
import net.thunderbird.app.common.feature.mailscan.storedMailHeaders
import net.thunderbird.app.common.feature.mailscan.toKey
import net.thunderbird.app.common.feature.packages.ShippingMailCache.CachedMail
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.packages.ParcelCarrier
import net.thunderbird.feature.packages.ParcelNumber
import net.thunderbird.feature.packages.ShippingMail
import net.thunderbird.feature.packages.ShippingMailSource

/**
 * Words in a subject that make a mail worth reading for tracking numbers.
 */
private val SHIPPING_SUBJECT_WORDS = listOf(
    "ship", "track", "deliver", "package", "parcel", "order", "dispatch", "on its way", "on the way", "in transit",
    "arriving", "usps", "fedex", "dhl", "ups ",
    // USPS Informed Delivery: "Your Daily Digest for Mon, 11/23 is ready to view".
    "daily digest",
)

/**
 * Words in the stored preview that do the same, for shops whose subjects say nothing.
 */
private val SHIPPING_PREVIEW_WORDS = listOf("tracking", "1z")

private val SHIPPING_CONDITION =
    "(${containsAny("messages.subject", SHIPPING_SUBJECT_WORDS)} OR " +
        "${containsAny("messages.preview", SHIPPING_PREVIEW_WORDS)})"

/**
 * How much of a mail's text is kept for reading its status: an update says where the parcel is near the top.
 */
private const val MAX_TEXT_LENGTH = 4000

/**
 * Where a link in HTML mail goes, which the text gives after the link's words: " <https://...>". Tracking links run
 * to hundreds of characters, and a digest with a dozen of them would push its packages past [MAX_TEXT_LENGTH].
 */
private val LINK_TARGET = Regex(""" ?<https?://[^>\s]*>""")

/**
 * What is kept of a shipping mail's [fullText] for reading where its parcels are: its words without link targets,
 * up to [MAX_TEXT_LENGTH].
 */
internal fun keptShippingText(fullText: String): String = fullText.replace(LINK_TARGET, "").take(MAX_TEXT_LENGTH)

/**
 * Reads shipping mail from the stores of every account for the Packages screen.
 *
 * What each mail holds is kept, on the device, by [cache], so opening Packages again reads only new mail.
 */
@Suppress("LongParameterList")
internal class LegacyShippingMailSource(
    private val context: Context,
    private val accountManager: LegacyAccountManager,
    private val messageStoreManager: MessageStoreManager,
    private val localStoreProvider: LocalStoreProvider,
    private val messagingController: MessagingController,
    private val linkConfirmation: LinkConfirmation,
    private val cache: ShippingMailCache,
    private val messageExtractor: MessageExtractor,
    private val logger: Logger,
) : ShippingMailSource {
    /**
     * Reads mails side by side, as many at a time as there are processors: turning a mail's HTML into text takes a
     * few hundred milliseconds, and a cold start reads every shipping mail of the window.
     */
    private val readDispatcher = Dispatchers.IO.limitedParallelism(Runtime.getRuntime().availableProcessors())

    override suspend fun shippingMails(since: Long): List<ShippingMail> = coroutineScope {
        cache.load()
        val headers = withContext(Dispatchers.IO) { headers(since, DOWNLOADED_CONDITION) }
        val keys = headers.map { header -> header.reference.toKey() }
        val mails = headers.zip(keys) { header, key ->
            async(readDispatcher) {
                cache[key] ?: CachedMail(read(header, key)).also { cache[key] = it }
            }
        }.awaitAll().mapNotNull { it.mail }
        cache.save(keys.toSet())
        mails
    }

    @Suppress("ReturnCount")
    private fun read(header: StoredMailHeader, key: String): ShippingMail? {
        val message = loadStoredMessage(localStoreProvider, header.reference, logger) ?: return null
        // The text is made once: from HTML that is the slow part, and both the numbers and the status read it.
        val fullText = listOfNotNull(header.subject, messagePlainText(message, messageExtractor)).joinToString("\n")
        val parcels = findTrackingNumbersInText(fullText).map { trackingNumber ->
            ParcelNumber(
                carrier = trackingNumber.carrier.toParcelCarrier(),
                number = trackingNumber.number,
                trackingUrl = trackingNumber.url,
            )
        }
        if (parcels.isEmpty()) return null

        val text = keptShippingText(fullText)
        return ShippingMail(
            key = key,
            date = header.date,
            senderName = header.senderName,
            subject = header.subject,
            parcels = parcels,
            text = text,
            senderAddress = header.senderAddress,
        )
    }

    override suspend fun notDownloadedCount(since: Long): Int = withContext(Dispatchers.IO) {
        headers(since, NOT_DOWNLOADED_CONDITION).size
    }

    override suspend fun downloadMails(
        since: Long,
        onProgress: (done: Int, total: Int) -> Unit,
    ): Int {
        val headers = withContext(Dispatchers.IO) { headers(since, NOT_DOWNLOADED_CONDITION) }
        var downloaded = 0
        headers.forEachIndexed { index, header ->
            if (downloadStoredMessage(messagingController, header.reference)) downloaded++
            onProgress(index + 1, headers.size)
        }
        return downloaded
    }

    override fun openMail(key: String) {
        openStoredMessage(context, key)
    }

    override fun searchAllMail(query: String) {
        val intent = Intent(context, MessageSearchActivity::class.java)
            .setAction(Intent.ACTION_SEARCH)
            .putExtra(SearchManager.QUERY, query)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /**
     * Opens straight away a carrier's page built from a tracking number; anything else goes through the link check.
     */
    override fun openTrackingPage(url: String) {
        if (!linkConfirmation.openTrackingPage(context, url)) {
            LinkConfirmationActivity.start(context, Uri.parse(url))
        }
    }

    private fun headers(since: Long, downloadCondition: String): List<StoredMailHeader> = storedMailHeaders(
        accountManager = accountManager,
        messageStoreManager = messageStoreManager,
        since = since,
        condition = "$SHIPPING_CONDITION AND $downloadCondition",
    )
}

private fun Carrier.toParcelCarrier(): ParcelCarrier = when (this) {
    Carrier.UPS -> ParcelCarrier.UPS
    Carrier.USPS -> ParcelCarrier.USPS
    Carrier.FEDEX -> ParcelCarrier.FEDEX
    Carrier.DHL -> ParcelCarrier.DHL
}
