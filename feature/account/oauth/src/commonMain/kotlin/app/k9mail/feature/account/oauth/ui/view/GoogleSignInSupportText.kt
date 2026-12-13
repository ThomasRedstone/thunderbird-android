package app.k9mail.feature.account.oauth.ui.view

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import app.k9mail.feature.account.oauth.resources.Res
import app.k9mail.feature.account.oauth.resources.account_oauth_google_sign_in_support_text
import app.k9mail.feature.account.oauth.resources.account_oauth_google_sign_in_support_text_link_text
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val GOOGLE_OAUTH_SUPPORT_PAGE = "https://support.thunderbird.net/kb/gmail-thunderbird-android"

@Composable
internal fun GoogleSignInSupportText() {
    val extraText = annotatedStringResource(
        id = Res.string.account_oauth_google_sign_in_support_text,
        argument = buildAnnotatedString {
            withStyle(
                style = SpanStyle(
                    color = BoltTheme.colors.primary,
                    textDecoration = TextDecoration.Underline,
                ),
            ) {
                withLink(LinkAnnotation.Url(GOOGLE_OAUTH_SUPPORT_PAGE)) {
                    append(stringResource(Res.string.account_oauth_google_sign_in_support_text_link_text))
                }
            }
        },
    )

    TextBodySmall(
        text = extraText,
        textAlign = TextAlign.Center,
    )
}

private const val PLACE_HOLDER = "{placeHolder}"

/**
 * Same behaviour as `app.k9mail.core.ui.compose.common.resources.annotatedStringResource`, but for Compose
 * Multiplatform [StringResource]s. Local copy until `:core:ui:compose:common` is multiplatform; then it can be
 * replaced by that function.
 */
@Composable
private fun annotatedStringResource(id: StringResource, argument: AnnotatedString): AnnotatedString {
    val stringWithPlaceHolder = stringResource(id)
    return buildAnnotatedString {
        // In Android Studio previews loading string resources with formatting is not working
        if (LocalInspectionMode.current) {
            append(stringWithPlaceHolder)
            return@buildAnnotatedString
        }

        val placeHolderStartIndex = stringWithPlaceHolder.indexOf(PLACE_HOLDER)
        require(placeHolderStartIndex != -1)

        append(text = stringWithPlaceHolder, start = 0, end = placeHolderStartIndex)
        append(argument)
        append(
            text = stringWithPlaceHolder,
            start = placeHolderStartIndex + PLACE_HOLDER.length,
            end = stringWithPlaceHolder.length,
        )
    }
}
