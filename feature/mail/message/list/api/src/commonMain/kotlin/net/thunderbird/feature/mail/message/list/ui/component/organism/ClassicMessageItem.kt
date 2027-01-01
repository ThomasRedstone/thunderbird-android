package net.thunderbird.feature.mail.message.list.ui.component.organism

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import net.thunderbird.components.ui.bolt.atom.icon.Icon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.image.RemoteImage
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.ui.component.atom.FavouriteButtonIcon
import net.thunderbird.feature.mail.message.list.ui.component.config.MessageItemAccountIndicator
import net.thunderbird.feature.mail.message.list.ui.state.Avatar
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi

const val CLASSIC_MESSAGE_ITEM_AVATAR_TEST_TAG = "ClassicMessageItem_Avatar"
const val CLASSIC_MESSAGE_ITEM_ATTACHMENT_TEST_TAG = "ClassicMessageItem_Attachment"
const val CLASSIC_MESSAGE_ITEM_DATE_TEST_TAG = "ClassicMessageItem_Date"
const val CLASSIC_MESSAGE_ITEM_PREVIEW_TEST_TAG = "ClassicMessageItem_Preview"
const val CLASSIC_MESSAGE_ITEM_FIRST_LINE_TEST_TAG = "ClassicMessageItem_FirstLine"

/** The separator Thunderbird puts between the sender (or subject) and the preview on the row's second line. */
const val CLASSIC_MESSAGE_ITEM_PREVIEW_SEPARATOR = " – "

/**
 * The message row of Thunderbird for Android's released builds, ported from `message_list_item.xml` and
 * `MessageViewHolder` (legacy/ui/legacy), which draw the list while `use_compose_for_message_list_items` is off.
 *
 * ```
 * ┌────────┬──────────────────────────────────┬─────────────┐
 * │ avatar │ subject (bold when unread)       │ 📎 date     │
 * │ (disc) │ Sender – preview, up to N lines  │        ☆    │
 * └────────┴──────────────────────────────────┴─────────────┘
 * ```
 *
 * The avatar is a solid disc in the sender's colour with a white initial; read rows draw their text and star in the
 * outline colour; the sender (or the subject, with sender above subject) leads the preview on one line; the
 * attachment clip sits before the date; there is no unread dot.
 */
