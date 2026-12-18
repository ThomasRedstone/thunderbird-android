package net.thunderbird.app.ubuntutouch.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.thunderbird.app.ubuntutouch.CONTENT_TYPE_ALL
import net.thunderbird.app.ubuntutouch.ContentImporter
import net.thunderbird.app.ubuntutouch.ExportDestination
import net.thunderbird.app.ubuntutouch.ImportedFile
import net.thunderbird.core.ui.contract.mvi.BaseViewModel

internal data class ContentImportState(
    val choosing: Boolean = false,
    val busy: Boolean = false,
    val sources: List<ExportDestination> = emptyList(),
    val notice: String? = null,
) {
    override fun toString(): String = "ContentImportState(redacted)"
}

internal sealed interface ContentImportEvent {
    /** List the apps that can supply files. */
    data object Choose : ContentImportEvent
    data class Select(val source: ExportDestination) : ContentImportEvent
    data object Cancel : ContentImportEvent
}

/** Asks a Content Hub source for files and hands them to [onFiles]; the source app shows its own picker. */
internal class ContentImportViewModel(
    private val importer: ContentImporter,
    private val onFiles: (List<ImportedFile>) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) : BaseViewModel<ContentImportState, ContentImportEvent, Nothing>(initialState = ContentImportState()),
    AutoCloseable {
    private var job: Job? = null

    override fun event(event: ContentImportEvent) {
        when (event) {
            ContentImportEvent.Choose -> if (!state.value.busy) run(listing = true) { listSources() }

            is ContentImportEvent.Select -> if (!state.value.busy) run(listing = false) { fetch(event.source) }

            ContentImportEvent.Cancel -> {
                job?.cancel()
                updateState { ContentImportState() }
            }
        }
    }

    private fun run(listing: Boolean, work: suspend () -> Unit) {
        updateState { it.copy(busy = true, choosing = listing || it.choosing, notice = null) }
        job = scope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                updateState { ContentImportState(notice = "Files could not be imported. Try again.") }
            }
        }
    }

    private suspend fun listSources() {
        val sources = importer.sources(CONTENT_TYPE_ALL)
        updateState {
            ContentImportState(
                choosing = sources.isNotEmpty(),
                sources = sources,
                notice = if (sources.isEmpty()) "No app can supply files right now." else null,
            )
        }
    }

    private suspend fun fetch(source: ExportDestination) {
        val files = importer.import(source)
        onFiles(files)
        updateState { ContentImportState() }
    }

    override fun close() {
        scope.cancel()
    }
}
