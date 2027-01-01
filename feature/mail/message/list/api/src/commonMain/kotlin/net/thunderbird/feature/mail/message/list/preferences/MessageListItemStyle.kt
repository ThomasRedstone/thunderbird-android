package net.thunderbird.feature.mail.message.list.preferences

/**
 * Which row layout the shared message list draws.
 *
 * Thunderbird for Android's released builds still draw the list with the View-based `MessageViewHolder`
 * (`message_list_item.xml`): `use_compose_for_message_list_items` and `enable_message_list_new_state` are off by
 * default in `config/featureflag/thunderbird_mobile_featureflag.catalog.json`. A host that should look like the
 * released app, but renders the list with the shared Compose screen, asks for [Classic].
 */
enum class MessageListItemStyle {
    /** The new message item design: `NewMessageItem`, `UnreadMessageItem` and `ReadMessageItem`. */
    Default,

    /** The released app's row, ported from `message_list_item.xml` and `MessageViewHolder`: `ClassicMessageItem`. */
    Classic,
}
