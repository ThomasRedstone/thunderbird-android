package net.thunderbird.core.android.account

@CommonParcelize
data class Identity(
    val description: String? = null,
    val name: String? = null,
    val email: String? = null,
    val signature: String? = null,
    val signatureUse: Boolean = false,
    val signatureIsHtml: Boolean = false,
    val replyTo: String? = null,
) : CommonParcelable {

    val isHtmlSignaturePresent get() = signatureIsHtml && signatureUse && !signature.isNullOrEmpty()

    // TODO remove when callers are converted to Kotlin
    fun withName(name: String?) = copy(name = name)
    fun withSignature(signature: String?) = copy(signature = signature)
    fun withSignatureUse(signatureUse: Boolean) = copy(signatureUse = signatureUse)
    fun withSignatureIsHtml(signatureIsHtml: Boolean) = copy(signatureIsHtml = signatureIsHtml)
    fun withEmail(email: String?) = copy(email = email)
}
