package net.thunderbird.app.ubuntutouch.settings

import assertk.assertThat
import assertk.assertions.isEqualTo
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.composition.appCompositionDiModule
import net.thunderbird.app.ubuntutouch.CanonicalMessageListController
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.UtSyncScheduler
import net.thunderbird.app.ubuntutouch.canonicalMessageList
import net.thunderbird.app.ubuntutouch.folderDefaultsAccount
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.AccountDefaultsProvider
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.dsl.koinApplication
import org.koin.dsl.module

@OptIn(ExperimentalCoroutinesApi::class)
class UtMessageListSettingsTest {
    @get:Rule val directory = TemporaryFolder()

    private val account = AccountIdFactory.create()
    private val listed = LiveMailState(
        accounts = emptyList(),
        account = account,
        folder = MailFolder("INBOX", "Inbox"),
        messages = listOf(MailSummary("one", "First", "Alice", unread = true, effectiveDate = 1_700_000_000_000L)),
    )

    @Test
    fun `message list options survive a restart next to the theme`() {
        val path = directory.root.toPath().resolve("general-settings")
        val chosen = UtMessageListSettings(
            density = UiDensity.Compact,
            dateTimeFormat = MessageListDateTimeFormat.ISO,
            senderAboveSubject = true,
            showStars = false,
        )

        UtGeneralPreferences(path).apply {
            setTheme(AppTheme.DARK)
            setMessageList(chosen)
        }

        val reopened = UtGeneralPreferences(path)
        assertThat(reopened.messageList.value).isEqualTo(chosen)
        assertThat(reopened.theme.value).isEqualTo(AppTheme.DARK)
    }

    @Test
    fun `contact name and picture choices survive a restart and the address book is never stored`() {
        val path = directory.root.toPath().resolve("general-settings")
        val book = net.thunderbird.core.common.contact.ContactLookup { null }
        val preferences = UtGeneralPreferences(path)
        preferences.setMessageList(UtMessageListSettings(showContactNames = true, showContactPictures = false))
        preferences.attachContacts(book)
        preferences.setMessageList(preferences.messageList.value.copy(showStars = false))

        assertThat(preferences.messageList.value.contacts).isEqualTo(book)
        val reopened = UtGeneralPreferences(path).messageList.value
        assertThat(reopened.showContactNames).isEqualTo(true)
        assertThat(reopened.showContactPictures).isEqualTo(false)
        assertThat(reopened.contacts).isEqualTo(null)
    }

    @Test
    fun `a file holding only the theme reads the message list defaults`() {
        val path = directory.root.toPath().resolve("general-settings")
        Files.writeString(path, "theme=LIGHT\n")

        val preferences = UtGeneralPreferences(path)

        assertThat(preferences.theme.value).isEqualTo(AppTheme.LIGHT)
        assertThat(preferences.messageList.value).isEqualTo(UtMessageListSettings())
    }

    @Test
    fun `conversation grouping and delete confirmations persist under Thunderbird's keys`() {
        val path = directory.root.toPath().resolve("general-settings")
        val chosen = UtMessageListSettings(
            groupConversations = !UtMessageListSettings().groupConversations,
            confirmDelete = true,
            confirmDeleteStarred = true,
        )

        UtGeneralPreferences(path).setMessageList(chosen)

        assertThat(UtGeneralPreferences(path).messageList.value).isEqualTo(chosen)
        val text = Files.readString(path)
        assertThat(text.contains("isThreadedViewEnabled=false")).isEqualTo(true)
        assertThat(text.contains("confirmDelete=true")).isEqualTo(true)
        assertThat(text.contains("confirmDeleteStarred=true")).isEqualTo(true)
    }

    @Test
    fun `preview lines, correspondent names and the unread background persist and default as Thunderbird does`() {
        val path = directory.root.toPath().resolve("general-settings")
        assertThat(UtGeneralPreferences(path).messageList.value.previewLines).isEqualTo(2)
        assertThat(UtGeneralPreferences(path).messageList.value.showCorrespondentNames).isEqualTo(true)
        assertThat(UtGeneralPreferences(path).messageList.value.backgroundAsUnreadIndicator).isEqualTo(false)
        val chosen = UtMessageListSettings(
            previewLines = 4,
            showCorrespondentNames = false,
            backgroundAsUnreadIndicator = true,
        )

        UtGeneralPreferences(path).setMessageList(chosen)

        assertThat(UtGeneralPreferences(path).messageList.value).isEqualTo(chosen)
        Files.writeString(path, "messageListPreviewLines=99\n")
        assertThat(UtGeneralPreferences(path).messageList.value.previewLines).isEqualTo(2)
    }

