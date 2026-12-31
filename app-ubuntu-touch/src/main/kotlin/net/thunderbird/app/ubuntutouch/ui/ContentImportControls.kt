package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ContentImportRuntime
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge

/**
 * What follows the composer's "Add attachment" action: pick a source app, then wait for it to hand over files.
 * Nothing shows while no attaching is under way.
 */
@Composable
internal fun ContentImportControls(state: ContentImportState, onEvent: (ContentImportEvent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.notice?.let { TextBodyLarge(it) }
        if (state.busy) {
            TextBodyLarge("Waiting for the other app…")
            ButtonText("Cancel attaching", { onEvent(ContentImportEvent.Cancel) })
        } else if (state.choosing) {
            TextBodyLarge("Attach a file from:")
            state.sources.forEach { source ->
                ButtonText(source.name, { onEvent(ContentImportEvent.Select(source)) })
            }
            ButtonText("Cancel attaching", { onEvent(ContentImportEvent.Cancel) })
        }
    }
}

/** The composer's attach action: [choose] starts it (the app bar's attachment icon), [panel] shows its progress. */
internal class ComposerAttach(val choose: () -> Unit, val panel: @Composable () -> Unit)

/** The composer's Attach control, owning an import model that hands imported files to [onEvent]. */
@Composable
internal fun rememberImportAttach(runtime: ContentImportRuntime, onEvent: (ComposerEvent) -> Unit): ComposerAttach {
    val model = remember(runtime, onEvent) {
        ContentImportViewModel(runtime.importer, { onEvent(ComposerEvent.AttachFiles(it)) })
    }
    DisposableEffect(model) { onDispose { model.close() } }
    return remember(model) {
        ComposerAttach({ model.event(ContentImportEvent.Choose) }) {
            val state by model.state.collectAsState()
            ContentImportControls(state, onEvent = model::event)
        }
    }
}
