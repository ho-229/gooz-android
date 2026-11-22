package app.gooz.android.map.position

import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.gooz.android.R
import app.gooz.android.map.PlanPoint
import app.gooz.android.map.routing.NavigationFix
import com.google.ar.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun LandmarkPosition(state: PositionState, active: Boolean, heading: DeviceHeading, viewport: ArViewport) {
    val activity = LocalActivity.current ?: return
    val currentHeading by rememberUpdatedState(heading)
    val view = androidx.compose.ui.platform.LocalView.current
    val strings = app.gooz.android.i18n.rememberStrings()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.mode, state.generation, active, lifecycle) {
        if (!active || state.mode != PositionMode.LANDMARKS) return@LaunchedEffect
        val generation = state.generation
        var requestInstall = true
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var session: Session? = null
            val renderer = ArCameraRenderer()
            var firstAnchor: Anchor? = null
            var signAlignment: LandmarkAlignment? = null
            var landmark: PlanPoint? = null
            var signTime = -1L
            val reader = ArSignReader()
            fun unavailable() {
                state.message = R.string.pos_ar_unavailable
                if (state.generation == generation) {
                    val observation = state.observation
                    val granted = activity.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    state.select(if (granted) PositionMode.DEVICE else PositionMode.OFF)
                    state.observation = observation
                    app.gooz.android.ui.SystemNotice.show(activity, strings[R.string.pos_ar_unavailable])
                }
            }
            try {
                if (Build.VERSION.SDK_INT < 27) { unavailable(); return@repeatOnLifecycle }
                if (ArCoreApk.getInstance().requestInstall(activity, requestInstall) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    requestInstall = false
                    return@repeatOnLifecycle
                }
                val ar = Session(activity)
                session = ar
                ar.configure(Config(ar).apply {
                    lightEstimationMode = Config.LightEstimationMode.DISABLED
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    planeFindingMode = Config.PlaneFindingMode.DISABLED
                })
                val cameras = activity.getSystemService(android.hardware.camera2.CameraManager::class.java)
                val sensorRotation = cameras.getCameraCharacteristics(ar.cameraConfig.cameraId)
                    .get(android.hardware.camera2.CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
                val texture = renderer.open()
                ar.setCameraTextureName(texture)
                ar.resume()
                var lostSince = 0L
                var lastFrame = -1L
                var lastFresh = SystemClock.elapsedRealtime()
                var rotation = -1
                var width = 0
                var height = 0
                while (true) {
                    val preview = viewport.preview
                    val target = preview?.surfaceTexture
                    delay(if (target == null) 100 else 16)
                    if (preview !== viewport.preview || target !== preview?.surfaceTexture) continue
                    val frameWidth = preview?.width ?: view.width
                    val frameHeight = preview?.height ?: view.height
                    val displayRotation = view.display?.rotation ?: 0
                    if (rotation != displayRotation || width != frameWidth || height != frameHeight) {
                        rotation = displayRotation
                        width = frameWidth
                        height = frameHeight
                        ar.setDisplayGeometry(rotation, width.coerceAtLeast(1), height.coerceAtLeast(1))
                    }
                    val frame = renderer.current(target) {
                        ar.update().also { if (target != null && it.timestamp != 0L) renderer.draw(it, texture, width, height) }
                    }
                    val now = SystemClock.elapsedRealtime()
                    val fresh = frame.timestamp != lastFrame && frame.timestamp != 0L
                    if (fresh) { lastFrame = frame.timestamp; lastFresh = now }
                    if (target != null && fresh) viewport.onLines?.let { callback ->
                        reader.read(frame, (sensorRotation - rotation * 90 + 360) % 360, callback)
                    }
                    state.sign?.let {
                        landmark = it
                        signTime = state.observation?.timeMillis ?: now
                        state.sign = null
                        lostSince = 0L
                        firstAnchor?.detach()
                        firstAnchor = null
                        signAlignment = null
                        viewport.aim = null
                    }
                    if (firstAnchor == null && now - signTime > 6000) {
                        landmark = null
                        if (viewport.onLines == null && target == null) {
                            state.select(PositionMode.DEVICE)
                            return@repeatOnLifecycle
                        }
                    }
                    if (frame.camera.trackingState != TrackingState.TRACKING || now - lastFresh > 1500 ||
                        firstAnchor?.trackingState?.let { it != TrackingState.TRACKING } == true) {
                        viewport.aim = null
                        state.fix = null
                        if (lostSince == 0L) lostSince = now
                        if (firstAnchor?.trackingState == TrackingState.STOPPED || now - lostSince > 15_000) {
                            firstAnchor?.detach()
                            firstAnchor = null
                            signAlignment = null
                            landmark = null
                            if (target == null) { state.select(PositionMode.DEVICE); return@repeatOnLifecycle }
                        }
                        state.message = R.string.pos_ar_scan
                        continue
                    }
                    lostSince = 0L
                    if (!fresh) continue
                    val pose = frame.camera.pose
                    val reference = landmark
                    if (reference != null && firstAnchor == null) {
                        firstAnchor = ar.createAnchor(Pose.makeTranslation(pose.translation))
                    }
                    val start = firstAnchor?.pose
                    if (start != null && reference != null) {
                        // Express both the camera axes and current position in the anchored frame.
                        val inverse = start.inverse()
                        val relative = inverse.compose(pose)
                        if (signAlignment == null && currentHeading.status == HeadingStatus.READY) {
                            val oriented = inverse.compose(frame.camera.displayOrientedPose)
                            var axis = oriented.yAxis
                            if (kotlin.math.hypot(axis[0], axis[2]) < .25f)
                                axis = oriented.rotateVector(floatArrayOf(0f, 0f, -1f))
                            signAlignment = currentHeading.degrees?.let { bearing ->
                                LandmarkAlignment.withHeading(reference, 0.0, 0.0,
                                    axis[0].toDouble(), axis[2].toDouble(), bearing)
                            }
                        }
                        val transform = signAlignment
                        if (transform == null) {
                            state.message = R.string.pos_ar_heading
                            if (now - signTime > 6000) state.fix = null
                        } else {
                            if (state.fix?.let { now - it.timeMillis < 300 } != true)
                                state.fix = NavigationFix(transform.project(relative.tx().toDouble(), relative.tz().toDouble()),
                                    state.floor, 0.0, now)
                            if (target != null) viewport.project(frame.camera, start, relative.ty(), transform)
                            state.message = null
                        }
                    } else {
                        state.fix = null
                        state.message = R.string.pos_scan_hint
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                android.util.Log.w("GoozAR", "Unable to run the AR camera session", e)
                unavailable()
            }
            finally {
                viewport.aim = null
                reader.close()
                renderer.close()
                firstAnchor?.detach()
                if (state.generation == generation) {
                    state.fix = null
                }
                session?.let { withContext(NonCancellable + Dispatchers.IO) { it.close() } }
            }
        }
    }
}
