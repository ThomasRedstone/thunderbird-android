package net.thunderbird.app.ubuntutouch

import com.fsck.k9.message.html.htmlDiModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import net.thunderbird.android.feature.mail.message.reader.api.css.DefaultCssClassNameProvider
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.core.featureflag.coreFeatureFlagDiModule
import net.thunderbird.core.featureflag.inject.qualifier.InjectQualifier
import net.thunderbird.core.featureflag.keys.GeneratedFeatureFlagKey
import net.thunderbird.core.featureflag.model.EmptyAppVariantOverride
import net.thunderbird.core.featureflag.provider.BundledCatalogFeatureFlagProvider
import net.thunderbird.core.featureflag.provider.context.FeatureFlagContext.Value
import net.thunderbird.core.featureflag.provider.context.ImmutableFeatureFlagContext
import net.thunderbird.core.featureflag.serialization.FlagRegistryOverrideSerializer
import net.thunderbird.feature.mail.message.reader.api.css.CssClassNameProvider
import org.koin.core.Koin
import org.koin.core.qualifier.named
import org.koin.dsl.module

private const val CSS_NAMESPACE = "mail-demo-thomasredstone"
private const val FLAG_RESOLVE_TIMEOUT_MS = 2_000L
private const val FLAG_RESOLVE_POLL_MS = 10L
private val BUNDLED_ONLY = named("ubuntu-touch-bundled-feature-flags")

/**
 * Thunderbird's message-HTML pipeline, with feature flags read from the catalog bundled in the app.
 *
 * Only the bundled catalog is consulted: the remote catalog and its config store are never created, so the
 * app makes no feature-flag network requests. Build-variant overrides are Android app specifics and are
 * ignored, which leaves the catalog defaults.
 */
internal val messageHtmlDiModule = module {
    includes(coreFeatureFlagDiModule, htmlDiModule)
    factory {
        FlagRegistryOverrideSerializer(
            k9Factory = EmptyAppVariantOverride,
            thunderbirdFactory = EmptyAppVariantOverride,
        )
    }
    single(BUNDLED_ONLY) {
        BundledCatalogFeatureFlagProvider(
            dataSource = get(named(InjectQualifier.Local)),
            logger = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }
    single<FeatureFlagProvider> { UtFeatureFlagProvider(get<BundledCatalogFeatureFlagProvider>(BUNDLED_ONLY)) }
    single<CssClassNameProvider> { DefaultCssClassNameProvider(get(), CSS_NAMESPACE) }
    single {
        val preferences = getOrNull<UtGeneralPreferences>()
        MessageBodyHtml(get()) { preferences?.messageList?.value?.fixedWidthFont == true }
    }
}

/** Loads the bundled catalog and waits until its flags can be read; call once after Koin starts. */
internal suspend fun initializeBundledFeatureFlags(koin: Koin) {
    koin.get<BundledCatalogFeatureFlagProvider>(BUNDLED_ONLY).initialize(
        ImmutableFeatureFlagContext(
            targetingKey = "ubuntu-touch",
            attributes = mapOf("app" to Value.String("ubuntu-touch"), "build_type" to Value.String("release")),
        ),
    )
    val flags = koin.get<FeatureFlagProvider>()
    withTimeoutOrNull(FLAG_RESOLVE_TIMEOUT_MS) {
        while (flags.provide(GeneratedFeatureFlagKey.USE_NEW_MESSAGE_READER_CSS_STYLES) ==
            FeatureFlagResult.Unavailable
        ) {
            delay(FLAG_RESOLVE_POLL_MS)
        }
    }
}
