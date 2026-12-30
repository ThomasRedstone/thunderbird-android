package net.thunderbird.app.ubuntutouch

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import net.thunderbird.core.android.account.LegacyAccount

/*
 * Test mode: an instance that can be pointed at a test mail server without any chance of reaching the real accounts.
 *
 *   MAIL_TEST_MODE=1                       switches it on (unset, empty or 0 is off; anything else is an error)
 *   MAIL_TEST_ALLOWED_HOSTS=host[,host]    the only hosts the app may connect to (names or IPv4 literals)
 *   XDG_DATA_HOME=<scratch directory>      required: test mode refuses to run on the real data directory
 *   MAIL_TEST_CHECK_INTERVAL_SECONDS=n     optional: foreground mail checks every n seconds, not every interval
 *
 * In test mode the app never builds the SignOn or SecretService credential stores (passwords go to plain files under
 * the instance's own data directory), refuses IMAP/SMTP/POP3 sockets and OAuth token requests to any other host,
 * offers no automatic server discovery, no formatted-message viewer (its helper process loads remote pictures
 * itself) and no push registration.
 */
internal const val TEST_MODE_VARIABLE = "MAIL_TEST_MODE"
internal const val TEST_ALLOWED_HOSTS_VARIABLE = "MAIL_TEST_ALLOWED_HOSTS"
internal const val TEST_CHECK_INTERVAL_VARIABLE = "MAIL_TEST_CHECK_INTERVAL_SECONDS"
internal const val TEST_MODE_REFUSED_EXIT_CODE = 2
private const val TEST_CREDENTIALS_DIRECTORY = "test-credentials"

/** Test mode is switched on but cannot be entered safely; the app must not start. */
internal class TestModeException(message: String) : IllegalStateException(message)

internal class HostNotAllowedException(host: String) :
    IOException("Test mode: connection to \"$host\" refused, it is not listed in $TEST_ALLOWED_HOSTS_VARIABLE")

/** Decides whether the app may open a connection to a host. */
internal fun interface HostPolicy {
    @Throws(HostNotAllowedException::class)
    fun require(host: String)
}

internal object UnrestrictedHosts : HostPolicy {
    override fun require(host: String) = Unit
}

/** The policy shared by every connection the app opens. Set once, before any of them exists. */
internal object ActiveHostPolicy {
    @Volatile
    var current: HostPolicy = UnrestrictedHosts
        private set

    fun install(policy: HostPolicy) {
        current = policy
    }
}

internal class TestMode(allowedHosts: Set<String>) : HostPolicy {
    val allowedHosts: Set<String> = allowedHosts.map(::normalizeHost).toSet()

    override fun require(host: String) {
        if (normalizeHost(host) !in allowedHosts) throw HostNotAllowedException(host)
    }

    fun startupLine(): String =
        "Test mode ON: credential stores replaced by files, connections allowed only to " +
            (allowedHosts.sorted().joinToString(", ").ifEmpty { "(no host)" })
}

private fun normalizeHost(host: String): String = host.trim().trimEnd('.').lowercase()

/**
 * Reads the test-mode switches. Returns null when test mode is off. Throws [TestModeException] when it is on but the
 * switches are unusable or the data directory is (or overlaps) the real app's, which must never be opened by a test.
 */
internal fun testModeFromEnvironment(
    environment: Map<String, String> = System.getenv(),
    userHome: Path = Path.of(System.getProperty("user.home")),
): TestMode? {
    when (val switch = environment[TEST_MODE_VARIABLE].orEmpty()) {
        "", "0" -> return null
        "1" -> Unit
        else -> refuse("$TEST_MODE_VARIABLE must be 1 or unset, not \"$switch\"")
    }
    val hosts = environment[TEST_ALLOWED_HOSTS_VARIABLE].orEmpty().split(',').map {
        it.trim()
    }.filter { it.isNotEmpty() }
    hosts.firstOrNull { !HOST_PATTERN.matches(it) }?.let {
        refuse("$TEST_ALLOWED_HOSTS_VARIABLE: \"$it\" is not a plain host")
    }
    val data = canonical(mailDataDirectory(environment, userHome))
    val real = listOfNotNull(userHome, environment["HOME"]?.takeIf { it.isNotBlank() }?.let(Path::of))
        .filter { it.isAbsolute }
        .map { canonical(it.resolve(".local").resolve("share").resolve(APP_DATA_DIRECTORY)) }
    if (real.any { data.startsWith(it) || it.startsWith(data) }) {
        refuse(
            "Test mode refuses to run on the real data directory $data; set XDG_DATA_HOME to a scratch directory",
        )
    }
    return TestMode(hosts.toSet())
}