@Suppress("LongParameterList", "LongMethod")
@Composable
fun ClassicMessageItem(
    state: MessageItemUi,
    preferences: MessageListPreferences,
    accountIndicator: MessageItemAccountIndicator?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onAvatarClick: () -> Unit,
    onFavouriteChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val unread = state.state != MessageItemUi.State.Read
    val colors = ClassicMessageItemDefaults.colors(
        read = !unread,
        selected = state.selected,
        active = state.active,
        colorizeBackgroundWhenRead = preferences.colorizeBackgroundWhenRead,
    )
    val spacing = ClassicMessageItemDefaults.spacing(preferences.density)
    val showAvatar = preferences.showMessageAvatar && (state.senders.avatar != null || state.selected)
    val dividerColor = BoltTheme.colors.outlineVariant
    val keyline = if (showAvatar) START_KEYLINE else HORIZONTAL_PADDING
    val firstLineText = if (preferences.senderAboveSubject) state.senders.displayName else state.subject
    val beforePreview = if (preferences.senderAboveSubject) state.subject else state.senders.displayName
    val bodyLarge = classicTextStyle(BoltTheme.typography.bodyLarge)
    val bodyMedium = classicTextStyle(BoltTheme.typography.bodyMedium)

    Row(
        modifier = modifier
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .background(colors.background)
            .drawBehind {
                val y = size.height - DIVIDER_HEIGHT.toPx() / 2
                drawLine(dividerColor, Offset(keyline.toPx(), y), Offset(size.width, y), DIVIDER_HEIGHT.toPx())
            }
            .padding(vertical = spacing.verticalPadding),
    ) {
        if (showAvatar) {
            Box(Modifier.width(START_KEYLINE).padding(start = HORIZONTAL_PADDING, top = IMAGE_TOP_PADDING)) {
                ClassicAvatar(
                    avatar = state.senders.avatar,
                    color = state.senders.color,
                    selected = state.selected,
                    onClick = onAvatarClick,
                )
            }
        } else {
            Spacer(Modifier.width(HORIZONTAL_PADDING))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (accountIndicator != null) {
                    Box(
                        Modifier
                            .padding(end = 4.dp)
                            .size(width = 3.dp, height = 12.dp)
                            .background(accountIndicator.color, RoundedCornerShape(2.dp)),
                    )
                }
                // the subject and thread count packed at the start, taking all the width the date leaves (the
                // released layout's packed chain), so a long subject is cut only where the date begins
                Row(Modifier.weight(1f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ClassicStatusIcon(state, colors.foreground)
                    BasicText(
                        text = firstLineText,
                        style = bodyLarge.merge(
                            TextStyle(color = colors.foreground, fontWeight = weight(unread)),
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(end = 6.dp)
                            .testTag(CLASSIC_MESSAGE_ITEM_FIRST_LINE_TEST_TAG),
                    )
                    if (state.threadCount > 1) {
                        BasicText(
                            text = state.threadCount.toString(),
                            style = bodyMedium.merge(TextStyle(color = BoltTheme.colors.onSurfaceVariant)),
                            modifier = Modifier.padding(end = 4.dp),
                        )
                    }
                }
                if (state.hasAttachments) {
                    Icon(
                        imageVector = Icons.Outlined.Attachment,
                        tint = colors.foreground,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(ATTACHMENT_ICON_SIZE)
                            .testTag(CLASSIC_MESSAGE_ITEM_ATTACHMENT_TEST_TAG),
                    )
                }
                BasicText(
                    text = state.formattedReceivedAt,
                    style = bodyMedium.merge(TextStyle(color = colors.foreground, fontWeight = weight(unread))),
                    maxLines = 1,
                    modifier = Modifier
                        .padding(end = HORIZONTAL_PADDING)
                        .testTag(CLASSIC_MESSAGE_ITEM_DATE_TEST_TAG),
                )
            }
            Row(modifier = Modifier.padding(top = spacing.textMargin)) {
                val preview = remember(beforePreview, state.excerpt, preferences.excerptLines, unread, colors) {
                    classicPreviewText(
                        beforePreview = beforePreview,
                        excerpt = state.excerpt.takeIf { preferences.excerptLines > 0 }.orEmpty(),
                        unread = unread,
                        previewColor = colors.preview,
                    )
                }
                BasicText(
                    text = preview,
                    style = bodyMedium.merge(
                        TextStyle(
                            color = colors.foreground,
                            lineHeight = bodyMedium.lineHeight * spacing.lineSpacingMultiplier,
                        ),
                    ),
                    maxLines = max(preferences.excerptLines, 1),
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = if (preferences.showFavouriteButton) 0.dp else HORIZONTAL_PADDING)
                        .testTag(CLASSIC_MESSAGE_ITEM_PREVIEW_TEST_TAG),
                )
                if (preferences.showFavouriteButton) {
                    FavouriteButtonIcon(
                        favourite = state.starred,
                        onFavouriteChange = onFavouriteChange,
                        size = STAR_CLICK_AREA,
                        unstarredColor = colors.foreground,
                        modifier = Modifier.height(STAR_HEIGHT),
                    )
                    Spacer(Modifier.width(STAR_END_PADDING))
                }
            }
        }
    }
}

/**
 * [base] laid out as the released row's TextViews lay out their text appearance: every line, the first and last
 * included, takes the full line height. Compose trims the space above the first line and below the last by default,
 * which made the row shorter than Android's and moved the avatar off its place against the text.
 */
internal fun classicTextStyle(base: TextStyle): TextStyle = base.copy(
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/**
 * The second line's text: [beforePreview] (bold when [unread]) then, when there is an excerpt, Thunderbird's
 * separator and the excerpt in [previewColor].
 */
fun classicPreviewText(
    beforePreview: String,
    excerpt: String,
    unread: Boolean,
    previewColor: Color,
): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = weight(unread))) { append(beforePreview) }
    if (excerpt.isNotEmpty()) {
        withStyle(SpanStyle(color = previewColor)) {
            append(CLASSIC_MESSAGE_ITEM_PREVIEW_SEPARATOR)
            append(excerpt)
        }
    }
}

private fun weight(unread: Boolean) = if (unread) FontWeight.Bold else FontWeight.Normal

