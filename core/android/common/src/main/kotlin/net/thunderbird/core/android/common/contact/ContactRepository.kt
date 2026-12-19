package net.thunderbird.core.android.common.contact

import android.net.Uri
import net.thunderbird.core.common.cache.Cache
import net.thunderbird.core.common.contact.ContactIdentity
import net.thunderbird.core.common.contact.ContactLookup
import net.thunderbird.core.common.mail.EmailAddress
import net.thunderbird.core.common.mail.toEmailAddressOrNull

interface ContactRepository : ContactLookup {

    fun getContactFor(emailAddress: EmailAddress): Contact?

    fun hasContactFor(emailAddress: EmailAddress): Boolean

    fun hasAnyContactFor(emailAddresses: List<EmailAddress>): Boolean

    fun getPhotoUri(emailAddress: String): Uri?

    /** The platform-neutral view of [getContactFor], so shared code can read contacts without Android types. */
    override fun contactFor(emailAddress: String): ContactIdentity? =
        emailAddress.toEmailAddressOrNull()?.let { getContactFor(it) }
            ?.let { ContactIdentity(name = it.name, photoUrl = it.photoUri?.toString()) }
}

interface CachingRepository {
    fun clearCache()
}

internal class CachingContactRepository(
    private val cache: Cache<EmailAddress, Contact?>,
    private val dataSource: ContactDataSource,
) : ContactRepository, CachingRepository {

    override fun getContactFor(emailAddress: EmailAddress): Contact? {
        if (cache.hasKey(emailAddress)) {
            return cache[emailAddress]
        }

        return dataSource.getContactFor(emailAddress).also {
            cache[emailAddress] = it
        }
    }

    override fun hasContactFor(emailAddress: EmailAddress): Boolean {
        if (cache.hasKey(emailAddress)) {
            return cache[emailAddress] != null
        }

        return dataSource.hasContactFor(emailAddress)
    }

    override fun hasAnyContactFor(emailAddresses: List<EmailAddress>): Boolean =
        emailAddresses.any { emailAddress -> hasContactFor(emailAddress) }

    override fun getPhotoUri(emailAddress: String): Uri? {
        return emailAddress.toEmailAddressOrNull()?.let { emailAddress ->
            getContactFor(emailAddress)?.photoUri
        }
    }

    override fun clearCache() {
        cache.clear()
    }
}
