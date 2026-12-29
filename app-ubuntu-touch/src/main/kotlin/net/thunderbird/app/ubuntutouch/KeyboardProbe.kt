@file:OptIn(ExperimentalComposeUiApi::class)

package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/*
 * Test-mode switches for the on-screen keyboard check (app-ubuntu-touch/scripts/runthrough, step maliit-typing).
 *
 *   MAIL_TEST_MALIIT=1                 on a PC, use the Maliit keyboard path (the session bus then has to be a private
 *                                      one holding a fake Maliit server); on the phone the real keyboard is always used
 *   MAIL_TEST_KEYBOARD_PROBE=<file>    append what the focused text field holds, after each keyboard edit
 *
 * Both only take effect in test mode (see TestMode.kt). The probe reads the field's own value, as the field
 * reports it to its input session; it changes nothing.
 */
internal const val TEST_MALIIT_VARIABLE = "MAIL_TEST_MALIIT"
internal const val TEST_KEYBOARD_PROBE_VARIABLE = "MAIL_TEST_KEYBOARD_PROBE"

/** Whether a PC run in test mode asked for the Maliit keyboard path. */
internal fun testMaliitRequested(testMode: TestMode?, environment: Map<String, String> = System.getenv()): Boolean =
    testMode != null && environment[TEST_MALIIT_VARIABLE] == "1"

internal fun interface KeyboardProbe {
    /** [event] is `start`, `edit` (after a keyboard edit has been applied) or `end`. */
    fun report(event: String, request: PlatformTextInputMethodRequest)
}

/** The probe for this run, or null outside test mode or without a probe file. */
internal fun keyboardProbeFromEnvironment(
    testMode: TestMode?,
    environment: Map<String, String> = System.getenv(),
): KeyboardProbe? {
    val path = environment[TEST_KEYBOARD_PROBE_VARIABLE]?.takeIf { it.isNotBlank() && testMode != null }
    return path?.let { fileProbe(Path.of(it)) }
}

private fun fileProbe(file: Path): KeyboardProbe {
    var sequence = 0
    return KeyboardProbe { event, request ->
        val value = request.value()
        val options = request.imeOptions
        val line = listOf(
            ++sequence,
            System.currentTimeMillis(),
            event,
            escapeProbeText(value.text),
            "${value.selection.start}-${value.selection.end}",
            value.composition?.let { "${it.start}-${it.end}" } ?: "-",
            options.singleLine,
            options.imeAction,
            options.keyboardType,
        ).joinToString("\t") + "\n"
        Files.writeString(file, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    }
}

private fun escapeProbeText(text: String): String =
    text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")
