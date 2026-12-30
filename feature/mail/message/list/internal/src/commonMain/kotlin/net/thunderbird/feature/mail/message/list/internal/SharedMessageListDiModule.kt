package net.thunderbird.feature.mail.message.list.internal

import kotlin.time.Clock
import net.thunderbird.feature.mail.message.list.LocalMessageUidPrefixProvider
import net.thunderbird.feature.mail.message.list.domain.DomainContract
import net.thunderbird.feature.mail.message.list.internal.domain.usecase.GetAccountFolders
import net.thunderbird.feature.mail.message.list.internal.domain.usecase.GetMessageListPreferences
import net.thunderbird.feature.mail.message.list.internal.ui.MessageListScreenRenderer
import net.thunderbird.feature.mail.message.list.internal.ui.state.machine.MessageListStateMachineFactory
import net.thunderbird.feature.mail.message.list.internal.ui.state.sideeffect.messageListSideEffectsDiModule
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.component.MessageListScrollPolicy
import org.koin.dsl.module

/** Canonical message-list state and data orchestration; platform hosts supply the external contracts. */
val sharedMessageListDiModule = module {
    includes(messageListSideEffectsDiModule)
    factory<DomainContract.UseCase.GetAccountFolders> { GetAccountFolders(remoteFolderQueryRepository = get()) }
    factory<DomainContract.UseCase.GetMessageListPreferences> {
        GetMessageListPreferences(displayPreferenceManager = get(), interactionPreferenceManager = get())
    }
    factory {
        MessageListStateMachineFactory(logger = get(), clock = get(), debuggingSettingsPreferenceManager = get())
    }
    factory<MessageListContract.StateMachineFactory> {
        MessageListStateMachineFactory(logger = get(), clock = Clock.System, debuggingSettingsPreferenceManager = null)
    }
    factory<MessageListContract.MessageListScreenRenderer> {
        MessageListScreenRenderer(scrollPolicy = getOrNull() ?: MessageListScrollPolicy())
    }
    single<LocalMessageUidPrefixProvider> { DefaultLocalMessageUidPrefixProvider() }
}
