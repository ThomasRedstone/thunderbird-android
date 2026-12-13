package net.thunderbird.core.android.account

/**
 * `android.os.Parcelable` on Android and a plain marker elsewhere, so [Identity] can still be put in a Bundle.
 */
expect interface CommonParcelable

/**
 * `kotlinx.parcelize.Parcelize` on Android; has no effect elsewhere.
 */
@OptIn(ExperimentalMultiplatform::class)
@OptionalExpectation
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
expect annotation class CommonParcelize()