@Composable
private fun ClassicStatusIcon(state: MessageItemUi, tint: Color) {
    val icon = when {
        state.answered -> Icons.Outlined.Reply
        state.forwarded -> Icons.Outlined.ArrowForward
        else -> return
    }
    Icon(imageVector = icon, tint = tint, modifier = Modifier.padding(end = 2.dp).size(STATUS_ICON_SIZE))
}

@Composable
private fun ClassicAvatar(avatar: Avatar?, color: Color?, selected: Boolean, onClick: () -> Unit) {
    val base = Modifier
        .size(AVATAR_SIZE)
        .clip(CircleShape)
        .combinedClickable(onClick = onClick)
        .testTag(CLASSIC_MESSAGE_ITEM_AVATAR_TEST_TAG)
    if (selected) {
        Box(base.background(BoltTheme.colors.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.Check,
                tint = BoltTheme.colors.onSecondaryContainer,
                modifier = Modifier.padding(4.dp),
            )
        }
        return
    }
    Box(base.background(color ?: BoltTheme.colors.primary), contentAlignment = Alignment.Center) {
        when (avatar) {
            is Avatar.Monogram -> BasicText(
                text = avatar.value,
                style = TextStyle(color = Color.White, fontSize = MONOGRAM_FONT_SIZE),
            )

            is Avatar.Icon -> Icon(imageVector = avatar.imageVector, tint = Color.White)

            is Avatar.Image -> RemoteImage(url = avatar.url, modifier = Modifier.size(AVATAR_SIZE).clip(CircleShape))

            null -> Unit
        }
    }
}

/** The colours `MessageViewHolder` picks for the row's text, preview and background. */
@Immutable
data class ClassicMessageItemColors(
    val foreground: Color,
    val preview: Color,
    val background: Color,
)

/** The paddings of `MessageViewHolder.applyDensityValue` for one density. */
@Immutable
data class ClassicMessageItemSpacing(
    val verticalPadding: Dp,
    val textMargin: Dp,
    val lineSpacingMultiplier: Float,
)

object ClassicMessageItemDefaults {
    /**
     * `MessageViewHolder.selectForegroundColor`, `selectPreviewTextColor` and `selectBackgroundColor` over
     * `MessageViewHolderColors.resolveColors`, with Bolt's roles for the Material attributes it resolves.
     */
    @Composable
    fun colors(
        read: Boolean,
        selected: Boolean,
        active: Boolean,
        colorizeBackgroundWhenRead: Boolean,
    ): ClassicMessageItemColors {
        val c = BoltTheme.colors
        return ClassicMessageItemColors(
            foreground = when {
                selected -> c.onSurfaceVariant
                active -> c.onSecondaryContainer
                read -> c.outline
                else -> c.onSurface
            },
            preview = when {
                selected -> c.onSurfaceVariant
                active -> c.onSecondary
                else -> c.outline
            },
            background = when {
                // Material's colorSurfaceVariant is Bolt's surfaceContainerHighest
                selected -> c.surfaceContainerHighest

                active -> c.secondaryContainer

                colorizeBackgroundWhenRead && read -> c.surfaceContainerHigh

                else -> c.surface
            },
        )
    }

    /** `messageList{Compact,Default,Relaxed}{VerticalPadding,TextViewMargin,LineSpacingMultiplier}`. */
    @Suppress("MagicNumber")
    fun spacing(density: UiDensity): ClassicMessageItemSpacing = when (density) {
        UiDensity.Compact -> ClassicMessageItemSpacing(4.dp, 0.dp, 1.0f)
        UiDensity.Default -> ClassicMessageItemSpacing(12.dp, 2.dp, 1.1f)
        UiDensity.Relaxed -> ClassicMessageItemSpacing(16.dp, 4.dp, 1.2f)
    }
}

// message_list_item.xml and dimensions.xml
private val HORIZONTAL_PADDING = 16.dp
private val START_KEYLINE = 72.dp
private val AVATAR_SIZE = 40.dp
private val IMAGE_TOP_PADDING = 4.dp
private val DIVIDER_HEIGHT = 1.dp
private val STATUS_ICON_SIZE = 18.dp
private val ATTACHMENT_ICON_SIZE = 20.dp
private val STAR_CLICK_AREA = 48.dp
private val STAR_HEIGHT = 32.dp
private val STAR_END_PADDING = 4.dp

// ContactLetterBitmapCreator draws the initial at 0.65 of the 40 dp picture
private val MONOGRAM_FONT_SIZE = 26.sp
