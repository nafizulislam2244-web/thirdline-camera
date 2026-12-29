package com.nabil.thirdline;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Editable cubic Bezier for the timing of an A to B zoom or focus move. */
final class GlideCurve extends View {
  static final String[] NAMES = {"Smooth", "Linear", "Ease in", "Ease out", "Custom"};
  private static final float[][] CURVES = {{.42f, 0, .58f, 1}, {.33f, .33f, .67f, .67f}, {.6f, 0, 1, 1}, {0, 0, .4f, 1}};
  final float[] p = CURVES[0].clone();
  int preset;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private int handle;
  GlideCurve(Context c) { super(c); setContentDescription("Zoom curve editor"); }

  String next() {
    preset = (preset + 1) % NAMES.length;
    if (preset < CURVES.length) System.arraycopy(CURVES[preset], 0, p, 0, 4);
    invalidate(); return NAMES[preset];
  }
  android.view.animation.Interpolator interpolator() { return new android.view.animation.PathInterpolator(p[0], p[1], p[2], p[3]); }

  @Override public boolean onTouchEvent(MotionEvent e) {
    float x = Math.max(0, Math.min(1, e.getX() / getWidth())), y = Math.max(0, Math.min(1, 1 - e.getY() / getHeight()));
    if (e.getAction() == MotionEvent.ACTION_DOWN) handle = Math.hypot(x - p[0], y - p[1]) < Math.hypot(x - p[2], y - p[3]) ? 0 : 2;
    p[handle] = x; p[handle + 1] = y; preset = 4; invalidate(); getParent().requestDisallowInterceptTouchEvent(true); return true;
  }

  @Override protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
    paint.setStyle(Paint.Style.FILL); paint.setColor(0x80101014); c.drawRoundRect(0, 0, w, h, 14 * d, 14 * d, paint);
    Path path = new Path(); path.moveTo(0, h); path.cubicTo(p[0] * w, h - p[1] * h, p[2] * w, h - p[3] * h, w, 0);
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f * d); paint.setColor(Ui.ACCENT); c.drawPath(path, paint);
    paint.setColor(0x88ffffff); paint.setStrokeWidth(d);
    c.drawLine(0, h, p[0] * w, h - p[1] * h, paint); c.drawLine(w, 0, p[2] * w, h - p[3] * h, paint);
    paint.setStyle(Paint.Style.FILL); paint.setColor(Color.WHITE);
    c.drawCircle(p[0] * w, h - p[1] * h, 7 * d, paint); c.drawCircle(p[2] * w, h - p[3] * h, 7 * d, paint);
  }
}
