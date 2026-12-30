package net.thunderbird.app.ubuntutouch

import com.sun.management.HotSpotDiagnosticMXBean
import java.lang.management.ManagementFactory

/**
 * Child JVM for [BackgroundMemoryReleaseTest]: inflates the heap, drops it, runs one release with the real controls and
 * prints the committed heap before and after, the free ratios after, and what the release logged.
 */
object MemoryReleaseMain {
    private const val MIB = 1024 * 1024
    private const val INFLATE_MIB = 96

    @JvmStatic
    fun main(args: Array<String>) {
        var garbage: List<ByteArray>? = List(INFLATE_MIB) { ByteArray(MIB) }
        println("INFLATED ${garbage!!.size}")
        garbage = null
        val heap = ManagementFactory.getMemoryMXBean()
        val before = heap.heapMemoryUsage.committed
        BackgroundMemoryRelease(JvmMemoryControls, { println("LOG $it") }, start = { it() }).onForeground(false)
        val diagnostic = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean::class.java)
        val ratios = listOf("MinHeapFreeRatio", "MaxHeapFreeRatio")
            .joinToString(" ") { diagnostic.getVMOption(it).value }
        println("RATIOS $ratios")
        println("COMMITTED ${before / MIB} ${heap.heapMemoryUsage.committed / MIB}")
    }
}
