package com.fsck.k9.ui.helper

import android.content.res.Resources
import com.fsck.k9.ui.R
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderSizeUnit
import net.thunderbird.feature.mail.message.reader.api.domain.readerSize

class SizeFormatter(private val resources: Resources) {
    fun formatSize(size: Long): String {
        val scaled = readerSize(size)
        return when (scaled.unit) {
            ReaderSizeUnit.GIGABYTES -> resources.getString(R.string.size_format_gigabytes, scaled.value)
            ReaderSizeUnit.MEGABYTES -> resources.getString(R.string.size_format_megabytes, scaled.value)
            ReaderSizeUnit.KILOBYTES -> resources.getString(R.string.size_format_kilobytes, scaled.value)
            ReaderSizeUnit.BYTES -> resources.getString(R.string.size_format_bytes, size)
        }
    }
}
