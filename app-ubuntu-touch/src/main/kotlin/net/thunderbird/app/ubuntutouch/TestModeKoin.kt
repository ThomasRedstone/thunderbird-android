package net.thunderbird.app.ubuntutouch

import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.koin.core.module.Module
import org.koin.dsl.module

/** An OkHttp client (server discovery) that resolves and connects only to allowed hosts. */
internal fun guardedOkHttpClient(hosts: HostPolicy): OkHttpClient = OkHttpClient.Builder()
    .dns(
        Dns { name ->
            hosts.require(name)
            Dns.SYSTEM.lookup(name)
        },
    )
    .socketFactory(
        object : SocketFactory() {
            override fun createSocket(): Socket = GuardedSocket(hosts)
            override fun createSocket(host: String, port: Int): Socket = unsupported()
            override fun createSocket(
                host: String,
                port: Int,
                local: InetAddress,
                localPort: Int,
            ): Socket = unsupported()
            override fun createSocket(host: InetAddress, port: Int): Socket = unsupported()
            override fun createSocket(address: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket =
                unsupported()

            private fun unsupported(): Nothing = throw HostNotAllowedException("(connected-socket creation)")
        },
    )
    .build()

/**
 * Loaded after every other module in test mode, so these replace the production bindings: the HTTP client used for
 * server discovery is guarded, and the formatted-message viewer (an external process that fetches remote images by
 * itself, outside this JVM's control) is unavailable.
 */
internal fun testModeModule(mode: TestMode): Module = module {
    single<OkHttpClient> { guardedOkHttpClient(mode) }
    single<MessageHtmlViewer> { UnavailableMessageHtmlViewer }
}
