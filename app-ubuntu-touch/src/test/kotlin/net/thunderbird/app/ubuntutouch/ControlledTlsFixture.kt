package net.thunderbird.app.ubuntutouch

import java.nio.file.Files
import java.security.KeyStore

/**
 * One TLS identity for every GreenMail fixture in the test JVM. GreenMail keeps its SSL socket factory in a static,
 * so a second test class generating its own certificate would present a chain the first class's trust store rejects.
 */
internal object ControlledTlsFixture {
    val trust: KeyStore

    fun trusted(): JvmTrustedSocketFactory = JvmTrustedSocketFactory(systemTrustManager(trust))

    init {
        val material = Files.createTempDirectory("mail-controlled-tls-")
        val tls = StartTlsMaterial(material)
        trust = tls.trust
        System.setProperty("greenmail.tls.keystore.file", tls.path.toString())
        System.setProperty("greenmail.tls.keystore.password", tls.password)
        Runtime.getRuntime().addShutdownHook(Thread { material.toFile().deleteRecursively() })
    }
}
