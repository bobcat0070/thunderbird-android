package com.fsck.k9.mail.store.imap

import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.oauth.OAuth2TokenProvider
import com.fsck.k9.mail.ssl.TrustedSocketFactory
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.common.exception.MessagingException

interface ImapStore {
    /**
     * The IMAP prefix combined with the Path delimiter given by the server.
     */
    val combinedPrefix: String?

    @Throws(MessagingException::class)
    fun checkSettings()

    fun getFolder(name: String): ImapFolder

    @Throws(MessagingException::class)
    fun getFolders(): List<FolderListItem>

    fun closeAllConnections()

    fun fetchImapPrefix()

    /**
     * Asks the server how much of its storage limit the mailbox uses.
     *
     * @return the quota the INBOX counts against, or `null` when the server does not support quotas or sets none.
     */
    @Throws(MessagingException::class)
    fun getStorageQuota(): ImapStorageQuota? = null

    companion object : ImapStoreFactory {
        override fun create(
            serverSettings: ServerSettings,
            config: ImapStoreConfig,
            trustedSocketFactory: TrustedSocketFactory,
            oauthTokenProvider: OAuth2TokenProvider?,
            logger: Logger,
        ): ImapStore {
            return RealImapStore(serverSettings, config, trustedSocketFactory, oauthTokenProvider, logger)
        }
    }
}
