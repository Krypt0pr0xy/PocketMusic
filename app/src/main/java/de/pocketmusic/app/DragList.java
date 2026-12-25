package de.pocketmusic.app;

import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.ListView;

/** Liste, deren Zeilen sich am Griff rechts mit dem Finger verschieben lassen. Der Adapter muss {@link RowAdapter#drag} gesetzt haben. */
final class DragList extends ListView {
    interface Done { void moved(int from, int to); }

    private final RowAdapter<?> adapter;
    private final Done done;
    private int from = -1, at;
    private float y;
    private final Runnable scroll = new Runnable() {
        @Override
        public void run() {
            if (from < 0) return;
            int edge = Ui.dp(getContext(), 56), by = y < edge ? -1 : y > getHeight() - edge ? 1 : 0;
            if (by != 0) {
                smoothScrollBy(by * Ui.dp(getContext(), 24), 40);
                follow();
            }
            postDelayed(this, 40);
        }
    };

    DragList(Context c, RowAdapter<?> adapter, Done done) {
        super(c);
        this.adapter = adapter;
        this.done = done;
        Ui.style(this);
        setFastScrollEnabled(false); // läge über dem Griff
    }

    boolean dragging() { return from >= 0; }

    private int item(float y) {
        int p = pointToPosition(getWidth() / 2, (int) Math.max(0, Math.min(getHeight() - 1, y)));
        return p == INVALID_POSITION ? -1 : p - getHeaderViewsCount();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && adapter.drag && adapter.selected.isEmpty() && e.getX() > getWidth() - Ui.dp(getContext(), 44)) {
            int i = item(e.getY());
            if (i >= 0 && i < adapter.items.size()) {
                from = at = i;
                y = e.getY();
                adapter.hold(i);
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                getParent().requestDisallowInterceptTouchEvent(true);
                post(scroll);
                return true;
            }
        }
        return super.onInterceptTouchEvent(e);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (from < 0) return super.onTouchEvent(e);
        y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                follow();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                int a = from, b = at;
                from = -1;
                adapter.hold(-1);
                if (a != b) done.moved(a, b);
                break;
            default:
        }
        return true;
    }

    private void follow() {
        int i = item(y);
        if (i < 0 || i >= adapter.items.size() || i == at) return;
        adapter.shift(at, i);
        at = i;
    }
}
