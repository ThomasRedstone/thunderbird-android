package net.thunderbird.app.ubuntutouch

import net.thunderbird.core.featureflag.FeatureFlagKey
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.core.featureflag.keys.GeneratedFeatureFlagKey

/**
 * Turns off features that have no Ubuntu Touch screens yet and reads every other flag from the bundled catalog.
 */
internal class UtFeatureFlagProvider(private val catalog: FeatureFlagProvider) : FeatureFlagProvider {
    override fun provide(key: FeatureFlagKey): FeatureFlagResult =
        if (key in UNSUPPORTED) FeatureFlagResult.Disabled else catalog.provide(key)

    private companion object {
        // Thundermail sign-in and QR import are Android-only screens.
        val UNSUPPORTED: Set<FeatureFlagKey> = setOf(GeneratedFeatureFlagKey.THUNDERMAIL_ONBOARDING_ENABLED)
    }
}
