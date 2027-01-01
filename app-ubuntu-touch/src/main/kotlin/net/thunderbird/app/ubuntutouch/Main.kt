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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import net.thunderbird.app.composition.appCompositionDiModule
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.settings.utSettingsDiModule
import net.thunderbird.app.ubuntutouch.ui.ComposerViewModel
import net.thunderbird.app.ubuntutouch.ui.FolderSettingsSources
import net.thunderbird.app.ubuntutouch.ui.LiveMailViewModel
import net.thunderbird.app.ubuntutouch.ui.LocalContactSuggestions
import net.thunderbird.app.ubuntutouch.ui.MailApplicationScreen
import net.thunderbird.app.ubuntutouch.ui.MailMoveViewModel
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
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module
import org.koin.dsl.onClose

/** How long the setup wizard's classes wait after the app shows it has no account. */
private const val SETUP_SETTLE_MILLIS = 300L

// The desktop entry point composes the platform window and app-specific Koin services.
fun main(args: Array<String>) {
    StartupTrace.mark("main")
    // Before anything touches disk, the network or a credential store.
    val testMode = try {
        startTestMode()
    } catch (refused: TestModeException) {
        System.err.println("Refusing to start: ${refused.message}")
        kotlin.system.exitProcess(TEST_MODE_REFUSED_EXIT_CODE)
    }
    // One instance per data directory, decided before any store is opened: a second start (an old version still
    // running after an install, a second launch) hands its links to the running instance and exits.
    val second = startSingleInstance(
        ensureMailDataDirectory(),
        args.toList(),
        DbusInstanceHandOver(),
        System.err::println,
    ) { lock -> runMail(args, testMode, lock) }
    if (second != null) kotlin.system.exitProcess(second.exitCode)
}

