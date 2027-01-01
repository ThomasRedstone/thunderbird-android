package net.thunderbird.app.ubuntutouch.ui

import net.thunderbird.feature.mail.message.composer.ui.splitRecipientText

/**
 * A saved recipient list as the field text the composer opens with: every saved entry is finished, so it ends with a
 * separator and the row draws it as a chip, as Thunderbird's RecipientSelectView tokenizes the recipients a reply,
 * forward or reopened draft starts with. Text that already ends at a separator, or holds only spaces, is unchanged.
 */
internal fun committedRecipientText(saved: String): String =
    if (splitRecipientText(saved).pending.isBlank()) saved else "${saved.trimEnd()}, "
