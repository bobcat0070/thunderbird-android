package net.thunderbird.app.common.feature.mailscan

import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory

/**
 * The value `messages.folder_id` holds for this folder, for a selection argument.
 *
 * A [FolderId]'s own text is a UUID, which no row's `folder_id` matches.
 */
internal fun FolderId.toFolderIdSelectionArg(): String = LegacyFolderIdFactory.toLegacyId(this).toString()
