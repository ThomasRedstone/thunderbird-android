package net.thunderbird.cli.resource.mover

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.split
import java.io.File

class ResourceMoverCli(
    private val stringResourceMover: StringResourceMover = StringResourceMover(),
) : CliktCommand(
    name = "resource-mover",
) {
    private val from: String? by option(
        help = "Source module path.",
    )

    private val to: String? by option(
        help = "Target module path. If the target module is a KMP module, ensure the " +
            "commonMain/composeResources, otherwise the CLI won't be able to detect it automatically.",
    )

    private val keys: List<String>? by option(
        help = "Keys to move. When multiple separate by ','.",
    ).split(",")

    private val normalize: String? by option(
        help = "Instead of moving keys, convert all strings.xml files below this path (usually the repository " +
            "root) that live in composeResources directories to the Compose Multiplatform dialect: remove " +
            "<xliff:g> wrappers, unescape \\' and \\\", and make %s/%d placeholders positional (%1\$s/%1\$d).",
    )

    private val dryRun: Boolean by option(
        help = "With --normalize: only list the files that would change and fail if there are any.",
    ).flag()

    override fun help(context: Context): String = "Move string resources from one file to another"

    override fun run() {
        val normalizeRoot = normalize
        if (normalizeRoot != null) {
            val changed = ComposeStringNormalizer.normalizeTree(File(normalizeRoot), dryRun)
            changed.forEach { println(it.path) }
            println("${changed.size} file(s) ${if (dryRun) "need normalizing" else "normalized"}")
            if (dryRun && changed.isNotEmpty()) throw UsageError("Compose string resources are not normalized")
            return
        }

        stringResourceMover.moveKeys(
            source = requireOption("--from", from),
            target = requireOption("--to", to),
            keys = requireOption("--keys", keys),
        )
    }

    private fun <T : Any> requireOption(name: String, value: T?): T {
        return value ?: throw UsageError("Missing option $name")
    }
}
