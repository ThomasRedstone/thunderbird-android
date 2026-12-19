@file:Suppress("MatchingDeclarationName")

package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.UUID
import net.thunderbird.app.ubuntutouch.MaliitKeyboard
import net.thunderbird.app.ubuntutouch.MaliitTextEdit
import net.thunderbird.app.ubuntutouch.StoredIdentity
import net.thunderbird.app.ubuntutouch.UtIdentityStore
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.app.ubuntutouch.applyMaliitEdit
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_back
import net.thunderbird.app.ubuntutouch.resources.ut_action_cancel
import net.thunderbird.app.ubuntutouch.resources.ut_identity_edit
import net.thunderbird.app.ubuntutouch.resources.ut_identity_new
import net.thunderbird.app.ubuntutouch.resources.ut_identity_save
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.core.android.account.Identity
import net.thunderbird.feature.mail.message.composer.response.IdentityInputError
import net.thunderbird.feature.mail.message.composer.response.IdentityList
import net.thunderbird.feature.mail.message.composer.ui.IdentityEditForm
import net.thunderbird.feature.mail.message.composer.ui.IdentityForm
import net.thunderbird.feature.mail.message.composer.ui.IdentityFormField
import net.thunderbird.feature.mail.message.composer.ui.IdentityListContent
import org.jetbrains.compose.resources.stringResource

/**
 * State of Thunderbird's "Manage identities" and "Edit identity" screens for one account. The list operations are
 * the shared [IdentityList] ones; this only keeps the open editor and saves each change to the [UtIdentityStore].
 */
internal class IdentitySettingsModel(private val store: UtIdentityStore, private val account: UtMailAccount) {
    var identities: List<StoredIdentity> by mutableStateOf(store.list(account))
        private set

    /** The index being edited; equal to the list size for a new identity; `null` while the list shows. */
    var editing: Int? by mutableStateOf(null)
        private set
    var form: IdentityForm by mutableStateOf(IdentityForm())
        private set
    var error: IdentityInputError? by mutableStateOf(null)
        private set
    var focused: IdentityFormField? by mutableStateOf(null)

    fun edit(index: Int) {
        val stored = identities.getOrNull(index) ?: return
        form = IdentityForm.of(stored.identity)
        error = null
        editing = index
    }

    fun add() {
        form = IdentityForm()
        error = null
        editing = identities.size
    }

    fun change(next: IdentityForm) {
        form = next
        error = null
    }

    fun keyboard(edit: MaliitTextEdit) {
        val field = focused ?: return
        val input = if (edit == MaliitTextEdit.Enter && field == IdentityFormField.SIGNATURE) {
            MaliitTextEdit.Commit("\n")
        } else {
            edit
        }
        if (input == MaliitTextEdit.Enter) return
        change(form.with(field, applyMaliitEdit(form[field], input)))
    }

    /** Saves the open editor, or keeps it open with [error] set when Thunderbird would refuse the values. */
    fun save(): Boolean {
        val index = editing
        val problem = form.error()
        if (index == null || problem != null) {
            if (index != null) error = problem
            return false
        }
        val old = identities.getOrNull(index)
        val saved =
            StoredIdentity(old?.id ?: UUID.randomUUID().toString(), form.toIdentity(old?.identity ?: Identity()))
        persist(IdentityList.save(identities, index, saved))
        editing = null
        return true
    }

    fun cancel() {
        editing = null
        error = null
    }

    fun makeDefault(index: Int) = persist(IdentityList.makeDefault(identities, index))

    fun moveUp(index: Int) = persist(IdentityList.moveUp(identities, index))

    fun moveDown(index: Int) = persist(IdentityList.moveDown(identities, index))

    fun remove(index: Int) = persist(IdentityList.remove(identities, index))

    private fun persist(next: List<StoredIdentity>) {
        if (next == identities) return
        store.save(account, next)
        identities = next
    }
}

@Composable
internal fun IdentitySettingsScreen(
    store: UtIdentityStore,
    account: UtMailAccount,
    keyboard: MaliitKeyboard?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = remember(account.id) { IdentitySettingsModel(store, account) }
    DisposableEffect(keyboard) { onDispose { keyboard?.focus(false) } }
    LaunchedEffect(keyboard) {
        keyboard?.events?.collect { edit -> if (keyboard.focused) model.keyboard(edit) }
    }
    Column(
        modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (model.editing == null) {
            TextTitleLarge("Identities · ${account.displayName}")
            ButtonText(stringResource(Res.string.ut_action_back), onBack)
            IdentityListContent(
                model.identities.map { it.identity },
                onEdit = model::edit,
                onAdd = model::add,
                onMakeDefault = model::makeDefault,
                onMoveUp = model::moveUp,
                onMoveDown = model::moveDown,
                onRemove = model::remove,
            )
        } else {
            TextTitleLarge(
                stringResource(
                    if (model.editing ==
                        model.identities.size
                    ) {
                        Res.string.ut_identity_new
                    } else {
                        Res.string.ut_identity_edit
                    },
                ),
            )
            IdentityEditForm(
                model.form,
                model::change,
                onFocus = { field, hasFocus ->
                    if (hasFocus) {
                        model.focused = field
                    } else if (model.focused == field) {
                        model.focused = null
                    }
                    keyboard?.focus(hasFocus)
                },
                error = model.error,
            )
            ButtonText(stringResource(Res.string.ut_identity_save), {
                keyboard?.focus(false)
                model.save()
            })
            ButtonText(stringResource(Res.string.ut_action_cancel), {
                keyboard?.focus(false)
                model.cancel()
            })
        }
    }
}
