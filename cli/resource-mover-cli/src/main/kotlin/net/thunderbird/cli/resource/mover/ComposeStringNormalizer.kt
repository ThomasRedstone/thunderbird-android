package net.thunderbird.cli.resource.mover

import java.io.File

/**
 * Converts Android `strings.xml` content to the dialect Compose Multiplatform resources understand.
 *
 * Compose resources differ from Android resources in three ways that matter for our strings:
 *
 * - `<xliff:g>` wrappers are not needed (Compose reads the text content), so they are removed.
 * - Android escaping (`\'`, `\"`) is not undone, so the backslash would be shown to the user.
 * - Only positional placeholders (`%1$s`, `%1$d`) are substituted by `stringResource(id, args)`.
 *   Bare `%s` / `%d` stay in the text as is.
 *
 * The transformation is textual so that diffs against the original files stay small and mechanical.
 */
object ComposeStringNormalizer {

    private val elementRegex = Regex(
        """(<(?:string|item)(?:\s[^>]*)?>)(.*?)(</(?:string|item)>)""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val xliffWrapperRegex = Regex("""<xliff:g(?:\s[^>]*)?>(.*?)</xliff:g>""", RegexOption.DOT_MATCHES_ALL)
    private val xliffEmptyRegex = Regex("""<xliff:g(?:\s[^>]*)?/>""")

    // `\\'` is a doubled escape found in some translations; the intent is the same as `\'`.
    private val quoteEscapeRegex = Regex("""\\{1,2}(['"])""")
    private val placeholderRegex = Regex("""%(\d+\$)?([sd])""")

    fun normalize(xml: String): String {
        return elementRegex.replace(xml) { match ->
            val body = match.groupValues[2]
            if (body.contains("<![CDATA[")) {
                match.value
            } else {
                match.groupValues[1] + normalizeValue(body) + match.groupValues[3]
            }
        }
    }

    internal fun normalizeValue(value: String): String {
        var result = value
        do {
            val before = result
            result = xliffWrapperRegex.replace(result) { it.groupValues[1] }
        } while (result != before)
        result = xliffEmptyRegex.replace(result, "")
        result = quoteEscapeRegex.replace(result) { it.groupValues[1] }
        return makePlaceholdersPositional(result)
    }

    private fun makePlaceholdersPositional(value: String): String {
        val highestExplicit = placeholderRegex.findAll(value)
            .filter { it.groupValues[1].isNotEmpty() }
            .maxOfOrNull { it.groupValues[1].dropLast(1).toInt() } ?: 0

        // Mixing explicit and bare placeholders is invalid on Android too; number bare ones after explicit ones.
        var next = highestExplicit
        return placeholderRegex.replace(value) { match ->
            if (match.groupValues[1].isNotEmpty()) {
                match.value
            } else {
                next++
                "%$next\$${match.groupValues[2]}"
            }
        }
    }

    /**
     * Normalizes every `strings.xml` below a `composeResources` directory in [root].
     *
     * @return the files that were (or, with [dryRun], would be) changed.
     */
    fun normalizeTree(root: File, dryRun: Boolean = false): List<File> {
        return root.walkTopDown()
            .onEnter { it.name != "build" && it.name != ".git" && it.name != ".worktrees" }
            .filter { it.isFile && it.extension == "xml" && it.parentFile.name.startsWith("values") }
            .filter { file -> file.invariantSeparatorsPath.contains("/composeResources/") }
            .filter { file ->
                val original = file.readText()
                val normalized = normalize(original)
                (original != normalized).also { changed ->
                    if (changed && !dryRun) file.writeText(normalized)
                }
            }
            .toList()
    }
}
