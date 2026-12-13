package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.K9MailLib
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MessageExtractor
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.logging.ToggleableLogger
import net.thunderbird.components.core.logging.console.ConsoleLogSink

/**
 * Initialise the reused engine without enabling its historic message/address/protocol logging.
 *
 * @return the logger to hand to engine classes; it never evaluates or emits a message.
 */
internal fun initializeMailRuntime(
    logger: Logger,
    mimeDirectory: Path = Path.of(System.getProperty("java.io.tmpdir"), "mail-mime"),
): Logger {
    synchronized(BinaryTempFileBody::class.java) {
        val permissions = PosixFilePermissions.fromString("rwx------")
        Files.createDirectories(mimeDirectory, PosixFilePermissions.asFileAttribute(permissions))
        Files.setPosixFilePermissions(mimeDirectory, permissions)
        BinaryTempFileBody.setTempDirectory(mimeDirectory.toFile())
    }
    K9MailLib.setDebugStatus(object : K9MailLib.DebugStatus {
        override fun enabled(): Boolean = false
        override fun debugSensitive(): Boolean = false
    })
    return engineLogger(logger)
}

/** Hide LoggingControl as well as disabling the delegate. App diagnostics retain their separate injected logger. */
internal fun engineLogger(logger: Logger): Logger = object : Logger by ToggleableLogger(logger, false) {}

/** The engine logger for adapters that run outside an injected scope; silenced like the rest of the engine. */
internal val silentEngineLogger: Logger = engineLogger(DefaultLogger(sink = ConsoleLogSink()))

/** Thunderbird's MIME extractor for the UT adapters, with its logging silenced like the rest of the engine. */
internal val engineMessageExtractor: MessageExtractor = MessageExtractor(silentEngineLogger)
