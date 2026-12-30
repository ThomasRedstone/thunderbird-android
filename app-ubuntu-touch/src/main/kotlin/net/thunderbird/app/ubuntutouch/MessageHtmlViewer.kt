package net.thunderbird.app.ubuntutouch

import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContent
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContentChoice
import org.jsoup.Jsoup

/** One sanitized message document for the formatted view. */
internal class MessageHtmlDocument(
    val html: String,
    val subject: String,
    /** The reader's answer to the show-pictures prompt (Thunderbird's shared model); the helper only obeys it. */
    val remoteImages: ReaderRemoteContentChoice = ReaderRemoteContentChoice.Undecided,
) {
    /** Whether the document refers to remote pictures, which stay blocked until the reader asks for them. */
    val hasRemoteImages: Boolean by lazy { refersToRemoteImages(html) }

    override fun toString(): String = "MessageHtmlDocument(redacted)"
}

/** Shows a message's formatted (HTML) body outside the Compose window, which has no web engine. */
internal interface MessageHtmlViewer {
    val available: Boolean

    /** Starts the viewer and returns once it is running. Blocking: call on IO. */
    @Throws(IOException::class)
    fun open(document: MessageHtmlDocument)

    /**
     * Ends the viewer [open] started, if it is still running: the reader has left the message it shows. A web engine
     * holds hundreds of megabytes, and a viewer the user switched away from without closing would otherwise keep them
     * until the next [open].
     */
    fun close() = Unit
}

internal object UnavailableMessageHtmlViewer : MessageHtmlViewer {
    override val available = false
    override fun open(document: MessageHtmlDocument) = throw IOException("No formatted viewer in this build")
}

/** Opens a link from a message in the system's handler; blocking. */
internal fun interface LinkOpener {
    @Throws(IOException::class)
    fun open(uri: URI)
}

/**
 * Runs the bundled Qt WebEngine helper (app-ubuntu-touch/viewer) for one document at a time. The helper runs
 * no script and loads nothing beyond the document until the reader taps Show pictures; links it does not
 * follow are written to its stdout as `link <url>` and opened here through [linkOpener]. Its window reports
 * `active 1` / `active 0` as it gains and loses activation, and `closing` before its Close button ends it; these go
 * to [focus], together with the start and end of each helper, so that moving to the helper is not taken for leaving
 * the app. Only the current helper is reported: one replaced by a newer [open] or ended by [close] goes quiet.
 */
internal class QtWebEngineMessageViewer(
    private val helper: File,
    private val workDirectory: File,
    private val linkOpener: LinkOpener,
    private val darkMode: () -> Boolean = { false },
    private val focus: HelperWindowFocus = HelperWindowFocus.None,
    private val start: (
        List<String>,
    ) -> Process = { ProcessBuilder(it).redirectError(ProcessBuilder.Redirect.DISCARD).start() },
) : MessageHtmlViewer {
    private var running: Process? = null

    override val available: Boolean get() = helper.canExecute()

    @Synchronized
    override fun open(document: MessageHtmlDocument) {
        if (!available) throw IOException("Formatted viewer is missing")
        running?.destroy()
        val file = writeDocument(document.html)
        val command = buildList {
            add(helper.path)
            add("--document")
            add(file.toString())
            add("--subject")
            add(document.subject.ifBlank { "(No subject)" })
            val remote = ReaderRemoteContent(document.hasRemoteImages, document.remoteImages)
            if (remote.allowImages) {
                add("--remote-images")
            } else if (remote.offerInViewer) {
                add("--has-remote-images")
            }
            if (darkMode()) add("--dark")
        }
        val process = try {
            start(command)
        } catch (e: IOException) {
            Files.deleteIfExists(file)
            throw e
        }
        running = process
        focus.started()
        process.outputStream.close()
        Thread({ forwardLinks(process, file) }, "mail-html-viewer").apply { isDaemon = true }.start()
    }

    /** As a newer [open] does; the link thread then removes the document. */
    @Synchronized
    override fun close() {
        val process = running ?: return
        process.destroy()
        running = null
        focus.ended()
    }

    /** Runs [report] only while [process] is the current helper. */
    @Synchronized
    private fun ifCurrent(process: Process, report: () -> Unit) {
        if (running === process) report()
    }

    private fun writeDocument(html: String): Path {
        val directory = workDirectory.toPath()
        Files.createDirectories(directory)
        Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"))
        val file = Files.createTempFile(directory, "message-", ".html", OWNER_ONLY)
        Files.writeString(file, html)
        return file
    }

    private fun forwardLinks(process: Process, file: Path) {
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    when (line) {
                        "active 1" -> ifCurrent(process) { focus.active(true) }
                        "active 0" -> ifCurrent(process) { focus.active(false) }
                        "closing" -> ifCurrent(process) { focus.closing() }
                        else -> line.removePrefix("link ").takeIf { it != line }?.let(::openableLink)?.let(::openLink)
                    }
                }
            }
        } catch (_: IOException) {
            // The helper closed its output; the document is removed below.
        } finally {
            process.waitFor()
            Files.deleteIfExists(file)
            ended(process)
        }
    }

    @Synchronized
    private fun ended(process: Process) {
        if (running !== process) return
        running = null
        focus.ended()
    }

    private fun openLink(uri: URI) {
        try {
            linkOpener.open(uri)
        } catch (_: IOException) {
            // The helper stays open; the reader can try the link again.
        }
    }

    private companion object {
        val OWNER_ONLY = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
    }
}

