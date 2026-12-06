package com.coinfolio.portfolio;

import android.os.Handler;
import android.view.MotionEvent;
import java.util.function.Predicate;

/**
 * Background updates (sync, quotes, history) rebuild the screen through here: bursts are merged
 * into one rebuild, and none happens while a finger is on the screen, because rebuilding then
 * would swap the button under it and lose the tap. A rebuild that waited for the finger runs
 * shortly after the click has been delivered.
 */
final class RenderQueue {
    /** Bursts closer than this make one rebuild. */
    static final long MERGE_MS = 48;
    /** After the finger lifts: the click is delivered before the screen changes. */
    static final long AFTER_TOUCH_MS = 120;

    private final Handler handler;
    private final Runnable render;
    private boolean touching;
    private boolean waiting;
    private final Runnable deferred = this::run;

    RenderQueue(Handler handler, Runnable render) {
        this.handler = handler;
        this.render = render;
    }

    /** Asks for a rebuild soon; requests until then make one. */
    void request() {
        handler.removeCallbacks(deferred);
        if (touching) waiting = true;
        else handler.postDelayed(deferred, MERGE_MS);
    }

    /** A finger is on the screen. */
    boolean touching() {
        return touching;
    }

    /** Before the activity hands [action] to its views. */
    void beforeTouch(int action) {
        if (action == MotionEvent.ACTION_DOWN) touching = true;
    }

    /** After the views have handled [action]: a lifted finger releases a waiting rebuild. */
    void afterTouch(int action) {
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return;
        touching = false;
        if (!waiting) return;
        waiting = false;
        handler.removeCallbacks(deferred);
        handler.postDelayed(deferred, AFTER_TOUCH_MS);
    }

    /** Hands [event] to the views through [deliver], marking the finger down and up around it. */
    boolean around(MotionEvent event, Predicate<MotionEvent> deliver) {
        int action = event.getActionMasked();
        beforeTouch(action);
        boolean handled = deliver.test(event);
        afterTouch(action);
        return handled;
    }

    private void run() {
        if (touching) {
            waiting = true;
            return;
        }
        render.run();
    }
}
