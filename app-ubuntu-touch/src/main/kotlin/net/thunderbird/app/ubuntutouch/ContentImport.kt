package net.thunderbird.app.ubuntutouch

import java.net.URLConnection
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** A file the hub delivered. The bytes belong to the user and are never printed. */
internal class ImportedFile(val name: String, val mimeType: String, val data: ByteArray) {
    override fun toString(): String = "ImportedFile(redacted)"
}

/** A hub transfer this app imports from; unlike export references it is never journaled. */
internal data class ImportTransferReference(val owner: String, val path: String) {
    init {
        require(Regex(":[0-9]+\\.[0-9]+").matches(owner))
        require(Regex("/transfers/[A-Za-z0-9_]+/(import|share)/[0-9]+").matches(path))
    }

    override fun toString(): String = "ImportTransferReference(redacted)"
}

/** Blocking Content Hub import wire. IO callers only; an adapter must pin the unique hub owner and validate paths. */
internal interface ContentImportBroker {
    fun sources(type: String): List<ExportDestination>
    fun create(source: ExportDestination, type: String): ImportTransferReference

    /** Accepts a transfer the hub announced to our handler; fails unless it is ours and from the pinned owner. */
    fun attach(path: String): ImportTransferReference
    fun start(reference: ImportTransferReference)
    fun state(reference: ImportTransferReference): ExportBrokerState

    /** Validated regular files inside the hub's incoming cache. */
    fun collect(reference: ImportTransferReference): List<Path>
    fun finish(reference: ImportTransferReference)
    fun abort(reference: ImportTransferReference)
}

/** Runs one import transfer to completion. */
internal class ContentImporter(
    private val broker: () -> ContentImportBroker,
    private val maxBytes: Int = MAX_IMPORT_BYTES,
    private val timeoutMs: Long = IMPORT_TIMEOUT_MS,
    private val pollMs: Long = POLL_MS,
) {
    suspend fun sources(type: String): List<ExportDestination> =
        withContext(Dispatchers.IO) { broker().sources(type) }

    /** Asks [source] for files of [type]; the source app shows its own picker. */
    suspend fun import(source: ExportDestination, type: String = CONTENT_TYPE_ALL): List<ImportedFile> =
        withContext(Dispatchers.IO) {
            val hub = broker()
            val reference = hub.create(source, type)
            transfer(hub, reference) { hub.start(reference) }
        }

    /** Takes files another app shared with this one. */
    suspend fun receive(path: String): List<ImportedFile> = withContext(Dispatchers.IO) {
        val hub = broker()
        val reference = hub.attach(path)
        transfer(hub, reference) {}
    }

    @Suppress("TooGenericExceptionCaught") // Any failure aborts the hub transfer before it is reported.
    private suspend fun transfer(
        hub: ContentImportBroker,
        reference: ImportTransferReference,
        begin: () -> Unit,
    ): List<ImportedFile> {
        try {
            begin()
            awaitCharged(hub, reference)
            val files = hub.collect(reference).map { read(it) }
            hub.finish(reference)
            return files
        } catch (failure: Throwable) {
            runCatching { hub.abort(reference) }
            throw failure
        }
    }

    private suspend fun awaitCharged(hub: ContentImportBroker, reference: ImportTransferReference) {
        withTimeout(timeoutMs) {
            while (true) {
                when (hub.state(reference)) {
                    ExportBrokerState.CHARGED, ExportBrokerState.COLLECTED -> return@withTimeout
                    ExportBrokerState.ABORTED, ExportBrokerState.FINALIZED -> throw ContentHubUnavailable()
                    else -> delay(pollMs)
                }
            }
        }
    }

    private fun read(file: Path): ImportedFile {
        val data = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use { it.readNBytes(maxBytes + 1) }
        require(data.size in 1..maxBytes) { "File is empty or too large" }
        val name = file.fileName.toString()
        return ImportedFile(name, guessMimeType(name), data)
    }
}

internal fun guessMimeType(name: String): String =
    URLConnection.guessContentTypeFromName(name)?.lowercase(Locale.ROOT) ?: "application/octet-stream"

/** Files shared to the app wait here until a composer takes them, even when the share launched the app. */
internal class ContentShareInbox {
    private val waiting = MutableStateFlow<List<ImportedFile>>(emptyList())
    val pending = waiting

    fun offer(files: List<ImportedFile>) {
        if (files.isNotEmpty()) waiting.update { (it + files).takeLast(MAX_PENDING_FILES) }
    }

    fun take(): List<ImportedFile> {
        var taken = emptyList<ImportedFile>()
        waiting.update {
            taken = it
            emptyList()
        }
        return taken
    }
}

internal const val MAX_IMPORT_BYTES = 25 * 1024 * 1024
private const val IMPORT_TIMEOUT_MS = 10 * 60 * 1000L
private const val POLL_MS = 250L
private const val MAX_PENDING_FILES = 20
