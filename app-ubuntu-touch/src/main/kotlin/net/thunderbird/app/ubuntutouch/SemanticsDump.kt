package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.tooling.ComposeToolingApi
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.swing.SwingUtilities
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/*
 * Test-mode switch for the run-through harness (app-ubuntu-touch/scripts/runthrough, lib.sh tap_label):
 *
 *   MAIL_TEST_SEMANTICS=<file>    on request, write where the window's controls are to <file>
 *
 * Only in test mode (see TestMode.kt); outside it nothing is polled, composed or written. The harness asks for a
 * dump by writing a token to <file>.request; the app polls that file, and when the token is new it writes <file>
 * (temp file + rename) with the token in its header, from the merged semantics tree of every layer of the window.
 * Polling a request file was chosen over rewriting after every recomposition (constant work and file churn while
 * the harness is not looking, and no way to tell a stale dump from a fresh one) and over a signal (the JVM owns
 * the useful ones, and over ssh on the phone a file is as easy to write as a signal is to send).
 *
 * Format, tab separated, one header line then one line per node:
 *
 *   mail-semantics  2  token=<token>  window=<w>x<h>  screen=<x>,<y>
 *   <layer>  <pane>  <role>  <left>  <top>  <right>  <bottom>  <enabled>  <focused>  <actions>  <label>  <selection>
 *
 * Bounds are device pixels relative to the window's top left corner (what xdrive and xdotool call window
 * coordinates), clipped to what is visible: a node scrolled out of view has an empty box. `screen` is where that
 * corner is on the screen. layer is 0 for the window and 1.. for popups and dialogs drawn over it; pane is
 * `dialog` or `popup` inside one, `window` otherwise. enabled and focused are 1 or 0. actions is a comma list of
 * `click` and `edit`, or `-`. selection is, for an editable field, `empty` when it holds no text, `all` when the
 * selection covers all of its text, `part` otherwise (a caret or part of the text), and `-` for any other node: what
 * the field was last composed with, which is what the next key it is sent applies to. The harness waits on `all`
 * after a select-all before it types, as a key sent earlier edits the field as it was before the select-all.
 * Only these words are written, never the text or its length.
 *
 * Only the labels of controls are written. A control is a node with a role (Button, Tab, RadioButton ...) or an
 * editable field; for a field only its label, never its own text. Any other node (plain text, a clickable row or card:
 * where a message body, subject or sender shows) is written with `<text N chars>` in place of its text. In a label,
 * anything shaped like an address becomes `<address>`, and one longer than [MAX_LABEL_LENGTH] becomes `<text N chars>`.
 */
internal const val TEST_SEMANTICS_VARIABLE = "MAIL_TEST_SEMANTICS"
internal const val SEMANTICS_DUMP_VERSION = 2
internal const val MAX_LABEL_LENGTH = 80
private const val REQUEST_POLL_MILLIS = 100L
private const val MAX_TOKEN_LENGTH = 64

/** Where the dump goes and where the harness asks for one. */
internal class SemanticsDumpFiles(val dump: Path) {
    val request: Path = dump.resolveSibling("${dump.fileName}.request")

    /** The token the harness last asked with, or null when it has not asked. */
    fun requestedToken(): String? = try {
        Files.readString(request).trim().takeIf { it.isNotEmpty() && it.length <= MAX_TOKEN_LENGTH }
    } catch (_: NoSuchFileException) {
        null
    }

