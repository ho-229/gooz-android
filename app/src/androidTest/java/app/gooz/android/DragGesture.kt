package app.gooz.android

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.test.platform.app.InstrumentationRegistry

/** Real frames between moves let LazyColumn remeasure and edge scrolling run during a held drag. */
internal fun dragOnScreen(from: Offset, to: Offset, holdMillis: Long = 0, frame: (Long) -> Unit) {
    // Do not wait for Compose idleness while holding the pointer: edge scrolling animates continuously.
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    val down = SystemClock.uptimeMillis()
    fun send(action: Int, point: Offset) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, point.x, point.y,
            if (action == MotionEvent.ACTION_UP) 0f else 1f, 1f, 0, 1f, 1f, 0, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try { check(automation.injectInputEvent(event, true)) } finally { event.recycle() }
    }
    send(MotionEvent.ACTION_DOWN, from)
    try {
        for (step in 1..24) {
            send(MotionEvent.ACTION_MOVE, from + (to - from) * (step / 24f))
            frame(24); SystemClock.sleep(16)
        }
        repeat((holdMillis / 24).toInt()) { frame(24); SystemClock.sleep(16) }
    } finally { send(MotionEvent.ACTION_UP, to) }
    frame(100); SystemClock.sleep(100)
}