// Everything that opens a store runs here, only in the process that holds the data-directory lock.
@Suppress("LongMethod", "CyclomaticComplexMethod")
private fun runMail(args: Array<String>, testMode: TestMode?, lock: InstanceLock) {
    applyEnvironmentLocale()
    prepareCache()
    ClassDataArchive.dumpLaterIfRequested()
    val isUbuntuTouch = System.getenv("APP_ID")?.startsWith("mail-demo.thomasredstone_") == true
    // Xwayland/Mir maximises the outer frame without resizing Compose's initial
    // canvas. Match the actual screen explicitly, as in the mobileapp port.
    // MAIL_WINDOW=screen lays a PC window out the same way, to preview the phone's layout (with MAIL_UI_DENSITY).
    val fillScreen = isUbuntuTouch || System.getenv("MAIL_WINDOW") == "screen"
    if (isUbuntuTouch) StartupWarmup.skia()
    val screenSizeLookup = if (fillScreen) StartupWarmup.screenSize() else null
    // Lomiri hands mailto: and notification links to the app as launch arguments, or to the running instance over
    // D-Bus. Listen first, so a link that arrives while the app is starting is kept.
    val links = AppLinkInbox().apply { offer(args.toList()) }
    if (isUbuntuTouch) startLinkService(links, lock)
    // A dark screen counts as the background, whatever the window says (see [ScreenState]).
    val screen = screenStateFromEnvironment(testMode, isUbuntuTouch)
    val lifecycle = MailWindowLifecycle(CoroutineScope(SupervisorJob() + Dispatchers.Main), screen)
    // The formatted-view helper reports its window, so that moving to it is not leaving the app.
    val appFocus = AppFocus(lifecycle)
    val koin = startApplicationKoin(isUbuntuTouch, testMode, appFocus.helper)
    StartupTrace.mark("koin-started")
    // SIGTERM (stop-running.sh before an install, the session ending) saves open editors, then closes the stores.
    // Its first act is the exit entry of the diagnostic log, once that log is open.
    val processExit = AtomicReference<ProcessExit?>()
    AppShutdown(lifecycle, closeStores = koin::close, lock = lock, beforeSaves = { processExit.get()?.write() })
        .install()
    initializeMailRuntime(koin.get())
    val diagnostics = koin.get<SyncDiagnosticLog>()
    processExit.set(ProcessExit(diagnostics).apply { installSignalNotes() })
    // Which lifecycle signals arrive, and what the release does, go to the sync diagnostic log (content-free), with an
    // alive entry every few minutes so that a later reading shows when the process stopped.
    LifecycleDiagnostics(diagnostics).apply {
        attach(lifecycle)
        startAlive()
    }
    diagnostics.record("screen", "source" to screen.source(), "on" to (screen.isOn()?.toString() ?: "unknown"))
    // A start with the screen off is in the background from the first moment, before any check is armed.
    lifecycle.checkScreen()
    startForegroundChecks(koin.get { parametersOf(lifecycle.inForeground) }, lifecycle)
    // Memory the app is not using goes back to the system when the window leaves the foreground.
    lifecycle.watchForeground(BackgroundMemoryRelease(diagnostics = diagnostics)::onForeground)
    // A suspend or freeze comes without notice; the first tick after it reports it (see [SuspendWatch]).
    SuspendWatch.start(lifecycle)
    if (isUbuntuTouch && testMode == null) registerPushRelayInBackground(koin.get(), koin.get())
    val featureFlags = StartupWarmup.featureFlags(koin)
    // Loads the classes that first opening a screen reads from the jars, once start-up has settled.
    val firstOpen = FirstOpenWarmup().apply { start() }
    // And the setup wizard's, once the app shows it has no account, just after the page it shows has drawn.
    val setupClasses = FirstOpenWarmup(
        classNames = { FirstOpenWarmup.listedClasses(FirstOpenWarmup.SETUP_CLASS_LIST) },
        what = "account-setup",
    )
    val keyboard = if (isUbuntuTouch || testMaliitRequested(testMode)) koin.get<MaliitKeyboard>() else null
    val keyboardProbe = keyboardProbeFromEnvironment(testMode)
    val semanticsDump = semanticsDumpFromEnvironment(testMode)
    // The hub calls our share handler only once it is registered, so connect at launch, off the UI thread.
    val importRuntime = if (isUbuntuTouch) koin.get<ContentImportRuntime>() else null
    importRuntime?.let { thread(isDaemon = true, name = "content-hub-import") { it.start() } }
    // A finger reaches the app as a mouse button under Xwayland; MAIL_TOUCH_INPUT=1 tries the same on a PC.
    if (isUbuntuTouch || System.getenv("MAIL_TOUCH_INPUT") == "1") TouchPointerBridge.install(koin.get())
    val screenSize = screenSizeLookup?.get()
    val uiDensity = UiDensity.select(System.getenv(), isUbuntuTouch, screenSize?.width, screenSize?.height)
    application {
        StartupTrace.mark("application-entered")
        Window(
            onCloseRequest = {
                lifecycle.requestClose {
                    processExit.get()?.windowClosed()
                    exitApplication()
                }
            },
            title = "Mail — Ubuntu Touch",
            // No decorations where the window fills the screen. Mir under Lomiri is a WM AWT does not know, and AWT
            // guesses a decorated frame's insets as 25/5/5/5 px until the WM sets _NET_FRAME_EXTENTS, which Mir, not
            // reparenting, never does. Compose then drew into frame minus insets: 1070 px of a 1080 px screen, with the
            // wallpaper in the 10 px strip at the right (and the canvas 50 px taller than the stage below the status
            // bar). An undecorated frame has no insets and takes the size the WM gives it.
            undecorated = fillScreen,
            state = rememberWindowState(
                width = screenSize?.width?.dp ?: 420.dp,
                height = screenSize?.height?.dp ?: 800.dp,
            ),
        ) {
            // Everything below may read feature flags; they have been loading since Koin started.
            remember {
                featureFlags.join()
                StartupTrace.mark("flags-ready")
            }
            StartupTrace.mark("window-composed")
            LaunchedEffect(Unit) {
                withFrameNanos { }
                StartupTrace.mark("first-frame")
            }
            KeyboardWindowFocus(window, keyboard, appFocus)
            if (semanticsDump != null) WindowSemanticsDump(window, semanticsDump)
            // Font scale 1: Lomiri has no text-size setting, so sp == dp as on Android by default (see UiDensity).
            val density = uiDensity?.let { Density(it, fontScale = 1f) } ?: LocalDensity.current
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
                        KeyboardBridge(keyboard, keyboardProbe) {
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
                                onIdle = firstOpen::idle,
                                onNoAccount = {
                                    setupClasses.idle()
                                    setupClasses.start(settleMillis = SETUP_SETTLE_MILLIS)
                                },
                                importRuntime = importRuntime,
                                hasAccounts = { koin.get<UtAccountManager>().findAll().isNotEmpty() },
                                links = links,
                                settings = { onClose, fixPasswordOf, fixOutgoing ->
                                    UtSettingsScreen(
                                        accounts = koin.get(),
                                        preferences = preferences,
                                        provider = koin.get(),
                                        notificationSettings = koin.get(),
                                        onClose = onClose,
                                        identityStore = koin.get(),
                                        folderSettings = FolderSettingsSources(koin.get(), koin.get(), koin.get()),
                                        onPushContentChange = {
                                            if (isUbuntuTouch &&
                                                testMode == null
                                            ) {
                                                registerPushRelayInBackground(koin.get(), koin.get())
                                            }
                                        },
                                        fixPasswordOf = fixPasswordOf,
                                        fixOutgoing = fixOutgoing,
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

/** Mail is checked while the window has focus; see [UtForegroundSync]. */
private fun startForegroundChecks(checks: UtForegroundSync, lifecycle: MailWindowLifecycle) {
    lifecycle.watchForeground { if (it) checks.foreground() else checks.background() }
    lifecycle.watchResume { checks.resumed() }
}

/** Best effort: without the service the app still opens, and a link then only works as a launch argument. */
@Suppress("TooGenericExceptionCaught")
private fun startLinkService(links: AppLinkInbox, lock: InstanceLock) {
    try {
        val appId = currentAppId()
        val service = DbusApplicationService(appId, links)
        // Where a second start hands its links: this process's own connection and object path, whatever version
        // (and so app id and object path) the second start is.
        lock.publish(lock.owner.copy(busName = service.busName, objectPath = applicationObjectPath(appId)))
    } catch (_: Exception) {
        // No session bus: nothing to receive links from, and a second start exits without handing over.
    }
}

private fun AppTheme.isDark(systemDark: Boolean) = when (this) {
    AppTheme.LIGHT -> false
    AppTheme.DARK -> true
    AppTheme.FOLLOW_SYSTEM -> systemDark
}

@Suppress("LongMethod") // One flat list of Koin definitions.
private fun startApplicationKoin(
    isUbuntuTouch: Boolean,
    testMode: TestMode?,
    helperFocus: HelperWindowFocus,
) = startKoin {
    modules(
        appCompositionDiModule,
        messageHtmlDiModule,
        module {
            single { MailDatabase(mailDatabasePath()) } onClose { it?.close() }
            // In test mode the real stores (SignOn, SecretService) are never constructed.
            single<CredentialStore> {
                credentialStoreFor(testMode, mailDatabasePath().parent) {
                    realCredentialStore(isUbuntuTouch, get<MailDatabase>())
                }
            }
            single { AccountSettingsStorage(get()) }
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
            single<AccountErrorNotifier> { accountErrorNotifier(isUbuntuTouch, get(), get()) }
            single {
                PersistentLiveMailRepository(
                    get(),
                    get(),
                    get(),
                    shared = get(),
                    accounts = get(),
                    attachmentRoot = privateExportDirectory(mailDatabasePath().parent.resolve("forward-attachments")),
                    privacy = { get<UtGeneralPreferences>().privacy.value },
                )
            }
            single { UtMessageStoreProvider(mailDatabasePath().parent, engineLogger(get())) } onClose { it?.close() }
            single { MailSortPreferences(mailDatabasePath().resolveSibling("mail-sort")) }
            single<MessageHtmlViewer> { messageHtmlViewer(isUbuntuTouch, focus = helperFocus) }
            factory {
                LiveMailViewModel(
                    get(),
                    get(),
                    sortPreferences = get(),
                    htmlViewer = get(),
                    notifications = get(),
                    mailChecked = get<UtInboxChecks>().automaticallyChecked,
                    mailRefused = get<UtInboxChecks>().automaticRefusals,
                    linkOpener = if (isUbuntuTouch) LomiriLinkOpener() else DesktopLinkOpener(),
                    postRemoveNavigation = { get<UtGeneralPreferences>().messageList.value.postRemoveNavigation },
                )
            }
            single { MessageSaveRuntime(get(), get(), mailDatabasePath().parent, currentAppId()) }
            single { ContentImportRuntime(currentAppId(), contentHubIncomingRoots(currentAppId())) } onClose
                { it?.close() }
            single<MailMoveOperations> { PersistentMailMoveOperations(get(), get(), get(), get()) }
            single { MailMoveViewModel(get()) }
            single { OutgoingMailStore(get(), privacy = { get<UtGeneralPreferences>().privacy.value }) }
            single { SentCopyStore(get(), get()) }
            single { UtIdentityStore(get()) }
            factory {
                ComposerViewModel(
                    get(),
                    get(),
                    SharedComposerOutbox(get(), get(), get(), ComposerDraftMirror(get(), get())),
                    sentFolders = get(),
                    identityStore = get(),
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
    modules(utSharedSyncDiModule())
    modules(utForegroundSyncDiModule(testMode))
    if (testMode != null) modules(testModeModule(testMode))
}.koin

internal fun currentAppId(): String = System.getenv("APP_ID") ?: "mail-demo.thomasredstone_mail-demo_0.1.32"

@Composable
private fun KeyboardWindowFocus(window: java.awt.Window, keyboard: MaliitKeyboard?, focus: AppFocus) {
    DisposableEffect(window, keyboard) {
        val listener = object : WindowAdapter() {
            override fun windowLostFocus(event: WindowEvent) {
                keyboard?.windowFocusChanged(false)
            }
            override fun windowGainedFocus(event: WindowEvent) {
                keyboard?.windowFocusChanged(true)
            }
        }
        val appFocus = focus.listener
        window.addWindowFocusListener(listener)
        // WINDOW_ICONIFIED and WINDOW_DEICONIFIED come under WINDOW_EVENT_MASK; WINDOW_STATE_EVENT_MASK is only
        // WINDOW_STATE_CHANGED, which AppFocus does not use.
        Toolkit.getDefaultToolkit().addAWTEventListener(
            appFocus,
            AWTEvent.WINDOW_FOCUS_EVENT_MASK or AWTEvent.WINDOW_EVENT_MASK,
        )
        onDispose {
            Toolkit.getDefaultToolkit().removeAWTEventListener(appFocus)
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

private fun realCredentialStore(isUbuntuTouch: Boolean, database: MailDatabase): CredentialStore =
    if (isUbuntuTouch) {
        ChunkedCredentialStore(SignonCredentialStore(SignonIdentityIndex(database)), ProtectedPayloadJournal(database))
    } else {
        SecretServiceCredentialStore()
    }