    fun write(text: String) {
        val temporary = Files.createTempFile(dump.toAbsolutePath().parent, "${dump.fileName}.", ".tmp")
        Files.writeString(temporary, text)
        Files.move(temporary, dump, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}

/** The dump files for this run, or null outside test mode or without the variable. Touches no file. */
internal fun semanticsDumpFromEnvironment(
    testMode: TestMode?,
    environment: Map<String, String> = System.getenv(),
): SemanticsDumpFiles? {
    val path = environment[TEST_SEMANTICS_VARIABLE]?.takeIf { it.isNotBlank() && testMode != null }
    return path?.let { SemanticsDumpFiles(Path.of(it)) }
}

/** Where the window is, for turning the Compose root's coordinates into window and screen coordinates. */
internal data class SemanticsDumpFrame(
    val width: Int,
    val height: Int,
    val screenX: Int = 0,
    val screenY: Int = 0,
    /** Where the Compose content starts inside the window. */
    val contentX: Int = 0,
    val contentY: Int = 0,
)

internal data class SemanticsEntry(
    val layer: Int,
    val pane: String,
    val role: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val enabled: Boolean,
    val focused: Boolean,
    val actions: List<String>,
    val label: String,
    /** For an editable field `empty`, `all` or `part` (see the format above); `-` for any other node. */
    val selection: String = "-",
)

/**
 * Answers dump requests while composed. Compose it only when [semanticsDumpFromEnvironment] returned files: outside
 * test mode the caller composes nothing. [roots] and [frame] are read on the UI thread, after a frame.
 */
@Composable
internal fun SemanticsDumpEffect(
    files: SemanticsDumpFiles,
    frame: () -> SemanticsDumpFrame,
    roots: () -> List<SemanticsNode>,
) {
    LaunchedEffect(files) {
        var answered: String? = null
        while (isActive) {
            val token = withContext(Dispatchers.IO) { files.requestedToken() }
            if (token != null && token != answered) {
                withFrameNanos { }
                val text = semanticsDumpText(token, frame(), roots())
                withContext(Dispatchers.IO) { files.write(text) }
                answered = token
            }
            delay(REQUEST_POLL_MILLIS)
        }
    }
}

internal fun semanticsDumpText(token: String, frame: SemanticsDumpFrame, roots: List<SemanticsNode>): String =
    buildString {
        append(
            listOf(
                "mail-semantics",
                SEMANTICS_DUMP_VERSION,
                "token=$token",
                "window=${frame.width}x${frame.height}",
                "screen=${frame.screenX},${frame.screenY}",
            ).joinToString("\t"),
        )
        append('\n')
        semanticsEntries(roots, frame).forEach { entry ->
            append(
                listOf(
                    entry.layer,
                    entry.pane,
                    entry.role,
                    entry.left,
                    entry.top,
                    entry.right,
                    entry.bottom,
                    if (entry.enabled) 1 else 0,
                    if (entry.focused) 1 else 0,
                    entry.actions.joinToString(",").ifEmpty { "-" },
                    entry.label,
                    entry.selection,
                ).joinToString("\t"),
            )
            append('\n')
        }
    }

/** Every node of the merged trees under [roots] (one per layer, the window first) worth a line. */
internal fun semanticsEntries(
    roots: List<SemanticsNode>,
    frame: SemanticsDumpFrame = SemanticsDumpFrame(0, 0),
): List<SemanticsEntry> = buildList {
    roots.forEachIndexed { layer, root ->
        collect(root, layer, if (layer == 0) "window" else "layer", frame, this)
    }
}

private fun collect(
    node: SemanticsNode,
    layer: Int,
    inheritedPane: String,
    frame: SemanticsDumpFrame,
    into: MutableList<SemanticsEntry>,
) {
    val config = node.config
    if (config.getOrNull(SemanticsProperties.InvisibleToUser) != null) return
    val pane = when {
        config.getOrNull(SemanticsProperties.IsDialog) != null -> "dialog"
        config.getOrNull(SemanticsProperties.IsPopup) != null -> "popup"
        else -> inheritedPane
    }
    entryFor(node, layer, pane, frame)?.let(into::add)
    node.children.forEach { collect(it, layer, pane, frame, into) }
}

private fun entryFor(node: SemanticsNode, layer: Int, pane: String, frame: SemanticsDumpFrame): SemanticsEntry? {
    val config = node.config
    val editable = config.getOrNull(SemanticsActions.SetText) != null ||
        config.getOrNull(SemanticsProperties.EditableText) != null
    val clickable = config.getOrNull(SemanticsActions.OnClick) != null
    val role = config.getOrNull(SemanticsProperties.Role)
    val descriptions = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    // A text field's Text is its label and placeholder; its own value is EditableText, which is never read here.
    val texts = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    val raw = descriptions.ifEmpty { texts }.joinToString(" ").trim()
    val actionable = role != null || clickable || editable
    if (raw.isEmpty() && !actionable) return null
    val box = node.boundsInWindow.visibleIn(frame)
    return SemanticsEntry(
        layer = layer,
        pane = pane,
        role = role?.toString() ?: if (editable) "TextField" else "-",
        left = box.left.roundToInt(),
        top = box.top.roundToInt(),
        right = box.right.roundToInt(),
        bottom = box.bottom.roundToInt(),
        enabled = config.getOrNull(SemanticsProperties.Disabled) == null,
        focused = config.getOrNull(SemanticsProperties.Focused) == true,
        actions = listOfNotNull("click".takeIf { clickable }, "edit".takeIf { editable }),
        label = if (role != null || editable) labelOnly(raw) else contentOnly(raw),
        selection = if (editable) FieldSelection.of(config) else "-",
    )
}

/** How much of a field's text its selection covers, in words only: the text itself is never read out. */
private object FieldSelection {
    fun of(config: SemanticsConfiguration): String {
        val length = config.getOrNull(SemanticsProperties.EditableText)?.length ?: 0
        val selected = config.getOrNull(SemanticsProperties.TextSelectionRange)
        return when {
            length == 0 -> "empty"
            selected != null && selected.min == 0 && selected.max == length -> "all"
            else -> "part"
        }
    }
}

/** The box moved into window coordinates; an empty box stays empty (at its own position), so it reads as hidden. */
private fun Rect.visibleIn(frame: SemanticsDumpFrame): Rect =
    if (width <= 0f || height <= 0f) {
        Rect(left + frame.contentX, top + frame.contentY, left + frame.contentX, top + frame.contentY)
    } else {
        translate(frame.contentX.toFloat(), frame.contentY.toFloat())
    }

private val ADDRESS = Regex("""[^\s<>@"]+@[^\s<>@"]+""")
private val LINE_BREAKS = Regex("""[\t\r\n]+""")

/**
 * Text of a node that is not a control (no role, not editable): plain text, or a clickable row or card. That is where
 * message content shows (a body, a subject, a sender), so only its length is written.
 */
private fun contentOnly(text: String): String = if (text.isEmpty()) "" else "<text ${text.length} chars>"

/** UI text as a label: one line, no addresses, nothing longer than a label. */
internal fun labelOnly(text: String): String {
    val line = text.replace(LINE_BREAKS, " ").trim()
    return when {
        line.length > MAX_LABEL_LENGTH -> "<text ${line.length} chars>"
        else -> line.replace(ADDRESS, "<address>")
    }
}

/** [SemanticsDumpEffect] for the app window: every layer of [window], in the window's device pixels. */
@OptIn(ComposeToolingApi::class)
@Composable
internal fun WindowSemanticsDump(window: ComposeWindow, files: SemanticsDumpFiles) {
    SemanticsDumpEffect(
        files,
        frame = { window.dumpFrame() },
        roots = { window.semanticsOwners.map { it.rootSemanticsNode } },
    )
}

private fun ComposeWindow.dumpFrame(): SemanticsDumpFrame {
    val scale = graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
    val content = SwingUtilities.convertPoint(contentPane, 0, 0, this)
    val screen = if (isShowing) locationOnScreen else java.awt.Point(0, 0)
    fun px(value: Int) = (value * scale).roundToInt()
    return SemanticsDumpFrame(
        width = px(width),
        height = px(height),
        screenX = px(screen.x),
        screenY = px(screen.y),
        contentX = px(content.x),
        contentY = px(content.y),
    )
}
