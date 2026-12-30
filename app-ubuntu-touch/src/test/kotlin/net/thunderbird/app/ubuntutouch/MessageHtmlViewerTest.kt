package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContentChoice
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MessageHtmlViewerTest {
    @get:Rule
    val directory = TemporaryFolder()

    @Test
    fun `helper gets an owner-only copy of the document and only web links are opened`() {
        val record = directory.newFile("record")
        val helper = script(
            """
            doc="${'$'}2"
            stat -c %a "${'$'}doc" > "${record.path}"
            cat "${'$'}doc" >> "${record.path}"
            echo >> "${record.path}"
            echo "${'$'}@" >> "${record.path}"
            echo "link https://example.com/a"
            echo "link javascript:alert(1)"
            echo "link file:///etc/passwd"
            echo "noise"
            echo "link http://example.org/b"
            """,
        )
        val opened = CopyOnWriteArrayList<URI>()
        val work = File(directory.root, "work")
        var process: Process? = null
        val viewer = QtWebEngineMessageViewer(helper, work, { opened += it }) {
            ProcessBuilder(it).start().also { started -> process = started }
        }

        viewer.open(MessageHtmlDocument("<p>Hi<img src=\"https://example.com/i.png\"></p>", "Subject"))
        assertThat(process!!.waitFor(10, TimeUnit.SECONDS)).isTrue()
        waitUntil { work.listFiles().orEmpty().isEmpty() && opened.size == 2 }

        val lines = record.readLines()
        assertThat(lines[0]).isEqualTo("600")
        assertThat(lines[1]).isEqualTo("<p>Hi<img src=\"https://example.com/i.png\"></p>")
        assertThat(lines[2].endsWith("--subject Subject --has-remote-images")).isTrue()
        assertThat(opened).containsExactly(URI("https://example.com/a"), URI("http://example.org/b"))
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(work.toPath()))).isEqualTo("rwx------")
    }

    @Test
    fun `reader's show-pictures choice decides the helper flags`() {
        val record = directory.newFile()
        val helper = script("""echo "${'$'}@" > "${record.path}"""")
        fun flags(choice: ReaderRemoteContentChoice): String {
            var process: Process? = null
            val viewer = QtWebEngineMessageViewer(helper, File(directory.root, "work-$choice"), {}) {
                ProcessBuilder(it).start().also { started -> process = started }
            }
            viewer.open(MessageHtmlDocument("<img src=\"https://example.com/i.png\">", "S", choice))
            assertThat(process!!.waitFor(10, TimeUnit.SECONDS)).isTrue()
            return record.readText().trim().substringAfter("--subject S").trim()
        }

        assertThat(flags(ReaderRemoteContentChoice.Undecided)).isEqualTo("--has-remote-images")
        assertThat(flags(ReaderRemoteContentChoice.Allowed)).isEqualTo("--remote-images")
        assertThat(flags(ReaderRemoteContentChoice.Blocked)).isEqualTo("")
    }

    @Test
    fun `dark theme asks the helper for a dark view`() {
        val record = directory.newFile("record")
        val helper = script("""echo "${'$'}@" > "${record.path}"""")
        var process: Process? = null
        val viewer = QtWebEngineMessageViewer(helper, File(directory.root, "work"), {}, darkMode = { true }) {
            ProcessBuilder(it).start().also { started -> process = started }
        }

        viewer.open(MessageHtmlDocument("<p>Hi</p>", "Subject"))
        assertThat(process!!.waitFor(10, TimeUnit.SECONDS)).isTrue()

        assertThat(record.readText().trim().endsWith("--subject Subject --dark")).isTrue()
    }

    @Test
    fun `close ends a running helper and removes its document, and is harmless when none runs`() {
        val helper = script("exec sleep 60")
        val work = File(directory.root, "work")
        var process: Process? = null
        val viewer = QtWebEngineMessageViewer(helper, work, {}) {
            ProcessBuilder(it).start().also { started -> process = started }
        }
        viewer.close()

        viewer.open(MessageHtmlDocument("<p>Hi</p>", "Subject"))
        assertThat(work.listFiles().orEmpty().size).isEqualTo(1)
        viewer.close()

        assertThat(process!!.waitFor(10, TimeUnit.SECONDS)).isTrue()
        waitUntil { work.listFiles().orEmpty().isEmpty() }
        viewer.close()
    }

    @Test
    fun `the helper window's activation and Close reach the focus tracker, then its end`() {
        val helper = script(
            """
            echo "zoom 1.0"
            echo "active 1"
            echo "link https://example.com/a"
            echo "active 0"
            echo "active 1"
            echo "closing"
            echo "active 0"
            """,
        )
        val focus = RecordingFocus()
        var process: Process? = null
        val viewer = QtWebEngineMessageViewer(helper, File(directory.root, "work"), {}, focus = focus) {
            ProcessBuilder(it).start().also { started -> process = started }
        }

        viewer.open(MessageHtmlDocument("<p>Hi</p>", "Subject"))
        assertThat(process!!.waitFor(10, TimeUnit.SECONDS)).isTrue()
        waitUntil { "ended" in focus.reports }

        assertThat(focus.reports).containsExactly(
            "started",
            "active true",
            "active false",
            "active true",
            "closing",
            "active false",
            "ended",
        )
    }

    @Test
    fun `a helper that was closed or replaced reports nothing more`() {
        val helper = script(
            """
            trap 'echo "active 0"; exit 0' TERM
            echo "active 1"
            while :; do sleep 0.1; done
            """,
        )
        val focus = RecordingFocus()
        val processes = CopyOnWriteArrayList<Process>()
        val viewer = QtWebEngineMessageViewer(helper, File(directory.root, "work"), {}, focus = focus) {
            ProcessBuilder(it).start().also { started -> processes += started }
        }

        viewer.open(MessageHtmlDocument("<p>One</p>", "One"))
        waitUntil { focus.reports.size == 2 }
        viewer.open(MessageHtmlDocument("<p>Two</p>", "Two"))
        waitUntil { focus.reports.size == 4 }
        viewer.close()
        processes.forEach { assertThat(it.waitFor(10, TimeUnit.SECONDS)).isTrue() }
        Thread.sleep(300)

        assertThat(focus.reports).containsExactly("started", "active true", "started", "active true", "ended")
    }

    @Test
    fun `a report read while the helper is being closed is dropped`() {
        val marker = File(directory.root, "marker")
        val helper = script(
            """
            echo "active 1"
            while [ ! -e "${marker.path}" ]; do sleep 0.05; done
            echo "active 0"
            exec sleep 60
            """,
        )
        val focus = RecordingFocus()
        var process: Process? = null
        val viewer = QtWebEngineMessageViewer(helper, File(directory.root, "work"), {}, focus = focus) {
            ProcessBuilder(it).start().also { started -> process = started }
        }
        viewer.open(MessageHtmlDocument("<p>Hi</p>", "Subject"))
        waitUntil { focus.reports.size == 2 }

        // The helper's last line reaches the reader thread while close() holds the viewer.
        synchronized(viewer) {
            marker.createNewFile()
            Thread.sleep(500)
            viewer.close()
        }
        assertThat(process!!.waitFor(10, TimeUnit.SECONDS)).isTrue()
        Thread.sleep(300)

        assertThat(focus.reports).containsExactly("started", "active true", "ended")
    }

    private class RecordingFocus : HelperWindowFocus {
        val reports = CopyOnWriteArrayList<String>()

        override fun started() {
            reports += "started"
        }

        override fun active(active: Boolean) {
            reports += "active $active"
        }

        override fun closing() {
            reports += "closing"
        }

        override fun ended() {
            reports += "ended"
        }
    }

    @Test
    fun `document without remote pictures does not offer Show pictures`() {
        assertThat(
            MessageHtmlDocument(
                "<img src=\"data:image/png;base64,AA\"><a href=\"https://x.example\">x</a>",
                "s",
            ).hasRemoteImages,
        )
            .isFalse()
        val table = "<table><tr><td background=\"http://x.example/bg.png\">x</td></tr></table>"
        assertThat(MessageHtmlDocument(table, "s").hasRemoteImages).isTrue()
        assertThat(
            MessageHtmlDocument("<div style=\"background: url('https://x.example/a.png')\">", "s").hasRemoteImages,
        )
            .isTrue()
        assertThat(MessageHtmlDocument("<IMG SRC=\" HTTPS://x.example/a.png\">", "s").hasRemoteImages).isTrue()
    }

    @Test
    fun `missing helper leaves the text view`() {
        assertThat(messageHtmlViewer(isUbuntuTouch = false, environment = emptyMap()))
            .isInstanceOf(UnavailableMessageHtmlViewer::class)
        val viewer = messageHtmlViewer(false, mapOf("MAIL_HTML_VIEWER" to File(directory.root, "absent").path))
        assertThat(viewer.available).isFalse()
    }

    @Test
    fun `only web links with a host are openable`() {
        assertThat(openableLink("mailto:a@example.com")).isNull()
        assertThat(openableLink("https:///nohost")).isNull()
        assertThat(openableLink("not a uri")).isNull()
        assertThat(openableLink("HTTPS://Example.com/x")).isEqualTo(URI("HTTPS://Example.com/x"))
    }

    private fun script(body: String): File = directory.newFile("helper.sh").apply {
        writeText("#!/bin/sh\n" + body.trimIndent() + "\n")
        setExecutable(true)
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "timed out" }
            Thread.sleep(20)
        }
    }
}
