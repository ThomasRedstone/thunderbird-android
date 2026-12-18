package com.fsck.k9.backend

import net.thunderbird.backend.api.BackendFactory
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * Provides [BackendManager], also as the [PushBackendProvider] the push controllers ask for. The host must provide
 * `Map<String, BackendFactory>` under the qualifier `named("backendFactories")`, keyed by incoming server type.
 */
val syncBackendDiModule = module {
    single {
        BackendManager(
            backendFactories = get<Map<String, BackendFactory>>(named("backendFactories")),
            accountManager = get(),
        )
    } bind PushBackendProvider::class
}
