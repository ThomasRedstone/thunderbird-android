package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The archive is written by the running app (jcmd cannot attach under click confinement), with real JVMs. */
class ClassDataArchiveTest {
    @get:Rule val directory = TemporaryFolder()

    private val main = ClassDataDumpMain::class.java.name
    private val cache get() = directory.root.toPath().resolve("cache").also(Files::createDirectories)
    private val target get() = cache.resolve("mail-demo-0.1.94.jsa")

    @Test
    fun `a recording JVM replaces a stale archive with one the next start maps, and removes other versions'`() {
        Files.writeString(target, "stale")
        target.toFile().setReadOnly()
        // As on the phone: the archive the 0.1.93 launcher named, read-only as the JVM leaves it, and one from an
        // earlier version; a dump a killed run left half-written; and the cache's other contents, which stay.
        for (stale in listOf("mail-demo.jsa", "mail-demo-0.1.93.jsa", "mail-demo-0.1.94.jsa.4242.new")) {
            Files.writeString(cache.resolve(stale), "stale").also { it.toFile().setReadOnly() }
        }
        Files.createDirectories(cache.resolve("tmp/skiko"))
        Files.writeString(cache.resolve("mail-demo.lock"), "")
        Files.writeString(cache.resolve("notes.jsa"), "")

        val dump = listOf("dump", target.toString())
        ChildJvm.start(main, dump, classpath = jarClasspath(), jvmArgs = listOf(RECORD)).use { child ->
            assertThat(child.awaitLine("DUMPED")).isEqualTo("DUMPED true")
        }

        assertThat(Files.size(target)).isGreaterThan(STALE_SIZE)
        assertThat(cache.listDirectoryEntries().map { it.name }.sorted())
            .containsExactly("mail-demo-0.1.94.jsa", "mail-demo.lock", "notes.jsa", "tmp")
        val mapping = listOf("-XX:SharedArchiveFile=$target", "-Xlog:cds=info:stdout:none")
        ChildJvm.start(main, listOf("run"), classpath = jarClasspath(), jvmArgs = mapping).use { child ->
            child.awaitLine("Mapped dynamic region")
            child.awaitLine("RAN")
        }
    }

    @Test
    fun `without recording the dump fails, logs and leaves nothing behind`() {
        val logged = mutableListOf<String>()

        // This test JVM does not record dump information.
        assertThat(ClassDataArchive.dump(target, logged::add)).isFalse()

        assertThat(logged.single()).contains("class data archive not written")
        assertThat(cache.listDirectoryEntries()).isEmpty()
    }

    @Test
    fun `the app dumps when the launcher names a target, and only then`() {
        ChildJvm.start(
            main,
            listOf("later"),
            environment = mapOf(ClassDataArchive.DUMP_TO to target.toString()),
            jvmArgs = listOf(RECORD),
            classpath = jarClasspath(),
        ).use { child ->
            child.awaitLine("STARTED")
            awaitFile()
        }
        Files.delete(target)

        ChildJvm.start(main, listOf("later"), classpath = jarClasspath(), jvmArgs = listOf(RECORD)).use { child ->
            child.awaitLine("STARTED")
            Thread.sleep(QUIET_MS)
        }
        assertThat(Files.exists(target)).isFalse()
    }

    /**
     * The child runs from jars only, as the app does (-jar): JDK 21 will not record dump information with a class
     * directory on the class path. One jar holds the two classes under test; the Kotlin standard library is the other.
     */
    private fun jarClasspath(): String {
        val jar = directory.root.toPath().resolve("classes.jar")
        JarOutputStream(Files.newOutputStream(jar)).use { out ->
            for (type in listOf(ClassDataArchive::class.java, ClassDataDumpMain::class.java)) {
                val root = Path.of(type.protectionDomain.codeSource.location.toURI())
                val prefix = type.name.replace(".", "/")
                Files.walk(root).use { paths ->
                    val classes = paths.filter { it.toString().endsWith(".class") }
                        .filter { root.relativize(it).toString().startsWith(prefix) }
                    classes.forEach { path ->
                        out.putNextEntry(JarEntry(root.relativize(path).toString()))
                        Files.copy(path, out)
                        out.closeEntry()
                    }
                }
            }
        }
        val stdlib = Path.of(Unit::class.java.protectionDomain.codeSource.location.toURI())
        return listOf(jar, stdlib).joinToString(File.pathSeparator)
    }

    private fun awaitFile() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!Files.exists(target)) {
            check(System.nanoTime() < deadline) { "no archive was written" }
            Thread.sleep(POLL_MS)
        }
    }

    private companion object {
        const val RECORD = "-XX:+RecordDynamicDumpInfo"
        const val STALE_SIZE = 5L
        const val POLL_MS = 50L
        const val QUIET_MS = 3_000L
    }
}
