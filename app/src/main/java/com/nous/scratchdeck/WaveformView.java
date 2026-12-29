package com.nous.scratchdeck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/** Compact full-track waveform: tap or drag to seek, playhead follows the platter. */
public class WaveformView extends View {

    public interface SeekListener {
        void onSeek(double fraction);
    }

    private SeekListener listener;
    private float[] peaks;
    private float[] cols = new float[0];
    private double playhead = 0;
    private boolean dragging = false;
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint playedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint headPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    public WaveformView(Context c, AttributeSet attrs) {
        super(c, attrs);
        density = c.getResources().getDisplayMetrics().density;
        wavePaint.setColor(0xFF3A3A48);
        playedPaint.setColor(c.getColor(R.color.accent));
        headPaint.setColor(0xFFFFFFFF);
        basePaint.setColor(0xFF262634);
        basePaint.setStrokeWidth(1.5f * density);
    }

    public void setTint(int color){ playedPaint.setColor(color);wavePaint.setColor(0xff59596b); }

    public void setListener(SeekListener l) {
        listener = l;
    }

    public void setPeaks(float[] peaks) {
        this.peaks = peaks;
        buildCols(getWidth());
        invalidate();
    }

    public void setPlayhead(double fraction) {
        if (fraction < 0) fraction = 0;
        if (fraction > 1) fraction = 1;
        if (Math.abs(fraction - playhead) > 0.0004 || dragging) {
            playhead = fraction;
            invalidate();
        }
    }

    public void clear() {
        peaks = null;
        playhead = 0;
        buildCols(getWidth());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        buildCols(w);
    }

    private void buildCols(int w) {
        if (w <= 0) { cols = new float[0]; return; }
        cols = new float[w];
        if (peaks == null || peaks.length == 0) return;
        for (int x = 0; x < w; x++) {
            int a = (int) ((long) x * peaks.length / w);
            int b = (int) ((long) (x + 1) * peaks.length / w);
            if (b <= a) b = a + 1;
            if (b > peaks.length) b = peaks.length;
            float m = 0;
            for (int i = a; i < b; i++) if (peaks[i] > m) m = peaks[i];
            cols[x] = m;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth();
        final int h = getHeight();
        final float mid = h / 2f;
        final float top = 2f * density;
        final float maxHalf = mid - top;
        if (w <= 0 || cols.length != w) buildCols(w);

        if (peaks == null || peaks.length == 0) {
            canvas.drawLine(0, mid, w, mid, basePaint);
            return;
        }

        final float playX = (float) (playhead * w);
        final float gap = 1.15f;
        final float barW = 1f + (w > 700 ? 1f : 0f);
        final RectF rect = new RectF();

        for (int x = 0; x < w; x += (int) Math.max(1, (barW + gap))) {
            float p = cols[Math.min(x, w - 1)];
            float half = Math.max(1.2f * density, (float) Math.sqrt(p) * maxHalf);
            rect.set(x, mid - half, x + barW, mid + half);
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, x < playX ? playedPaint : wavePaint);
        }

        // playhead
        canvas.drawLine(playX, 1f * density, playX, h - 1f * density, headPaint);
        canvas.drawCircle(playX, 3.5f * density, 2.6f * density, headPaint);
        headPaint.setAlpha(60);
        canvas.drawCircle(playX, 3.5f * density, 5.5f * density, headPaint);
        headPaint.setAlpha(255);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (peaks == null) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE: {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                dragging = true;
                float f = ev.getX() / Math.max(1, getWidth());
                if (f < 0) f = 0;
                if (f > 1) f = 1;
                playhead = f;
                invalidate();
                if (listener != null) listener.onSeek(f);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
        }
        return super.onTouchEvent(ev);
    }
}