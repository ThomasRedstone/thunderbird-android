package app.k9mail.feature.account.setup.ui.autodiscovery.view

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness

class AutoDiscoveryResultViewTest : ComposeUiTestHarness() {
    @Test
    fun `without settings the header is a button that opens manual configuration`() = runComposeTest {
        var editClicks = 0
        setContent {
            ThunderbirdBoltTheme {
                AutoDiscoveryResultView(settings = null, onEditConfigurationClick = { editClicks++ })
            }
        }

        val header = onNodeWithText("Configure manually", substring = true)
        header.assert(hasClickAction())
        header.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        header.performClick()

        assertThat(editClicks).isEqualTo(1)
    }
}
