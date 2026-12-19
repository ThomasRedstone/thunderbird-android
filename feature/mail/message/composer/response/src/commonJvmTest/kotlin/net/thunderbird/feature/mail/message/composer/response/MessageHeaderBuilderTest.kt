package net.thunderbird.feature.mail.message.composer.response

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.internet.MessageIdGenerator
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.internet.UuidGenerator
import java.util.Date
import kotlin.test.Test

class MessageHeaderBuilderTest {
    private val builder = MessageHeaderBuilder(
        MessageIdGenerator(
            object : UuidGenerator {
                override fun randomUuid() = "00000000-0000-0000-0000-000000000001"
            },
        ),
    ).apply {
        sentDate = Date(0)
        from = Address("me@example.org", "Me")
        to = arrayOf(Address("you@example.org"))
        subject = "Hello"
    }

    private fun built(): MimeMessage = MimeMessage().also { builder.build(it) }

    @Test
    fun writesTheBasicHeaders() {
        val message = built()

        assertThat(message.subject).isEqualTo("Hello")
        assertThat(message.from.single().address).isEqualTo("me@example.org")
        assertThat(message.getHeader("To").single()).isEqualTo("you@example.org")
        assertThat(message.messageId).isEqualTo("<00000000-0000-0000-0000-000000000001@example.org>")
    }

    @Test
    fun leavesOutUserAgentUnlessGiven() {
        assertThat(built().getHeader("User-Agent").firstOrNull()).isNull()

        builder.userAgent = "Mail/1.0"

        assertThat(built().getHeader("User-Agent").single()).isEqualTo("Mail/1.0")
    }

    @Test
    fun requestsAReadReceiptFromTheSender() {
        builder.requestReadReceipt = true

        assertThat(built().getHeader("Disposition-Notification-To").single()).isEqualTo("Me <me@example.org>")
    }

    @Test
    fun writesThreadingHeaders() {
        builder.inReplyTo = "<a@x>"
        builder.references = "<a@x>"

        val message = built()

        assertThat(message.getHeader("In-Reply-To").single()).isEqualTo("<a@x>")
        assertThat(message.getHeader("References").single()).isEqualTo("<a@x>")
    }
}
