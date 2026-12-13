package net.thunderbird.feature.mail.message.reader.api.domain

import kotlin.math.roundToInt

enum class ReaderSizeUnit(val suffix: String) {
    BYTES("B"),
    KILOBYTES("kB"),
    MEGABYTES("MB"),
    GIGABYTES("GB"),
}

/** A byte count scaled to a unit; [value] is the plain byte count for [ReaderSizeUnit.BYTES]. */
data class ReaderSize(val unit: ReaderSizeUnit, val value: Float)

private const val KILO = 1000L
private const val MEGA = 1_000_000L
private const val KILO_ROUNDS_UP = 999_950L
private const val MEGA_ROUNDS_UP = 999_950_000L
private const val ONE_THOUSAND = 1000f
private const val TENTHS = 10

/** Thunderbird's size thresholds (decimal units, rounding at 999.95), moved from the Android `SizeFormatter`. */
fun readerSize(size: Long): ReaderSize = when {
    size >= MEGA_ROUNDS_UP -> ReaderSize(ReaderSizeUnit.GIGABYTES, (size / MEGA).toFloat() / ONE_THOUSAND)
    size >= KILO_ROUNDS_UP -> ReaderSize(ReaderSizeUnit.MEGABYTES, (size / KILO).toFloat() / ONE_THOUSAND)
    size >= KILO -> ReaderSize(ReaderSizeUnit.KILOBYTES, size.toFloat() / ONE_THOUSAND)
    else -> ReaderSize(ReaderSizeUnit.BYTES, size.toFloat())
}

/** Size as English text such as "1.5 MB", for hosts without Android's localized size strings. */
fun formatReaderSize(size: Long): String {
    val scaled = readerSize(size)
    if (scaled.unit == ReaderSizeUnit.BYTES) return "$size B"
    val tenths = (scaled.value * TENTHS).roundToInt()
    return "${tenths / TENTHS}.${tenths % TENTHS} ${scaled.unit.suffix}"
}
