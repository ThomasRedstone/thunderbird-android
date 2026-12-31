package net.thunderbird.app.ubuntutouch

import kotlin.math.max
import kotlin.math.min

/**
 * The density (pixels per dp) the app lays its content out at, so that a dp is the size Thunderbird Android gives it on
 * the same phone.
 *
 * Android's dp is the vendor's `ro.sf.lcd_density` / 160. Nothing inside click confinement reports that number:
 * - Lomiri's `GRID_UNIT_PX` is its own scale (1 grid unit = 8 px at scale 1). On the Fairphone 4 it is 21, so 21 / 8 =
 *   2.625: 5% larger than Android's 2.5 (lcd_density 400). Device ports round it to whole pixels per grid unit, so
 *   it is close to, but not, Android's value.
 * - Xwayland's screen size in millimetres comes from the panel's physical size, which would give the true pixel
 *   density (about 410 dpi, 2.56, on the FP4), again not the vendor's rounded 400 dpi, and only where the port reports
 *   a physical size at all.
 *
 * So a known panel gets Android's figure from a table ([KNOWN_PANELS]), any other Ubuntu Touch device gets Lomiri's
 * grid unit / 8 (the nearest the system says), and [FALLBACK_DENSITY] when Lomiri gives no grid unit either. Text uses
 * font scale 1: Lomiri has no text-size setting for apps to follow, so sp == dp, as on Android at the default setting.
 *
 * `MAIL_UI_DENSITY` overrides all of it, on any platform: for calibrating a new device without a rebuild, and for
 * previewing the phone's layout on a PC.
 */
internal object UiDensity {
    /** Android's density on the Fairphone 4: lcd_density 400 / 160. */
    const val FAIRPHONE_4 = 2.5f

    /** Used on Ubuntu Touch when the panel is unknown and Lomiri sets no grid unit. */
    const val FALLBACK_DENSITY = FAIRPHONE_4

    private const val PX_PER_GRID_UNIT_AT_SCALE_1 = 8f
    private const val MIN_DENSITY = 0.5f
    private const val MAX_DENSITY = 8f

    /** A panel (short side x long side, in pixels) at a Lomiri grid unit, and the density Android uses for it. */
    data class Panel(val shortSide: Int, val longSide: Int, val gridUnitPx: Int, val density: Float)

    val KNOWN_PANELS = listOf(
        Panel(shortSide = 1080, longSide = 2340, gridUnitPx = 21, density = FAIRPHONE_4),
    )

    /**
     * The density to use, or null to keep the platform's own (a PC without the override).
     * [screenWidth] and [screenHeight] are the X screen's size in pixels, in either orientation.
     */
    fun select(
        environment: Map<String, String>,
        isUbuntuTouch: Boolean,
        screenWidth: Int?,
        screenHeight: Int?,
    ): Float? {
        val override = environment["MAIL_UI_DENSITY"]?.let(::parseDensity)
        return when {
            override != null -> override
            !isUbuntuTouch -> null
            else -> ubuntuTouchDensity(environment["GRID_UNIT_PX"], screenWidth, screenHeight)
        }
    }

    private fun ubuntuTouchDensity(gridUnitPx: String?, screenWidth: Int?, screenHeight: Int?): Float {
        val gridUnit = gridUnitPx?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        val known = if (screenWidth != null && screenHeight != null) {
            val shortSide = min(screenWidth, screenHeight)
            val longSide = max(screenWidth, screenHeight)
            KNOWN_PANELS.firstOrNull {
                it.shortSide == shortSide && it.longSide == longSide && it.gridUnitPx == gridUnit
            }
        } else {
            null
        }
        val lomiri = gridUnit?.let { it / PX_PER_GRID_UNIT_AT_SCALE_1 }?.takeIf { it in MIN_DENSITY..MAX_DENSITY }
        return known?.density ?: lomiri ?: FALLBACK_DENSITY
    }

    private fun parseDensity(value: String): Float? =
        value.trim().toFloatOrNull()?.takeIf { it.isFinite() && it in MIN_DENSITY..MAX_DENSITY }
}
