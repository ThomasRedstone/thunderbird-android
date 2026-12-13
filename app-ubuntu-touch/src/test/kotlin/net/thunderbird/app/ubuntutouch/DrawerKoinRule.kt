package net.thunderbird.app.ubuntutouch

import net.thunderbird.components.core.logging.Logger
import net.thunderbird.feature.navigation.drawer.dropdown.featureNavigationDrawerDropdownDiModule
import org.junit.rules.ExternalResource
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.Module
import org.koin.dsl.module

/** Starts the Koin graph Thunderbird's drawer needs, for UI tests that render the mailbox screen. */
class DrawerKoinRule(private vararg val extra: Module) : ExternalResource() {
    override fun before() {
        startKoin {
            modules(
                module { single<Logger> { silentEngineLogger } },
                utDrawerModule,
                featureNavigationDrawerDropdownDiModule,
                *extra,
            )
        }
    }

    override fun after() {
        stopKoin()
    }
}
