package net.thunderbird.feature.mail.message.reader.api.domain

import androidx.compose.ui.graphics.vector.ImageVector
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import org.jetbrains.compose.resources.StringResource
import tfa.feature.mail.message.reader.api.generated.resources.Res
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_forward
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_next
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_previous
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_reply
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_reply_all
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_star
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_unstar

/**
 * Actions the reader's action sheet can offer. [Star] and [Unstar] are one flag toggle: a host offers the one that
 * applies to the message's current state.
 */
enum class MessageReaderAction(val label: StringResource, val icon: ImageVector) {
    Reply(label = Res.string.reader_action_reply, Icons.Outlined.Reply),
    ReplyAll(label = Res.string.reader_action_reply_all, Icons.Outlined.ReplyAll),
    Forward(label = Res.string.reader_action_forward, Icons.Outlined.ArrowForward),
    Star(label = Res.string.reader_action_star, Icons.Outlined.Star),
    Unstar(label = Res.string.reader_action_unstar, Icons.Filled.Star),
    Previous(label = Res.string.reader_action_previous, Icons.Outlined.ArrowBack),
    Next(label = Res.string.reader_action_next, Icons.Outlined.ArrowForward),
}
