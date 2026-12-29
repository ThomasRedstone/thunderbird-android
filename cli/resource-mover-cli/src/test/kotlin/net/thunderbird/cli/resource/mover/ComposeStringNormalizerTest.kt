package net.thunderbird.cli.resource.mover

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import java.io.File
import kotlin.test.Test

class ComposeStringNormalizerTest {

    private fun string(value: String) = """<string name="key">$value</string>"""

    private fun normalize(value: String): String {
        val result = ComposeStringNormalizer.normalize(string(value))
        return result.removePrefix("""<string name="key">""").removeSuffix("</string>")
    }

    @Test
    fun `should strip xliff wrapper and keep inner text`() {
        val result = normalize("""connect to <xliff:g id="serverName">%s</xliff:g>.""")

        assertThat(result).isEqualTo("connect to %1\$s.")
    }

    @Test
    fun `should strip xliff wrapper with multiple attributes`() {
        val result =
            normalize("""<xliff:g id="n" example="3">%1${'$'}d</xliff:g> of <xliff:g id="m">%2${'$'}d</xliff:g>""")

        assertThat(result).isEqualTo("%1\$d of %2\$d")
    }

    @Test
    fun `should make bare placeholders positional in order`() {
        assertThat(normalize("Every %d minutes")).isEqualTo("Every %1\$d minutes")
        assertThat(normalize("%s of %d")).isEqualTo("%1\$s of %2\$d")
    }

    @Test
    fun `should leave positional placeholders untouched`() {
        assertThat(normalize("%2\$s before %1\$d")).isEqualTo("%2\$s before %1\$d")
    }

    @Test
    fun `should unescape quotes and apostrophes`() {
        assertThat(
            normalize("""The \"Automatic\" entry isn\'t shown"""),
        ).isEqualTo("""The "Automatic" entry isn't shown""")
    }

    @Test
    fun `should treat doubled escape before quote as the quote`() {
        assertThat(normalize("""l\\'autorisation \\"x\\"""")).isEqualTo("""l'autorisation "x"""")
    }

    @Test
    fun `should keep newline escapes`() {
        assertThat(normalize("""a\nb""")).isEqualTo("""a\nb""")
    }

    @Test
    fun `should normalize plural items`() {
        val xml = """
            <plurals name="p">
                <item quantity="one">Every minute</item>
                <item quantity="other">Every %d minutes</item>
            </plurals>
        """.trimIndent()

        assertThat(ComposeStringNormalizer.normalize(xml)).isEqualTo(
            xml.replace("%d", "%1\$d"),
        )
    }

    @Test
    fun `should not touch comments or other text`() {
        val xml = "<!-- Uses %s and \\' here -->\n" + string("plain")

        assertThat(ComposeStringNormalizer.normalize(xml)).isEqualTo(xml)
    }

    @Test
    fun `should be idempotent`() {
        val once = ComposeStringNormalizer.normalize(
            string("""<xliff:g id="a">%s</xliff:g> \'x\' %d"""),
        )

        assertThat(ComposeStringNormalizer.normalize(once)).isEqualTo(once)
    }

    @Test
    fun `all committed compose resources should be normalized`() {
        val repoRoot = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }

        val notNormalized = ComposeStringNormalizer.normalizeTree(repoRoot, dryRun = true)

        assertThat(notNormalized.map { it.path }).isEmpty()
    }
}
