package net.thunderbird.app.ubuntutouch

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText

/*
 * Whether the phone's screen is lit. The window's focus does not follow the screen (0.1.103, started with the screen
 * off, logged foreground cause=focus-gained), so [MailWindowLifecycle] asks this as well.
 *
 * The confinement decides the source. The app's AppArmor policy (template ubuntu-sdk, policy 24.04) allows no
 * receiving of repowerd's or Unity.Screen's display signals on the system bus (only the keep-display-on group may
 * send to Unity.Screen), no call to the greeter on the session bus and no read of the backlight, so the one readable
 * signal is the backlight, once packaging/mail-demo.apparmor adds read_path rules for it.
 *
 *   MAIL_TEST_SCREEN=<file>    test mode only: the screen is off while <file> holds "off", on otherwise
 */
internal const val TEST_SCREEN_VARIABLE = "MAIL_TEST_SCREEN"

internal fun interface ScreenState {
    /** True when the screen is lit, false when it is off, null when this device does not tell. */
    fun isOn(): Boolean?

    companion object {
        /** A PC, or anywhere without a backlight: never counted as off. */
        val Unknown = ScreenState { null }
    }
}

/** The screen source the app uses: the fake file in a test run that names one, the backlight on the phone. */
internal fun screenStateFromEnvironment(
    testMode: TestMode?,
    isUbuntuTouch: Boolean,
    environment: Map<String, String> = System.getenv(),
): ScreenState {
    val fake = environment[TEST_SCREEN_VARIABLE]?.takeIf { it.isNotBlank() && testMode != null }
    return when {
        fake != null -> FileScreenState(Path.of(fake))
        isUbuntuTouch -> BacklightScreenState()
        else -> ScreenState.Unknown
    }
}

/**
 * The screen is on while any backlight under [root] has a brightness above zero and, where the driver has one, a
 * `bl_power` of 0 (FB_BLANK_UNBLANK). No readable backlight means the device does not tell: null.
 */
internal class BacklightScreenState(private val root: Path = Path.of("/sys/class/backlight")) : ScreenState {
    override fun isOn(): Boolean? {
        val devices = try {
            Files.list(root).use { it.toList() }
        } catch (_: IOException) {
            return null
        }
        val lit = devices.mapNotNull { device ->
            readNumber(device.resolve("brightness"))?.let { brightness ->
                brightness > 0 && (readNumber(device.resolve("bl_power")) ?: 0L) == 0L
            }
        }
        return if (lit.isEmpty()) null else lit.any { it }
    }

    private fun readNumber(file: Path): Long? = try {
        file.readText().trim().toLongOrNull()
    } catch (_: IOException) {
        null
    }
}

/** What the diagnostic log calls [this] source. */
internal fun ScreenState.source(): String = when (this) {
    is BacklightScreenState -> "backlight"
    is FileScreenState -> "test-file"
    else -> "none"
}

/** The run-through's fake screen: off while [file] holds `off`, on when it holds anything else or is missing. */
internal class FileScreenState(private val file: Path) : ScreenState {
    override fun isOn(): Boolean = try {
        file.readText().trim() != "off"
    } catch (_: IOException) {
        true
    }
}
