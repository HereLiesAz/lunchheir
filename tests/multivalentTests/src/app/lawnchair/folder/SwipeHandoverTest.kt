package app.lawnchair.folder

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SwipeHandoverTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** A swipe that starts on the view it is handed to, which is what an Area's pages see. */
    @Test
    fun theTakenOverViewKeepsTheGestureAfterItsOwnTouchIsCancelled() {
        val seen = mutableListOf<Int>()
        val child = View(context).apply {
            setOnTouchListener { _, event ->
                seen.add(event.actionMasked)
                true
            }
        }
        val handover = SwipeHandover { child.dispatchTouchEvent(it) }
        val parent = object : FrameLayout(context) {
            private var start: MotionEvent? = null

            override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    start = MotionEvent.obtain(event)
                    return false
                }
                handover.hold(start!!, event)
                return true
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                handover.deliver(event)
                return true
            }
        }
        parent.addView(child)
        parent.layout(0, 0, 100, 100)
        child.layout(0, 0, 100, 100)

        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_MOVE).forEachIndexed { time, action ->
            val event = MotionEvent.obtain(0, time.toLong(), action, 50f - time * 20, 50f, 0)
            parent.dispatchTouchEvent(event)
            event.recycle()
        }

        assertThat(seen).containsExactly(
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_MOVE,
            MotionEvent.ACTION_MOVE,
        ).inOrder()
    }
}