    @Test
    fun `the Thunderbird preference managers read and write the same stored options`() = runTest {
        val preferences = UtGeneralPreferences(directory.root.toPath().resolve("general-settings"))
        val interaction = UtInteractionSettingsPreferenceManager(preferences)
        val inbox = UtDisplayInboxSettingsPreferenceManager(preferences)

        interaction.save(interaction.getConfig().copy(isConfirmDelete = true))
        inbox.save(inbox.getConfig().copy(isThreadedViewEnabled = false))

        assertThat(preferences.messageList.value.confirmDelete).isEqualTo(true)
        assertThat(interaction.getConfig().isConfirmDelete).isEqualTo(true)
        assertThat(interaction.getConfig().isConfirmDeleteStarred).isEqualTo(false)
        assertThat(inbox.getConfig().isThreadedViewEnabled).isEqualTo(false)
        assertThat(preferences.messageList.value.groupConversations).isEqualTo(false)
    }

    @Test
    fun `the list projection reads the options`() {
        val options = UtMessageListSettings(UiDensity.Relaxed, MessageListDateTimeFormat.ISO, true, false)

        val result = checkNotNull(listed.canonicalMessageList(options))

        assertThat(result.preferences.density).isEqualTo(UiDensity.Relaxed)
        assertThat(result.preferences.dateTimeFormat).isEqualTo(MessageListDateTimeFormat.ISO)
        assertThat(result.preferences.senderAboveSubject).isEqualTo(true)
        assertThat(result.preferences.showFavouriteButton).isEqualTo(false)
        assertThat(Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""").matches(result.messages.single().formattedReceivedAt))
            .isEqualTo(true)
    }

    @Test
    fun `the list controller applies an option change without a mailbox change`() = runTest {
        val factory = koinApplication {
            modules(
                appCompositionDiModule,
                module {
                    single<Logger> {
                        DefaultLogger(object : LogSink {
                            override val level = LogLevel.INFO
                            override fun log(event: LogEvent) = error("Unexpected reducer log")
                        })
                    }
                },
            )
        }.koin.get<MessageListContract.StateMachineFactory>()
        val options = MutableStateFlow(UtMessageListSettings())
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val testSubject = CanonicalMessageListController(MutableStateFlow(listed), {}, factory, scope, options)
        advanceUntilIdle()
        val before = testSubject.state.value as MessageListState.LoadedMessages
        assertThat(before.preferences.density).isEqualTo(UiDensity.Default)

        options.value = UtMessageListSettings(density = UiDensity.Compact, senderAboveSubject = true)
        advanceUntilIdle()

        val after = testSubject.state.value as MessageListState.LoadedMessages
        assertThat(after.preferences.density).isEqualTo(UiDensity.Compact)
        assertThat(after.preferences.senderAboveSubject).isEqualTo(true)
        testSubject.close()
    }

    @Test
    fun `an account without a stored interval checks on the default interval of Thunderbird for Android`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val testSubject = UtAccountSyncSettings(database)

            val minutes = testSubject.intervalMinutes(AccountIdFactory.create())

            assertThat(minutes).isEqualTo(AccountDefaultsProvider.DEFAULT_SYNC_INTERVAL)
            assertThat(minutes).isEqualTo(15)
        }
    }

    @Test
    fun `an interval stored as never stays never`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        val id = AccountIdFactory.create()
        MailDatabase(path).use { database -> UtAccountSyncSettings(database).setIntervalMinutes(id, -1) }

        MailDatabase(path).use { database ->
            assertThat(UtAccountSyncSettings(database).intervalMinutes(id)).isEqualTo(-1)
        }
    }

    @Test
    fun `a stored sync interval survives reopening the database`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        val id = AccountIdFactory.create()
        MailDatabase(path).use { database ->
            val settings = UtAccountSyncSettings(database)
            settings.setIntervalMinutes(id, 30)
            settings.setIntervalMinutes(id, 60)
        }
        MailDatabase(path).use { database ->
            assertThat(UtAccountSyncSettings(database).intervalMinutes(id)).isEqualTo(60)
        }
    }

    @Test
    fun `the scheduler uses the stored interval instead of the account field`() = runTest {
        val synced = mutableListOf<Int>()
        val stored = folderDefaultsAccount(AccountIdFactory.create())
        val scheduler = UtSyncScheduler(
            this,
            lastSyncTime = { 0L },
            intervalMinutes = { 15 },
            now = { testScheduler.currentTime },
        ) { synced += 1 }

        scheduler.scheduleMailSync(stored)
        testScheduler.advanceTimeBy(15 * 60_000L)
        testScheduler.runCurrent()

        assertThat(synced.size).isEqualTo(1)
        scheduler.cancelAllMailSync()
    }
}
