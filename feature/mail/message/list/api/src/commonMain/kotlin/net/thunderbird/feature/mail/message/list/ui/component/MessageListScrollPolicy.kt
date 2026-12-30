package net.thunderbird.feature.mail.message.list.ui.component

/**
 * How a host wants the message list to scroll. A host that adds mail to the list on screen without the user asking
 * sets [followNewMessagesAtTop]; without it the list keeps Compose's anchoring on the first visible row.
 */
class MessageListScrollPolicy(val followNewMessagesAtTop: Boolean = false)
