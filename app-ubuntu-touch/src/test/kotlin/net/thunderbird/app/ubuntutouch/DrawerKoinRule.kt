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
        val graph = listOf(
            module { single<Logger> { silentEngineLogger } },
            utDrawerDiModule,
            featureNavigationDrawerDropdownDiModule,
        )
        startKoin { modules(graph + extra) }
    }

    override fun after() {
        stopKoin()
    }
}
