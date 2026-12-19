@file:Suppress("UnstableCollections", "ModifierMissing")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.core.android.account.Identity
import net.thunderbird.feature.mail.message.composer.response.IdentityInputError
import net.thunderbird.feature.mail.message.composer.response.IdentityInputValidator
import net.thunderbird.feature.mail.message.composer.ui.resources.Res
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_add
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_description
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_email
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_invalid_email
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_invalid_reply_to
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_make_default
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_move_down
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_move_up
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_name
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_reply_to
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_identity_signature
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_remove
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

public enum class IdentityFormField { DESCRIPTION, NAME, EMAIL, REPLY_TO, SIGNATURE }

/**
 * The fields of Thunderbird's `EditIdentity` screen as editable text. A platform keeps one of these and feeds it
 * keyboard edits; [toIdentity] turns it back into the account's [Identity].
 */
public data class IdentityForm(
    val description: TextFieldValue = TextFieldValue(),
    val name: TextFieldValue = TextFieldValue(),
    val email: TextFieldValue = TextFieldValue(),
    val replyTo: TextFieldValue = TextFieldValue(),
    val signature: TextFieldValue = TextFieldValue(),
    val signatureUse: Boolean = false,
) {
    override fun toString(): String = "IdentityForm(redacted)"

    public operator fun get(field: IdentityFormField): TextFieldValue = when (field) {
        IdentityFormField.DESCRIPTION -> description
        IdentityFormField.NAME -> name
        IdentityFormField.EMAIL -> email
        IdentityFormField.REPLY_TO -> replyTo
        IdentityFormField.SIGNATURE -> signature
    }

    public fun with(field: IdentityFormField, value: TextFieldValue): IdentityForm = when (field) {
        IdentityFormField.DESCRIPTION -> copy(description = value)
        IdentityFormField.NAME -> copy(name = value)
        IdentityFormField.EMAIL -> copy(email = value)
        IdentityFormField.REPLY_TO -> copy(replyTo = value)
        IdentityFormField.SIGNATURE -> copy(signature = value)
    }

    public fun error(validator: IdentityInputValidator = IdentityInputValidator()): IdentityInputError? =
        validator.validate(email.text, replyTo.text)

    /** Blank optional fields become `null`, as `EditIdentity.saveIdentity`. */
    public fun toIdentity(base: Identity = Identity()): Identity = base.copy(
        description = description.text.trim().ifEmpty { null },
        name = name.text.trim().ifEmpty { null },
        email = email.text.trim(),
        replyTo = replyTo.text.trim().ifEmpty { null },
        signature = signature.text.ifBlank { null },
        signatureUse = signatureUse,
    )

    public companion object {
        public fun of(identity: Identity): IdentityForm = IdentityForm(
            description = TextFieldValue(identity.description.orEmpty()),
            name = TextFieldValue(identity.name.orEmpty()),
            email = TextFieldValue(identity.email.orEmpty()),
            replyTo = TextFieldValue(identity.replyTo.orEmpty()),
            signature = TextFieldValue(identity.signature.orEmpty()),
            signatureUse = identity.signatureUse,
        )
    }
}

/** Thunderbird's `EditIdentity` form: description, name, address, Reply-To, and a plain-text signature. */
@Composable
public fun IdentityEditForm(
    form: IdentityForm,
    onChange: (IdentityForm) -> Unit,
    onFocus: (IdentityFormField, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    error: IdentityInputError? = null,
    enabled: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IdentityTextField(
            form,
            IdentityFormField.DESCRIPTION,
            stringResource(Res.string.composer_identity_description),
            onChange,
            onFocus,
            enabled,
        )
        IdentityTextField(
            form,
            IdentityFormField.NAME,
            stringResource(Res.string.composer_identity_name),
            onChange,
            onFocus,
            enabled,
        )
        IdentityTextField(
            form,
            IdentityFormField.EMAIL,
            stringResource(Res.string.composer_identity_email),
            onChange,
            onFocus,
            enabled,
            error == IdentityInputError.INVALID_EMAIL,
        )
        IdentityErrorText(error == IdentityInputError.INVALID_EMAIL, Res.string.composer_identity_invalid_email)
        IdentityTextField(
            form,
            IdentityFormField.REPLY_TO,
            stringResource(Res.string.composer_identity_reply_to),
            onChange,
            onFocus,
            enabled,
            error == IdentityInputError.INVALID_REPLY_TO,
        )
        IdentityErrorText(error == IdentityInputError.INVALID_REPLY_TO, Res.string.composer_identity_invalid_reply_to)
        ButtonText("Use signature: ${if (form.signatureUse) "on" else "off"}", {
            onChange(form.copy(signatureUse = !form.signatureUse))
        }, enabled = enabled)
        if (form.signatureUse) {
            IdentityTextField(
                form,
                IdentityFormField.SIGNATURE,
                stringResource(Res.string.composer_identity_signature),
                onChange,
                onFocus,
                enabled,
            )
        }
    }
}

@Composable
private fun IdentityErrorText(shown: Boolean, message: StringResource) {
    if (shown) TextBodyLarge(stringResource(message))
}

@Composable
private fun IdentityTextField(
    form: IdentityForm,
    field: IdentityFormField,
    label: String,
    onChange: (IdentityForm) -> Unit,
    onFocus: (IdentityFormField, Boolean) -> Unit,
    enabled: Boolean,
    hasError: Boolean = false,
) {
    TextFieldOutlined(
        form[field],
        { onChange(form.with(field, it)) },
        Modifier.fillMaxWidth().onFocusChanged { onFocus(field, it.isFocused) },
        label = label,
        isSingleLine = field != IdentityFormField.SIGNATURE,
        isEnabled = enabled,
        hasError = hasError,
    )
}

/** The identity as one line: `Name <address>` plus its description, and "default" for the first. */
public fun Identity.listLabel(index: Int): String {
    val head = name?.takeIf { it.isNotBlank() }?.let { "$it <$email>" } ?: email.orEmpty()
    val note = description?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
    return head + note + if (index == 0) " · default" else ""
}

/** Thunderbird's `ManageIdentities`: tap an identity to edit it; move, make default or remove from its row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
public fun IdentityListContent(
    identities: List<Identity>,
    onEdit: (Int) -> Unit,
    onAdd: () -> Unit,
    onMakeDefault: (Int) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        identities.forEachIndexed { index, identity ->
            ButtonText(identity.listLabel(index), { onEdit(index) }, enabled = enabled)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (index >
                    0
                ) {
                    ButtonText(stringResource(Res.string.composer_identity_make_default), {
                        onMakeDefault(index)
                    }, enabled = enabled)
                }
                if (index >
                    0
                ) {
                    ButtonText(stringResource(Res.string.composer_identity_move_up), {
                        onMoveUp(index)
                    }, enabled = enabled)
                }
                if (index <
                    identities.lastIndex
                ) {
                    ButtonText(stringResource(Res.string.composer_identity_move_down), {
                        onMoveDown(index)
                    }, enabled = enabled)
                }
                if (identities.size >
                    1
                ) {
                    ButtonText(stringResource(Res.string.composer_remove), { onRemove(index) }, enabled = enabled)
                }
            }
        }
        ButtonText(stringResource(Res.string.composer_identity_add), onAdd, enabled = enabled)
    }
}
