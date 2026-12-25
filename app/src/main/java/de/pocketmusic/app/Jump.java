package de.pocketmusic.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

/** Kreispfeil mit Sekunden darin: negativ = zurück */
final class Jump extends Drawable {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), head = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int sec, size;

    Jump(Context c, int sec, int color) {
        this.sec = sec;
        size = Ui.dp(c, 28);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(size / 13f);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(size * 0.36f);
        for (Paint p : new Paint[]{line, text, head}) p.setColor(color);
    }

    @Override
    public void draw(Canvas c) {
        float x = getBounds().exactCenterX(), y = getBounds().exactCenterY() + size * 0.04f, r = size * 0.38f, a = size * 0.15f;
        c.save();
        if (sec < 0) c.scale(-1, 1, x, y);
        c.drawArc(new RectF(x - r, y - r, x + r, y + r), 0, 270, false, line);
        Path p = new Path(); // Spitze oben, zeigt nach rechts
        p.moveTo(x, y - r - a);
        p.lineTo(x + a * 1.3f, y - r);
        p.lineTo(x, y - r + a);
        p.close();
        c.drawPath(p, head);
        c.restore();
        c.drawText(String.valueOf(Math.abs(sec)), x, y + size * 0.13f, text);
    }

    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
