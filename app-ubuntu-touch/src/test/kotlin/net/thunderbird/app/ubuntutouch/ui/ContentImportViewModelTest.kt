package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.ContentHubUnavailable
import net.thunderbird.app.ubuntutouch.ContentImportBroker
import net.thunderbird.app.ubuntutouch.ContentImporter
import net.thunderbird.app.ubuntutouch.ContentShareInbox
import net.thunderbird.app.ubuntutouch.ExportBrokerState
import net.thunderbird.app.ubuntutouch.ExportDestination
import net.thunderbird.app.ubuntutouch.ImportTransferReference
import net.thunderbird.app.ubuntutouch.ImportedFile
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ContentImportViewModelTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `choosing lists sources and selecting one delivers the files`() = runTest {
        val file = directory.newFile("photo.jpg").also { Files.write(it.toPath(), byteArrayOf(7)) }.toPath()
        val broker = FakeImportBroker(listOf(file))
        val delivered = mutableListOf<ImportedFile>()
        val testSubject =
            ContentImportViewModel(ContentImporter({ broker }, pollMs = 1), { delivered += it }, backgroundScope)

        testSubject.event(ContentImportEvent.Choose)
        val listed = testSubject.state.first { it.choosing && !it.busy }
        assertThat(listed.sources.map { it.name }).isEqualTo(listOf("Gallery"))

        testSubject.event(ContentImportEvent.Select(listed.sources.single()))
        testSubject.state.first { !it.choosing && !it.busy && delivered.isNotEmpty() }
        assertThat(delivered.single().mimeType).isEqualTo("image/jpeg")
        assertThat(broker.calls.last()).isEqualTo("finalize")
    }

    @Test
    fun `a failed import tells the user and aborts the transfer`() = runTest {
        val broker = FakeImportBroker(emptyList(), failCollect = true)
        val delivered = mutableListOf<ImportedFile>()
        val testSubject =
            ContentImportViewModel(ContentImporter({ broker }, pollMs = 1), { delivered += it }, backgroundScope)

        testSubject.event(ContentImportEvent.Choose)
        val listed = testSubject.state.first { it.choosing && !it.busy }
        testSubject.event(ContentImportEvent.Select(listed.sources.single()))
        val failed = testSubject.state.first { it.notice != null }
        assertThat(failed.busy).isFalse()
        assertThat(delivered.isEmpty()).isEqualTo(true)
        assertThat(broker.calls.last()).isEqualTo("abort")
    }

    @Test
    fun `the share inbox keeps files until taken`() {
        val inbox = ContentShareInbox()
        inbox.offer(listOf(ImportedFile("a.txt", "text/plain", byteArrayOf(1))))
        inbox.offer(emptyList())
        assertThat(inbox.take().size).isEqualTo(1)
        assertThat(inbox.take().isEmpty()).isEqualTo(true)
        assertThat(inbox.pending.value.isEmpty()).isEqualTo(true)
    }
}

private class FakeImportBroker(private val files: List<Path>, private val failCollect: Boolean = false) :
    ContentImportBroker {
    val calls = mutableListOf<String>()
    private val reference = ImportTransferReference(":1.1", "/transfers/x/import/1")
    override fun sources(type: String) = listOf(ExportDestination("gallery", "Gallery"))
    override fun create(source: ExportDestination, type: String) = reference
    override fun attach(path: String) = reference
    override fun start(reference: ImportTransferReference) {
        calls += "start"
    }
    override fun state(reference: ImportTransferReference) = ExportBrokerState.CHARGED
    override fun collect(reference: ImportTransferReference): List<Path> {
        calls += "collect"
        if (failCollect) throw ContentHubUnavailable()
        return files
    }
    override fun finish(reference: ImportTransferReference) {
        calls += "finalize"
    }
    override fun abort(reference: ImportTransferReference) {
        calls += "abort"
    }
}
