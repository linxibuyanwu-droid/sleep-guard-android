package com.sleepguard.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.sleepguard.app.R;

/**
 * Circular progress arc used by the main countdown hero card.
 */
public class CountdownRingView extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();
    private float progress = 0f;
    private float strokeWidthPx;
    private int startColor;
    private int endColor;

    public CountdownRingView(Context context) {
        this(context, null);
    }

    public CountdownRingView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CountdownRingView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        strokeWidthPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 12f, context.getResources().getDisplayMetrics()
        );
        startColor = ContextCompat.getColor(context, R.color.sg_ring_start);
        endColor = ContextCompat.getColor(context, R.color.sg_ring_end);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(strokeWidthPx);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(ContextCompat.getColor(context, R.color.sg_ring_track));

        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeWidth(strokeWidthPx);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setProgress(float fraction) {
        float clamped = Math.max(0f, Math.min(1f, fraction));
        if (Math.abs(this.progress - clamped) > 0.001f) {
            this.progress = clamped;
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float pad = strokeWidthPx / 2f + 4f;
        float size = Math.min(w, h);
        float left = (w - size) / 2f + pad;
        float top = (h - size) / 2f + pad;
        arcBounds.set(left, top, left + size - pad * 2f, top + size - pad * 2f);
        SweepGradient shader = new SweepGradient(
                w / 2f,
                h / 2f,
                new int[]{startColor, endColor, startColor},
                new float[]{0f, 0.5f, 1f}
        );
        progressPaint.setShader(shader);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawArc(arcBounds, -90f, 360f, false, trackPaint);
        if (progress > 0f) {
            canvas.save();
            canvas.rotate(-90f, getWidth() / 2f, getHeight() / 2f);
            canvas.drawArc(arcBounds, 0f, 360f * progress, false, progressPaint);
            canvas.restore();
        }
    }
}
