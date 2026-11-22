package app.gooz.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.map.*
import app.gooz.android.map.position.signCandidates
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SignCalibrationTest {
    @Test fun screenCardsResolveToTheirC109Landmarks() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val venue = loadVenue(instrumentation.targetContext, "c109", "en")
        val recognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        try {
            for ((file, id) in mapOf("east-1" to "east1@1F", "west-1" to "west1@1F", "east-yu-17" to "東ユ-17")) {
                val bitmap = instrumentation.context.assets.open("c109-signs/$file.png").use(android.graphics.BitmapFactory::decodeStream)
                val text = try {
                    Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 30, java.util.concurrent.TimeUnit.SECONDS)
                } finally { bitmap.recycle() }
                val lines = text.textBlocks.flatMap { block -> block.lines.map { it.text } }
                assertEquals("$file: $lines", listOf(id), signCandidates(lines, venue.navigator.nodes, venue.map, 1).map { it.id })
            }
        } finally { recognizer.close() }
    }

    @Test fun bundledJapaneseModelReadsAnEntranceAcrossUiLanguages() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val venue = loadVenue(context, "c109", "en")
        val bitmap = Bitmap.createBitmap(960, 200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.drawText("東１ホール", 32f, 140f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 105f })
        val recognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        val lines = try {
            Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 45, java.util.concurrent.TimeUnit.SECONDS)
                .textBlocks.flatMap { it.lines.map { line -> line.text } }
        } finally { recognizer.close(); bitmap.recycle() }
        fun matches(labels: List<String>) = signCandidates(labels, venue.navigator.nodes, venue.map, 1).map { it.id }
        assertEquals(lines.toString(), listOf("east1@1F"), matches(lines))
        assertEquals(setOf("east1@1F", "west1@1F"), matches(listOf("East Hall 1", "西１ホール")).toSet())
        assertTrue(matches(listOf("East Hall 10", "1")).isEmpty())
        val booth = venue.map.tables.first { 1 in it.days }
        assertTrue(booth.id in matches(listOf(booth.label)))
    }
}