private fun refuse(reason: String): Nothing = throw TestModeException(reason)

private val HOST_PATTERN = Regex("[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?")

/** The path with symlinks resolved as far as it exists, so a link or `..` cannot hide the real directory. */
private fun canonical(path: Path): Path {
    val absolute = path.toAbsolutePath().normalize()
    var existing: Path? = absolute
    while (existing != null && !Files.exists(existing)) existing = existing.parent
    return if (existing == null) absolute else existing.toRealPath().resolve(existing.relativize(absolute)).normalize()
}

/** Entry point for `main`: parses, installs the host policy and logs the one start-up line. */
internal fun startTestMode(
    environment: Map<String, String> = System.getenv(),
    userHome: Path = Path.of(System.getProperty("user.home")),
    log: (String) -> Unit = System.err::println,
): TestMode? = testModeFromEnvironment(environment, userHome)?.also {
    ActiveHostPolicy.install(it)
    log(it.startupLine())
}

/** The real store is only asked for outside test mode, so in test mode it is never constructed. */
internal fun credentialStoreFor(
    testMode: TestMode?,
    dataDirectory: Path,
    real: () -> CredentialStore,
): CredentialStore =
    if (testMode != null) FileCredentialStore(dataDirectory.resolve(TEST_CREDENTIALS_DIRECTORY)) else real()

/** Test-only: one owner-only file per key. Not protected storage; for fake accounts on throwaway data. */
internal class FileCredentialStore(private val directory: Path) : CredentialStore {
    override fun read(key: String): ByteArray? = try {
        Files.readAllBytes(fileFor(key))
    } catch (_: java.nio.file.NoSuchFileException) {
        null
    }

    override fun write(key: String, value: ByteArray) {
        val target = fileFor(key)
        Files.createDirectories(
            directory,
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")),
        )
        val temporary = Files.createTempFile(directory, "write-", ".tmp", OWNER_ONLY)
        Files.write(temporary, value)
        Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    override fun delete(key: String) {
        Files.deleteIfExists(fileFor(key))
    }

    private fun fileFor(key: String): Path {
        require(key.isNotBlank())
        val name = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return directory.resolve(name)
    }

    private companion object {
        val OWNER_ONLY = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
    }
}

/** A plain socket that checks the address at connect time, the one moment a host is known to an unconnected socket. */
internal class GuardedSocket(private val hosts: HostPolicy) : Socket() {
    override fun connect(endpoint: SocketAddress) = connect(endpoint, 0)

    override fun connect(endpoint: SocketAddress, timeout: Int) {
        hosts.requireAddress(endpoint)
        super.connect(endpoint, timeout)
    }
}

/** An address is allowed by its host name as given or by its IP; anything but an inet address is refused. */
internal fun HostPolicy.requireAddress(endpoint: SocketAddress) {
    if (endpoint !is InetSocketAddress) throw HostNotAllowedException(endpoint.toString())
    try {
        require(endpoint.hostString)
    } catch (refused: HostNotAllowedException) {
        val address = endpoint.address?.hostAddress ?: throw refused
        require(address)
    }
}

/**
 * How long an account waits between foreground checks: its own interval. In test mode only, an account that checks at
 * all does so every [TEST_CHECK_INTERVAL_VARIABLE] seconds instead, so a run-through need not wait fifteen minutes.
 */
internal fun checkPeriod(
    testMode: TestMode?,
    environment: Map<String, String> = System.getenv(),
): (LegacyAccount) -> Duration {
    val override = testMode?.let { environment[TEST_CHECK_INTERVAL_VARIABLE]?.toIntOrNull() }?.takeIf { it > 0 }
    return { account ->
        val minutes = account.automaticCheckIntervalMinutes
        if (override != null && minutes > 0) override.seconds else minutes.minutes
    }
}
