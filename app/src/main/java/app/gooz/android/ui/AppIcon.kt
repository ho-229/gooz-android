package app.gooz.android.ui

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import app.gooz.android.R

/** Bundled Lucide vectors; attribution in assets/LUCIDE-LICENSE.txt. */
internal enum class AppIcon(val resource: Int) {
    Pencil(R.drawable.ic_pencil),
    GripVertical(R.drawable.ic_grip_vertical),
    Star(R.drawable.ic_star),
    Heart(R.drawable.ic_heart),
    Clock(R.drawable.ic_clock),
    Check(R.drawable.ic_check),
    X(R.drawable.ic_x),
    Trash(R.drawable.ic_trash),
    Search(R.drawable.ic_search),
    Settings(R.drawable.ic_settings),
    Languages(R.drawable.ic_languages),
    Route(R.drawable.ic_route),
    Users(R.drawable.ic_users),
    Info(R.drawable.ic_info),
    Pause(R.drawable.ic_pause),
    Play(R.drawable.ic_play),
    RotateCcw(R.drawable.ic_rotate_ccw),
    Maximize2(R.drawable.ic_maximize_2),
    Upload(R.drawable.ic_upload),
    Download(R.drawable.ic_download),
    Monitor(R.drawable.ic_monitor),
    Ellipsis(R.drawable.ic_ellipsis),
    ExternalLink(R.drawable.ic_external_link),
    ArrowLeft(R.drawable.ic_arrow_left),
    Plus(R.drawable.ic_plus),
    Minus(R.drawable.ic_minus),
    ChevronUp(R.drawable.ic_chevron_up),
    ChevronDown(R.drawable.ic_chevron_down),
    ChevronLeft(R.drawable.ic_chevron_left),
    ChevronRight(R.drawable.ic_chevron_right),
    LocateFixed(R.drawable.ic_locate_fixed),
    Compass(R.drawable.ic_compass),
    CornerUpLeft(R.drawable.ic_corner_up_left),
    CornerUpRight(R.drawable.ic_corner_up_right),
    ArrowUpDown(R.drawable.ic_arrow_up_down),
    Flag(R.drawable.ic_flag),
    Triangle(R.drawable.ic_triangle),
    MapPin(R.drawable.ic_map_pin),
    Map(R.drawable.ic_map),
}

@Composable
internal fun AppIcon(icon: AppIcon, description: String? = null, modifier: Modifier = Modifier) {
    Icon(painterResource(icon.resource), description, modifier.size(24.dp))
}

@Composable
internal fun IconLabel(icon: AppIcon, text: String) {
    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        AppIcon(icon); androidx.compose.material3.Text(text)
    }
}
