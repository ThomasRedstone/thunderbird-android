package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Toolkit
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.composition.appCompositionDiModule
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.settings.utSettingsDiModule
import net.thunderbird.app.ubuntutouch.ui.ComposerViewModel
import net.thunderbird.app.ubuntutouch.ui.FolderSettingsSources
import net.thunderbird.app.ubuntutouch.ui.LiveMailViewModel
import net.thunderbird.app.ubuntutouch.ui.LocalContactSuggestions
import net.thunderbird.app.ubuntutouch.ui.MailApplicationScreen
import net.thunderbird.app.ubuntutouch.ui.MailMoveViewModel
import net.thunderbird.app.ubuntutouch.ui.ServerSearchViewModel
import net.thunderbird.app.ubuntutouch.ui.UtSettingsScreen
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.logging.console.ConsoleLogSink
import net.thunderbird.components.ui.bolt.atom.Surface
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.core.common.contact.ContactSuggestionSource
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.navigation.drawer.dropdown.featureNavigationDrawerDropdownDiModule
import org.koin.core.context.startKoin
import org.koin.dsl.module
import org.koin.dsl.onClose

private const val FP4_UI_DENSITY = 2.75f

// The desktop entry point composes the platform window and app-specific Koin services.
@Suppress("LongMethod", "CyclomaticComplexMethod")
fun main() {
    applyEnvironmentLocale()
    prepareCache()
    val isUbuntuTouch = System.getenv("APP_ID")?.startsWith("mail-demo.thomasredstone_") == true
    // Xwayland/Mir maximises the outer frame without resizing Compose's initial
    // canvas. Match the actual screen explicitly, as in the mobileapp port.
    val screenSize = if (isUbuntuTouch) Toolkit.getDefaultToolkit().screenSize else null
    val koin = startApplicationKoin(isUbuntuTouch)
    initializeMailRuntime(koin.get())
    if (isUbuntuTouch) registerPushRelayInBackground(koin.get(), koin.get())
    runBlocking { initializeBundledFeatureFlags(koin) }
    val keyboard = if (isUbuntuTouch) koin.get<MaliitKeyboard>() else null
    val sharedSync = koin.getOrNull<UtSharedSync>() != null
    // The hub calls our share handler only once it is registered, so connect at launch, off the UI thread.
    val importRuntime = if (isUbuntuTouch) koin.get<ContentImportRuntime>() else null
    importRuntime?.let { thread(isDaemon = true, name = "content-hub-import") { it.start() } }
    // A finger reaches the app as a mouse button under Xwayland; MAIL_TOUCH_INPUT=1 tries the same on a PC.
    if (isUbuntuTouch || System.getenv("MAIL_TOUCH_INPUT") == "1") TouchPointerBridge.install(koin.get())
    application {
        val scope = rememberCoroutineScope()
        val lifecycle = remember { MailWindowLifecycle(scope) }
        Window(
            onCloseRequest = { lifecycle.requestClose(::exitApplication) },
            title = "Mail — Ubuntu Touch",
            state = rememberWindowState(
                width = screenSize?.width?.dp ?: 420.dp,
                height = screenSize?.height?.dp ?: 800.dp,
            ),
        ) {
            KeyboardWindowFocus(window, keyboard, lifecycle)
            val density = if (isUbuntuTouch) Density(FP4_UI_DENSITY) else LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides density,
                LocalContactSuggestions provides if (isUbuntuTouch) koin.get<ContactSuggestionSource>() else null,
            ) {
                val preferences = remember { koin.get<UtGeneralPreferences>() }
                if (isUbuntuTouch) ContactBookEffect(koin.get<DbusContactSource>(), preferences)
                val appTheme by preferences.theme.collectAsState()
                val systemDark = remember { systemPrefersDark(isUbuntuTouch) } ?: isSystemInDarkTheme()
                ThunderbirdBoltTheme(darkTheme = appTheme.isDark(systemDark)) {
                    Surface(Modifier.fillMaxSize()) {
                        KeyboardBridge(keyboard) {
                            MailApplicationScreen(
                                createMailbox = { koin.get<LiveMailViewModel>() },
                                createComposer = { koin.get<ComposerViewModel>() },
                                lifecycle = lifecycle,
                                createSave = { koin.get<MessageSaveRuntime>() },
                                createMoves = { koin.get<MailMoveViewModel>() },
                                messageListRenderer = koin.get<MessageListContract.MessageListScreenRenderer>(),
                                messageListStateMachineFactory =
                                koin.get<MessageListContract.StateMachineFactory>(),
                                messageListOptions = preferences.messageList,
                                // With the shared engine the list searches the server; this screen is the fallback.
                                createServerSearch = if (sharedSync) null else ({ koin.get<ServerSearchViewModel>() }),
                                importRuntime = importRuntime,
                                hasAccounts = { koin.get<UtAccountManager>().findAll().isNotEmpty() },
                                settings = { onClose, fixPasswordOf ->
                                    UtSettingsScreen(
                                        accounts = koin.get(),
                                        preferences = preferences,
                                        provider = koin.get(),
                                        notificationSettings = koin.get(),
                                        onClose = onClose,
                                        identityStore = koin.get(),
                                        folderSettings = FolderSettingsSources(koin.get(), koin.get(), koin.get()),
                                        onPushContentChange = {
                                            if (isUbuntuTouch) registerPushRelayInBackground(koin.get(), koin.get())
                                        },
                                        fixPasswordOf = fixPasswordOf,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun AppTheme.isDark(systemDark: Boolean) = when (this) {
    AppTheme.LIGHT -> false
    AppTheme.DARK -> true
    AppTheme.FOLLOW_SYSTEM -> systemDark
}

@Suppress("LongMethod") // One flat list of Koin definitions.
private fun startApplicationKoin(isUbuntuTouch: Boolean) = startKoin {
    // Read once. The shared Thunderbird sync engine is on unless the General setting
    // or MAIL_DEMO_SHARED_SYNC=0 turns it off.
    val sharedSync = sharedSyncEnabled(
        stored = UtGeneralPreferences(mailDatabasePath().resolveSibling("general-settings")).sharedSync.value,
    )
    modules(
        appCompositionDiModule,
        messageHtmlDiModule,
        module {
            single { MailDatabase(mailDatabasePath()) }
            single { AccountSettingsStorage(get()) }
            single<CredentialStore> {
                if (isUbuntuTouch) {
                    ChunkedCredentialStore(
                        SignonCredentialStore(SignonIdentityIndex(get())),
                        ProtectedPayloadJournal(get()),
                    )
                } else {
                    SecretServiceCredentialStore()
                }
            }
            single { OAuthProviderRegistry() }
            single { UtAccountManager(get(), get(), get(), onDeleted = { get<UtMessageStoreProvider>().delete(it) }) }
            single { ManagedOAuthCredentialStore(get()) }
            single { OAuthTokenStore(get<ManagedOAuthCredentialStore>()) }
            single { JdkOAuthTokenHttp() } onClose { it?.close() }
            single { OAuthTokenClient(get<JdkOAuthTokenHttp>()) }
            single<OAuthIdentityVerifier> { HttpsOAuthIdentityVerifier(get<JdkOAuthTokenHttp>()) }
            single { OAuthTokenCoordinator(get(), get()) }
            single { OAuthMailAuthentication(get(), get()) }
            single<OAuthBrowser> { if (isUbuntuTouch) LomiriOAuthBrowser() else DesktopOAuthBrowser() }
            single { OAuthAccountAuthorization(get(), get(), get(), get(), identity = get()) }
            single<NewMailNotifier> { newMailNotifier(isUbuntuTouch, get(), get()) }
            single {
                ForegroundMailSessionFactory(
                    get(),
                    get(),
                    JvmTrustedSocketFactory(),
                    get(),
                    oauth = get(),
                    stores = get(),
                    newMail = get(),
                )
            }
            single<LiveMailRepository> {
                PersistentLiveMailRepository(
                    get(),
                    get(),
                    get(),
                    get(),
                    shared = if (sharedSync) get() else null,
                    accounts = get(),
                    attachmentRoot = privateExportDirectory(mailDatabasePath().parent.resolve("forward-attachments")),
                )
            }
            single<ServerSearchOperations> { PersistentServerSearchOperations(get(), get(), get(), get()) }
            factory { ServerSearchViewModel(get(), get()) }
            single { UtMessageStoreProvider(mailDatabasePath().parent, engineLogger(get())) } onClose { it?.close() }
            single { MailSortPreferences(mailDatabasePath().resolveSibling("mail-sort")) }
            single<MessageHtmlViewer> { messageHtmlViewer(isUbuntuTouch) }
            factory {
                LiveMailViewModel(get(), get(), sortPreferences = get(), htmlViewer = get(), notifications = get())
            }
            single { MessageSaveRuntime(get(), get(), mailDatabasePath().parent, currentAppId()) }
            single { ContentImportRuntime(currentAppId(), contentHubIncomingRoots(currentAppId())) } onClose
                { it?.close() }
            single<MailMoveOperations> {
                PersistentMailMoveOperations(get(), get(), get(), get(), if (sharedSync) get() else null)
            }
            single { MailMoveViewModel(get()) }
            single { OutgoingMailStore(get()) }
            single<OutgoingTransport> { SessionOutgoingTransport(get()) }
            single { SentCopyStore(get(), get()) }
            single<SentCopyTransport> { SessionSentCopyTransport(get()) }
            single { SentCopyFiler(get(), get()) }
            single { OutgoingMailSender(get(), get(), get()) }
            single { UtIdentityStore(get()) }
            factory {
                ComposerViewModel(
                    get(),
                    get(),
                    get(),
                    filing = get(),
                    identityStore = get(),
                    outbox = if (sharedSync) {
                        SharedComposerOutbox(get(), get(), get(), ComposerDraftMirror(get(), get()))
                    } else {
                        null
                    },
                )
            }
            single<Logger> { DefaultLogger(sink = ConsoleLogSink()) }
            single { MaliitKeyboard(get()) }
            single { DbusContactSource(photoDirectory = contactPhotoDirectory()) }
            single<ContactSuggestionSource> { get<DbusContactSource>() }
        },
        utDrawerDiModule,
        utAccountSetupDiModule,
        utSettingsDiModule,
        featureNavigationDrawerDropdownDiModule,
    )
    if (sharedSync) modules(utSharedSyncDiModule())
}.koin

internal fun currentAppId(): String = System.getenv("APP_ID") ?: "mail-demo.thomasredstone_mail-demo_0.1.32"

@Composable
private fun KeyboardWindowFocus(window: java.awt.Window, keyboard: MaliitKeyboard?, lifecycle: MailWindowLifecycle) {
    DisposableEffect(window, keyboard) {
        val listener = object : WindowAdapter() {
            override fun windowLostFocus(event: WindowEvent) {
                keyboard?.windowFocusChanged(false)
                lifecycle.background()
            }
            override fun windowGainedFocus(event: WindowEvent) {
                keyboard?.windowFocusChanged(true)
            }
        }
        window.addWindowFocusListener(listener)
        onDispose {
            window.removeWindowFocusListener(listener)
            keyboard?.windowFocusChanged(false)
        }
    }
}

/** Where pictures that the address book hands over inline are kept for the list: `<cache>/<package>/contact-photos`. */
private fun contactPhotoDirectory(): Path {
    val cache = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }?.let(Path::of)
        ?.takeIf { it.isAbsolute } ?: Path.of(System.getProperty("user.home"), ".cache")
    val app = currentAppId().substringBefore('_')
    return cache.resolve(app).resolve("contact-photos")
}

/** Loads the address book once the window is up and hands it to the settings the list and reader read. */
@Composable
private fun ContactBookEffect(source: DbusContactSource, preferences: UtGeneralPreferences) {
    val lookup by source.lookup.collectAsState()
    LaunchedEffect(Unit) { source.refresh() }
    LaunchedEffect(lookup) { preferences.attachContacts(lookup) }
}
