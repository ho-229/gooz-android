package app.gooz.android.map.position

import android.opengl.Matrix
import android.view.TextureView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import app.gooz.android.R
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.map.PlanPoint
import app.gooz.android.map.routing.*
import app.gooz.android.map.tour.icon
import app.gooz.android.map.tour.navigationDistance
import app.gooz.android.ui.*
import com.google.ar.core.Camera
import com.google.ar.core.Pose

internal data class ArRouteTarget(val point: PlanPoint, val segment: PathSegment)
internal fun TrackedRoute.arTarget(progress: RouteProgress): ArRouteTarget? {
    if (progress.arrived || progress.offRoute || progress.seekingWalkway || progress.lastTime < 0) return null
    val ahead = progress.metres + 6.0
    var target: ArRouteTarget? = null
    for (segment in segments) {
        if (segment.end <= progress.metres) continue
        if (segment.floorChange || segment.level != progress.level) break
        val fraction = ((ahead - segment.start) / segment.length).coerceIn(0.0, 1.0)
        target = ArRouteTarget(segment.a.interpolate(segment.b, fraction), segment)
        if (segment.end >= ahead) break
    }
    return target
}

internal data class ProjectedChevron(val left: Offset, val tip: Offset, val right: Offset)

internal class ArViewport {
    var onLines: ((List<String>) -> Unit)? = null
    var preview: TextureView? = null
    var target: ArRouteTarget? = null
    var aim by mutableStateOf<ProjectedChevron?>(null)
    private val view = FloatArray(16)
    private val projection = FloatArray(16)
    private val eye = FloatArray(4)
    private val clip = FloatArray(4)
    fun project(camera: Camera, anchor: Pose, cameraY: Float, alignment: LandmarkAlignment) {
        val goal = target ?: run { aim = null; return }
        val (x, z) = alignment.local(goal.point)
        val (ax, az) = alignment.local(goal.segment.a)
        val (bx, bz) = alignment.local(goal.segment.b)
        val length = kotlin.math.hypot(bx - ax, bz - az)
        if (length < .01f) { aim = null; return }
        val dx = (bx - ax) / length
        val dz = (bz - az) / length
        camera.getViewMatrix(view, 0)
        camera.getProjectionMatrix(projection, 0, .1f, 100f)
        fun projectPoint(a: Float, b: Float): Offset? {
            val world = anchor.transformPoint(floatArrayOf(a, cameraY - 1.2f, b))
            Matrix.multiplyMV(eye, 0, view, 0, floatArrayOf(world[0], world[1], world[2], 1f), 0)
            Matrix.multiplyMV(clip, 0, projection, 0, eye, 0)
            if (clip[3] <= .1f) return null
            return Offset((1 + clip[0] / clip[3]) / 2, (1 - clip[1] / clip[3]) / 2)
        }
        val tip = projectPoint(x, z)
        val left = projectPoint(x - .7f * dx - .45f * dz, z - .7f * dz + .45f * dx)
        val right = projectPoint(x - .7f * dx + .45f * dz, z - .7f * dz - .45f * dx)
        aim = if (left != null && tip != null && right != null) ProjectedChevron(left, tip, right) else null
    }
}

@Composable
internal fun ArNavigationView(viewport: ArViewport, route: TrackedRoute?, progress: RouteProgress, hint: Int?,
    cameraOnly: Boolean = false, matchSigns: (List<String>) -> List<GuideNode> = { emptyList() },
    onLocated: (GuideNode) -> Unit = {},
    fallbackCamera: @Composable ((List<String>) -> Unit, () -> Unit) -> Unit = { lines, error -> SignCamera(lines, error) },
    onClose: () -> Unit) {
    var candidates by remember { mutableStateOf(emptyList<GuideNode>()) }
    var handled by remember { mutableStateOf(emptySet<String>()) }
    var failed by remember(cameraOnly) { mutableStateOf(false) }
    val match by rememberUpdatedState(matchSigns)
    var previous by remember { mutableStateOf(emptySet<String>()) }
    val accept: (List<String>) -> Unit = { lines ->
        val found = match(lines).distinctBy { it.id }
        val ids = found.mapTo(mutableSetOf()) { it.id }
        if (ids == previous) {
            handled = handled.intersect(ids)
            candidates = when {
                ids.isEmpty() || handled.containsAll(ids) -> emptyList()
                found.size == 1 -> {
                    handled = ids
                    onLocated(found.single())
                    emptyList()
                }
                else -> found
            }
        }
        previous = ids
    }
    val latestAccept by rememberUpdatedState(accept)
    DisposableEffect(viewport, cameraOnly) {
        var active = true
        if (!cameraOnly) viewport.onLines = { if (active) latestAccept(it) }
        onDispose { active = false; viewport.onLines = null }
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.let { WindowCompat.getInsetsController(it,view).hide(WindowInsetsCompat.Type.systemBars()) }
            onDispose { viewport.preview = null; viewport.aim = null }
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (cameraOnly) fallbackCamera(accept) { failed = true }
            else AndroidView({ TextureView(it).also { surface -> viewport.preview = surface } }, Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                viewport.aim?.let { arrow ->
                    val path = Path().apply {
                        moveTo(arrow.left.x * size.width, arrow.left.y * size.height)
                        lineTo(arrow.tip.x * size.width, arrow.tip.y * size.height)
                        lineTo(arrow.right.x * size.width, arrow.right.y * size.height)
                    }
                    drawPath(path, Color.White, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(path, Color(0xFFCF523B), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            val cameraHint = when {
                failed -> R.string.pos_camera_failed
                cameraOnly -> R.string.pos_scan_hint
                else -> hint
            }
            ArGuidanceControls(route?.cue(progress), cameraHint, onClose)
            fun clearChoices() {
                handled = candidates.map { it.id }.toSet()
                candidates = emptyList()
            }
            SignChoices(candidates, { node -> clearChoices(); onLocated(node) }, ::clearChoices)
        }
    }
}

@Composable
internal fun BoxScope.ArGuidanceControls(cue: RouteCue?, hint: Int?, onClose: () -> Unit) {
    val strings = rememberStrings()
    val glass = Color(0xE5222426)
    val edge = BorderStroke(1.dp, Color.White.copy(alpha = .18f))
    val instruction = hint?.let { strings[it] } ?: cue?.let { strings.resolve(it.instruction) }
    if (instruction != null) {
        val icon = when {
            hint == R.string.pos_ar_heading -> AppIcon.Compass
            hint != null -> AppIcon.LocateFixed
            else -> requireNotNull(cue).maneuver.icon
        }
        Surface(Modifier.align(Alignment.TopCenter).displayCutoutPadding().padding(16.dp).widthIn(max = 360.dp),
            shape = RoundedCornerShape(20.dp), color = glass, contentColor = Color.White, border = edge) {
            Row(Modifier.padding(start = 10.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = CircleShape, color = Color.White.copy(alpha = .09f), contentColor = Color(0xFFFFAC95)) {
                    AppIcon(icon, modifier = Modifier.padding(8.dp))
                }
                Column(Modifier.weight(1f, fill = false)) {
                    Text(instruction, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (hint == null && cue != null && cue.distance > 3) {
                        Text(strings.resolve(navigationDistance(cue.distance)), color = Color(0xFFE1DDDA),
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
    Surface(onClick = onClose, modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp),
        shape = CircleShape, color = glass, contentColor = Color.White, border = edge) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIcon(AppIcon.Map, modifier = Modifier.size(20.dp))
            Text(strings[R.string.ar_return_map], style = MaterialTheme.typography.labelLarge)
        }
    }
}
