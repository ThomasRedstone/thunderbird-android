package net.thunderbird.feature.mail.message.composer.response

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.startsWith
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.internet.MimeMessage
import kotlin.test.Test
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.core.common.appConfig.PlatformConfigProvider
import net.thunderbird.core.preference.GeneralSettings
import net.thunderbird.core.preference.GeneralSettingsManager

class HtmlQuoteCreatorTest {
    private val resources = object : QuoteResources {
        override fun messageHeaderFrom() = "From:"
        override fun messageHeaderTo() = "To:"
        override fun messageHeaderCc() = "Cc:"
        override fun messageHeaderDate() = "Sent:"
        override fun messageHeaderSubject() = "Subject:"
        override fun noSubject() = "(No subject)"
        override fun messageHeaderSeparator() = "---"
        override fun replyHeader(sender: String) = "$sender wrote:"
        override fun replyHeader(sender: String, sentDate: String) = "On $sentDate, $sender wrote:"
    }
    private val settings = object : GeneralSettingsManager {
        private val state = MutableStateFlow(
            GeneralSettings(
                platformConfigProvider = object : PlatformConfigProvider {
                    override val isDebug = false
                },
            ),
        )

        override fun getSettings(): GeneralSettings = state.value
        override fun getSettingsFlow(): Flow<GeneralSettings> = state
        override fun save(config: GeneralSettings) {
            state.value = config
        }

        override fun getConfig(): GeneralSettings = state.value
        override fun getConfigFlow(): Flow<GeneralSettings> = state
    }
    private val creator = HtmlQuoteCreator(QuoteDateFormatter(settings), resources, TestLogger())

    private val original: Message = MimeMessage().apply {
        setFrom(Address("alice@sender.example", "Alice"))
        setHeader("To", "bob@recipient.example")
        subject = "Subject line"
    }

    @Test
    fun prefixQuoteWrapsBodyContentInBlockquote() {
        val insertable = creator.quoteOriginalHtmlMessage(
            original,
            "<html><body><p>Hi</p></body></html>",
            QuoteStyle.PREFIX,
        )
        insertable.setUserContent("REPLY")

        val result = insertable.toString()
        assertThat(result).contains("<body>REPLY<div class=\"gmail_quote\">")
        assertThat(result).contains("</blockquote></div></body>")
        assertThat(result).contains("wrote:")
    }

    @Test
    fun htmlFragmentIsWrappedInHtmlAndHead() {
        val insertable = creator.quoteOriginalHtmlMessage(original, "<p>Hi</p>", QuoteStyle.PREFIX)

        assertThat(insertable.getQuotedContent()).startsWith("<!DOCTYPE html PUBLIC")
        assertThat(insertable.getQuotedContent()).contains("</html>")
    }

    @Test
    fun headerQuoteListsFromToAndSubject() {
        val insertable = creator.quoteOriginalHtmlMessage(original, "<body>x</body>", QuoteStyle.HEADER)

        val quoted = insertable.getQuotedContent()
        assertThat(quoted).contains("<b>From:</b>")
        assertThat(quoted).contains("<b>To:</b>")
        assertThat(quoted).contains("<b>Subject:</b>")
    }

    @Test
    fun emptyBodyGivesEmptyInsertable() {
        val insertable = creator.quoteOriginalHtmlMessage(original, null, QuoteStyle.HEADER)

        assertThat(insertable.getFooterInsertionPoint()).isEqualTo(insertable.getQuotedContent().length)
    }
}