/** Only web links leave the viewer; anything else in a message is not dispatched. */
internal fun openableLink(text: String): URI? = try {
    URI(text).takeIf { it.scheme?.lowercase() in setOf("http", "https") && !it.host.isNullOrEmpty() }
} catch (_: java.net.URISyntaxException) {
    null
}

private val REMOTE_URL = Regex("""url\(\s*['"]?\s*https?:""", RegexOption.IGNORE_CASE)

private fun refersToRemoteImages(html: String): Boolean {
    val document = Jsoup.parse(html)
    fun remote(value: String) = value.trim().let { it.startsWith("http:", true) || it.startsWith("https:", true) }
    return document.select("img[src]").any { remote(it.attr("src")) } ||
        document.select("[background]").any { remote(it.attr("background")) } ||
        document.select("[style]").any { REMOTE_URL.containsMatchIn(it.attr("style")) } ||
        document.select("style").any { REMOTE_URL.containsMatchIn(it.data()) }
}

/**
 * The bundled helper, found through MAIL_HTML_VIEWER (set by launch.sh in the click); on a desktop run without
 * it the reader keeps the text view.
 */
internal fun messageHtmlViewer(
    isUbuntuTouch: Boolean,
    environment: Map<String, String> = System.getenv(),
    focus: HelperWindowFocus = HelperWindowFocus.None,
): MessageHtmlViewer {
    val helper = environment["MAIL_HTML_VIEWER"]?.takeIf { it.isNotBlank() }?.let(::File)
        ?: return UnavailableMessageHtmlViewer
    return QtWebEngineMessageViewer(
        helper,
        File(System.getProperty("java.io.tmpdir"), "message-viewer"),
        if (isUbuntuTouch) LomiriLinkOpener() else DesktopLinkOpener(),
        darkMode = { systemPrefersDark(isUbuntuTouch, environment) == true },
        focus = focus,
    )
}

internal const val FORMATTED_VIEW_UNAVAILABLE = "Formatted view is not available. The text view is shown."

/** Opens [content]'s HTML in [viewer] off the main thread; [onFailure] runs on [scope] when it cannot start. */
internal fun showFormattedView(
    scope: CoroutineScope,
    viewer: MessageHtmlViewer,
    content: MailContent?,
    remoteImages: ReaderRemoteContentChoice = ReaderRemoteContentChoice.Undecided,
    onFailure: (MailContent) -> Unit,
) {
    val html = content?.html ?: return
    scope.launch {
        val opened = withContext(Dispatchers.IO) {
            try {
                viewer.open(MessageHtmlDocument(html, content.summary.subject, remoteImages))
                true
            } catch (_: IOException) {
                false
            }
        }
        if (!opened) onFailure(content)
    }
}
