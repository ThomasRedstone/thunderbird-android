package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScreenStateTest {
    @get:Rule val directory = TemporaryFolder()

    private val root: Path get() = directory.root.toPath().resolve("backlight")

    private fun backlight(name: String, brightness: String, blPower: String? = null) {
        val device = root.resolve(name).createDirectories()
        device.resolve("brightness").writeText("$brightness\n")
        blPower?.let { device.resolve("bl_power").writeText("$it\n") }
    }

    @Test
    fun `a backlight with brightness is a lit screen, and brightness zero a dark one`() {
        backlight("panel0-backlight", "310")
        val testSubject = BacklightScreenState(root)
        assertThat(testSubject.isOn()).isEqualTo(true)

        backlight("panel0-backlight", "0")

        assertThat(testSubject.isOn()).isEqualTo(false)
    }

    @Test
    fun `a blanked backlight is a dark screen whatever its brightness`() {
        backlight("panel0-backlight", "310", blPower = "4")

        assertThat(BacklightScreenState(root).isOn()).isEqualTo(false)
    }

    @Test
    fun `the screen is lit while any of several backlights is`() {
        backlight("a", "0")
        backlight("b", "12", blPower = "0")

        assertThat(BacklightScreenState(root).isOn()).isEqualTo(true)
    }

    @Test
    fun `no readable backlight means the device does not tell`() {
        assertThat(BacklightScreenState(root).isOn()).isNull()
        root.resolve("empty").createDirectories()
        assertThat(BacklightScreenState(root).isOn()).isNull()
        backlight("odd", "not a number")
        assertThat(BacklightScreenState(root).isOn()).isNull()
    }

    @Test
    fun `the test file is off only while it says off`() {
        val file = directory.root.toPath().resolve("screen")
        val testSubject = FileScreenState(file)
        assertThat(testSubject.isOn()).isEqualTo(true)

        file.writeText("off\n")
        assertThat(testSubject.isOn()).isEqualTo(false)

        file.writeText("on\n")
        assertThat(testSubject.isOn()).isEqualTo(true)
    }

    @Test
    fun `the test file is used only in test mode, the backlight only on the phone`() {
        val testMode = TestMode(setOf("localhost"))
        val environment = mapOf(TEST_SCREEN_VARIABLE to directory.root.resolve("screen").path)

        assertThat(screenStateFromEnvironment(testMode, isUbuntuTouch = true, environment))
            .isInstanceOf(FileScreenState::class)
        assertThat(screenStateFromEnvironment(null, isUbuntuTouch = true, environment))
            .isInstanceOf(BacklightScreenState::class)
        assertThat(screenStateFromEnvironment(null, isUbuntuTouch = false, environment))
            .isSameInstanceAs(ScreenState.Unknown)
    }
}
