package app.lawnchair.folder

import android.view.MotionEvent

/**
 * Replays the start of a gesture to the view taking it over.
 *
 * A parent that intercepts a touch cancels it in the views under the finger only after
 * onInterceptTouchEvent returns. Anything sent to one of them before then is cancelled with the
 * rest, so the start is held and sent with the first event the parent itself receives.
 */
internal class SwipeHandover(private val send: (MotionEvent) -> Unit) {
    private val held = ArrayList<MotionEvent>()

    fun hold(vararg events: MotionEvent) {
        clear()
        events.forEach { held.add(MotionEvent.obtain(it)) }
    }

    fun deliver(event: MotionEvent) {
        held.forEach(send)
        clear()
        send(event)
    }

    fun clear() {
        held.forEach(MotionEvent::recycle)
        held.clear()
    }
}
