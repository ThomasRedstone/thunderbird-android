package com.fsck.k9.message.quote

import net.thunderbird.feature.mail.message.composer.response.QuoteDateFormatter
import net.thunderbird.feature.mail.message.composer.response.TextQuoteCreator
import org.koin.dsl.module

internal val quoteDiModule = module {
    factory { QuoteDateFormatter(generalSettingsManager = get()) }
    factory { TextQuoteCreator(get(), get()) }
}
