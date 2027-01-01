package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test

class FolderDisplayNameTest {
    @Test
    fun `the server's INBOX shows as Inbox, as Thunderbird's folder name formatter does`() {
        assertThat(MailFolder("INBOX", "INBOX").displayName).isEqualTo("Inbox")
        assertThat(MailFolder("inbox", "inbox").displayName).isEqualTo("Inbox")
    }

    @Test
    fun `other folders keep their own name`() {
        assertThat(MailFolder("Sent", "Sent").displayName).isEqualTo("Sent")
        assertThat(MailFolder("Work/INBOX", "INBOX").displayName).isEqualTo("INBOX")
    }

    @Test
    fun `the label is the localized one passed in`() {
        assertThat(folderDisplayName("INBOX", "INBOX", inbox = "Posteingang")).isEqualTo("Posteingang")
    }
}
