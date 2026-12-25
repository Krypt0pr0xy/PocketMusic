package de.pocketmusic.app;

import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

/** Wischen auf einem Element. Nicht belegte Richtungen sind null. */
final class Swipe extends GestureDetector.SimpleOnGestureListener {
    private final View view;
    private final Runnable left, right, up, down;

    private Swipe(View v, Runnable left, Runnable right, Runnable up, Runnable down) {
        view = v;
        this.left = left;
        this.right = right;
        this.up = up;
        this.down = down;
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // onSingleTapUp ruft performClick
    static void on(View v, Runnable left, Runnable right, Runnable up, Runnable down) {
        final GestureDetector g = new GestureDetector(v.getContext(), new Swipe(v, left, right, up, down));
        v.setOnTouchListener((x, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) x.setPressed(x.isClickable());
            else if (e.getActionMasked() != MotionEvent.ACTION_MOVE) x.setPressed(false);
            g.onTouchEvent(e);
            return true;
        });
    }

    @Override public boolean onDown(MotionEvent e) { return true; }

    @Override
    public boolean onSingleTapUp(MotionEvent e) {
        view.performClick();
        return true;
    }

    @Override
    public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
        if (a == null || b == null) return false;
        float dx = b.getX() - a.getX(), dy = b.getY() - a.getY();
        int min = Ui.dp(view.getContext(), 40);
        boolean across = Math.abs(dx) > Math.abs(dy);
        if ((across ? Math.abs(dx) : Math.abs(dy)) < min) return false;
        Runnable r = across ? dx < 0 ? left : right : dy < 0 ? up : down;
        if (r != null) r.run();
        return r != null;
    }
}
