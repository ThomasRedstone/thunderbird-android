package net.thunderbird.app.ubuntutouch

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

internal const val APP_DATA_DIRECTORY = "mail-demo.thomasredstone"

/** Where this instance keeps its data: `$XDG_DATA_HOME` when absolute, else `<home>/.local/share`. Creates nothing. */
internal fun mailDataDirectory(
    environment: Map<String, String> = System.getenv(),
    userHome: Path = Path.of(System.getProperty("user.home")),
): Path {
    val configured = environment["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() }?.let(Path::of)
    val base = configured?.takeIf { it.isAbsolute } ?: userHome.resolve(".local").resolve("share")
    return base.resolve(APP_DATA_DIRECTORY)
}

/** [mailDataDirectory], created owner-only if missing. Opens no store. */
internal fun ensureMailDataDirectory(): Path {
    val directory = mailDataDirectory()
    Files.createDirectories(
        directory,
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")),
    )
    Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"))
    return directory
}

internal fun mailDatabasePath(): Path = ensureMailDataDirectory().resolve("mail.sqlite")
