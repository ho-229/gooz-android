package app.gooz.android.map.render

import app.gooz.android.map.position.DeviceHeading
import app.gooz.android.map.routing.*

data class GuideOverlay(val route: GuideRoute, val activeStep: Int? = null, val tracking: TrackedRoute? = null,
    val progress: RouteProgress? = null, val follow: Boolean = false, val heading: DeviceHeading = DeviceHeading(),
    val viewedLevel: String? = null, val displayPath: TrackedRoute? = null, val displayMetres: Double? = null, val guiding: Boolean = false, val previousTrail: List<RouteStroke> = emptyList())
