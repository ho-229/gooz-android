package app.gooz.android.map.position

import androidx.camera.core.ExperimentalGetImage
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.gooz.android.R
import app.gooz.android.i18n.UiText
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.map.VenueMap
import app.gooz.android.map.VenueTable
import app.gooz.android.map.routing.GuideNode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import java.text.Normalizer

private fun signKey(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC)
    .lowercase(java.util.Locale.ROOT).filterNot(Char::isWhitespace)

internal fun VenueTable.signLandmark() = GuideNode(id, routingArea, UiText(label), level, center)

/** Only whole printed labels qualify. A direction board can name several places. */
internal fun signCandidates(lines: List<String>, nodes: List<GuideNode>, venue: VenueMap, day: Int): List<GuideNode> {
    val keys = lines.map(::signKey).toSet()
    val doors = nodes.filter { node -> node.signs.any { signKey(it) in keys } }
    val booths = lines.flatMap { line -> venue.candidates(line.trim(), day) }.distinctBy { it.id }.map { it.signLandmark() }
    return doors + booths
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
internal fun SignCamera(onLines: (List<String>) -> Unit, onError: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val preview = remember(context) { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val lines by rememberUpdatedState(onLines)
    val error by rememberUpdatedState(onError)
    AndroidView({ preview }, Modifier.fillMaxSize())
    DisposableEffect(preview, owner) {
        val controller = LifecycleCameraController(context)
        val recognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        val main = ContextCompat.getMainExecutor(context)
        var active = true
        var last = -500L
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.setImageAnalysisAnalyzer(main) { frame ->
            val now = android.os.SystemClock.elapsedRealtime()
            val image = frame.image
            if (!active || image == null || now - last < 450) {
                frame.close()
            } else {
                last = now
                try {
                    recognizer.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
                        .addOnCompleteListener(main) { task ->
                            frame.close()
                            if (active) {
                                if (task.isSuccessful) lines(task.result.textBlocks.flatMap { block -> block.lines.map { it.text } })
                                else error()
                            }
                        }
                } catch (_: Exception) { frame.close(); if (active) error() }
            }
        }
        try {
            preview.controller = controller
            controller.bindToLifecycle(owner)
            val initialized = controller.initializationFuture
            initialized.addListener({
                if (active) try { initialized.get() } catch (_: Exception) { error() }
            }, main)
        } catch (_: Exception) { error() }
        onDispose {
            active = false
            controller.clearImageAnalysisAnalyzer()
            preview.controller = null
            controller.unbind()
            recognizer.close()
        }
    }
}

/** Read at most one AR camera image at a time; the tracking session keeps rendering. */
internal class ArSignReader : AutoCloseable {
    private val recognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    private var busy = false
    private var closed = false
    private var nextRead = 0L

    fun read(frame: com.google.ar.core.Frame, rotation: Int, onLines: (List<String>) -> Unit) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (busy || closed || now < nextRead) return
        nextRead = now + 650
        val image = try { frame.acquireCameraImage() }
            catch (_: com.google.ar.core.exceptions.NotYetAvailableException) { return }
        busy = true
        try {
            recognizer.process(InputImage.fromMediaImage(image, rotation)).addOnCompleteListener { task ->
                image.close()
                busy = false
                if (closed) recognizer.close()
                else if (task.isSuccessful) onLines(task.result.textBlocks.flatMap { block -> block.lines.map { it.text } })
            }
        } catch (e: RuntimeException) {
            image.close()
            busy = false
            android.util.Log.w("GoozAR", "Sign recognition unavailable", e)
        }
    }

    override fun close() {
        closed = true
        if (!busy) recognizer.close()
    }
}

@Composable
internal fun BoxScope.SignChoices(results: List<GuideNode>, onConfirm: (GuideNode) -> Unit, dismiss: () -> Unit) {
    if (results.isEmpty()) return
    val strings = rememberStrings()
    BoxWithConstraints(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(start = 16.dp, end = 16.dp, bottom = 80.dp)) {
        Surface(shape = MaterialTheme.shapes.large, color = androidx.compose.ui.graphics.Color(0xEF222426),
            contentColor = androidx.compose.ui.graphics.Color.White) {
            Column(Modifier.widthIn(max = 360.dp).heightIn(max = maxHeight * .75f).verticalScroll(rememberScrollState()).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(strings[R.string.pos_photo_confirm], Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    IconButton(dismiss) { app.gooz.android.ui.AppIcon(app.gooz.android.ui.AppIcon.X, strings[R.string.text_cancel]) }
                }
                results.forEach { node ->
                    Surface(onClick = { onConfirm(node) }, color = androidx.compose.ui.graphics.Color.Transparent,
                        contentColor = androidx.compose.ui.graphics.Color.White) {
                        Text(strings.resolve(node.caption), Modifier.fillMaxWidth().padding(12.dp))
                    }
                }
            }
        }
    }
}
