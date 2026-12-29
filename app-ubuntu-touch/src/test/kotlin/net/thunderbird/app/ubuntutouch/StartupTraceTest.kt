package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import java.nio.file.Files
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StartupTraceTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `each milestone is recorded once, in order, as a timestamp and a name`() {
        val file = temporaryFolder.root.toPath().resolve("trace with spaces")
        val timeline = StartupTimeline(file)

        timeline.mark("main")
        timeline.mark("first-frame")
        timeline.mark("main")

        val lines = Files.readAllLines(file)
        assertThat(lines).hasSize(2)
        assertThat(lines.map { it.substringAfter(' ') }).isEqualTo(listOf("main", "first-frame"))
        assertThat(lines.all { it.substringBefore(' ').toLongOrNull() != null }).isEqualTo(true)
    }

    @Test
    fun `without a target nothing is written`() {
        StartupTimeline(null).mark("main")

        assertThat(temporaryFolder.root.list().orEmpty().isNotEmpty()).isFalse()
    }

    @Test
    fun `an unwritable target never stops the app`() {
        val directory = temporaryFolder.newFolder().toPath()

        StartupTimeline(directory).mark("main")
    }
}
