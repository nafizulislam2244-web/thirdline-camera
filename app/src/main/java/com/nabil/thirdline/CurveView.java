package com.nabil.thirdline;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Five-point tone curve. Drag a point up or down. */
final class CurveView extends View {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  float[] points; int color = 0xffffffff; Runnable changed;
  private int active = -1;

  CurveView(Context c) { super(c); setContentDescription("Tone curve"); }

  @Override public boolean onTouchEvent(MotionEvent e) {
    getParent().requestDisallowInterceptTouchEvent(true);
    if (e.getAction() == MotionEvent.ACTION_DOWN) active = Math.max(0, Math.min(4, Math.round(e.getX() / getWidth() * 4)));
    if (active >= 0) { points[active] = Math.max(0, Math.min(1, 1 - e.getY() / getHeight())); invalidate(); }
    if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) { active = -1; changed.run(); }
    return true;
  }

  @Override protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d); paint.setColor(0x33ffffff);
    for (int i = 1; i < 4; i++) { c.drawLine(w * i / 4, 0, w * i / 4, h, paint); c.drawLine(0, h * i / 4, w, h * i / 4, paint); }
    c.drawLine(0, h, w, 0, paint);
    if (points == null) return;
    int[] lut = Develop.curve(points);
    Path path = new Path();
    for (int i = 0; i < 256; i += 3) { float x = w * i / 255, y = h * (1 - lut[i] / 255f); if (i == 0) path.moveTo(x, y); else path.lineTo(x, y); }
    paint.setColor(color); paint.setStrokeWidth(2 * d); c.drawPath(path, paint);
    paint.setStyle(Paint.Style.FILL);
    for (int i = 0; i < 5; i++) c.drawCircle(Math.max(6 * d, Math.min(w - 6 * d, w * i / 4)), Math.max(6 * d, Math.min(h - 6 * d, h * (1 - points[i]))), 6 * d, paint);
  }
}
