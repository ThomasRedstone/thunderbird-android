package com.fsck.k9.message.quote

import com.fsck.k9.CoreResourceProvider
import net.thunderbird.feature.mail.message.composer.response.HtmlQuoteCreator
import net.thunderbird.feature.mail.message.composer.response.QuoteDateFormatter
import net.thunderbird.feature.mail.message.composer.response.QuoteResources
import net.thunderbird.feature.mail.message.composer.response.TextQuoteCreator
import org.koin.dsl.module

internal val quoteDiModule = module {
    factory { QuoteDateFormatter(generalSettingsManager = get()) }
    factory<QuoteResources> { get<CoreResourceProvider>() }
    factory { TextQuoteCreator(get(), get()) }
    factory { HtmlQuoteCreator(get(), get(), get()) }
}
