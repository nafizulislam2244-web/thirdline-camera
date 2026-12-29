package com.nabil.thirdline;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.Locale;

/** Curved zoom dial on a logarithmic scale, so every doubling takes the same travel. */
final class ZoomArc extends View {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  float min = 1, max = 8, value = 1;
  java.util.function.Consumer<Float> changed;
  Runnable released;
  private float lastX;
  private static final float SPAN = 70;     // degrees of arc per factor of e

  ZoomArc(Context c) { super(c); setContentDescription("Zoom wheel"); }

  void set(float v) { value = Math.max(min, Math.min(max, v)); invalidate(); }

  @Override public boolean onTouchEvent(MotionEvent e) {
    float radius = getWidth() * .75f;
    if (e.getAction() == MotionEvent.ACTION_DOWN) { lastX = e.getX(); getParent().requestDisallowInterceptTouchEvent(true); return true; }
    if (e.getAction() == MotionEvent.ACTION_MOVE) {
      double degrees = Math.toDegrees((lastX - e.getX()) / radius); lastX = e.getX();
      float next = Math.max(min, Math.min(max, (float) (value * Math.exp(degrees / SPAN * 1.4))));
      for (float stop : new float[]{.6f, 1, 2, 3, 5}) if ((value - stop) * (next - stop) < 0) Glass.tick(this);
      value = next; invalidate(); if (changed != null) changed.accept(value);
    } else if (released != null) released.run();
    return true;
  }

  @Override protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
    float radius = w * .75f, cx = w / 2, cy = 26 * d + radius;
    paint.setStyle(Paint.Style.FILL); paint.setColor(0x90101014); c.drawCircle(cx, cy, radius + 24 * d, paint);
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d); paint.setColor(0x55ffffff); c.drawCircle(cx, cy, radius + 24 * d, paint);
    for (int i = 0; i <= 80; i++) {
      float z = (float) (min * Math.pow(max / min, i / 80.0));
      double a = Math.toRadians(SPAN * Math.log(z / value));
      if (Math.abs(a) > 1.2) continue;
      float len = (i % 5 == 0 ? 12 : 6) * d, sin = (float) Math.sin(a), cos = (float) Math.cos(a);
      paint.setColor(0xbbffffff); c.drawLine(cx + radius * sin, cy - radius * cos, cx + (radius - len) * sin, cy - (radius - len) * cos, paint);
    }
    paint.setStyle(Paint.Style.FILL); paint.setTextAlign(Paint.Align.CENTER); paint.setTextSize(12 * d);
    for (float stop : new float[]{min, 1, 2, 3, 5, max}) {
      if (stop < min || stop > max) continue;
      double a = Math.toRadians(SPAN * Math.log(stop / value));
      if (Math.abs(a) > 1.2 || Math.abs(a) < .12) continue;
      paint.setColor(Color.WHITE);
      c.drawText(label(stop), cx + (radius - 26 * d) * (float) Math.sin(a), cy - (radius - 26 * d) * (float) Math.cos(a), paint);
    }
    paint.setColor(Ui.ACCENT); c.drawCircle(cx, cy - radius - 8 * d, 3 * d, paint);
    paint.setTextSize(17 * d); paint.setFakeBoldText(true); c.drawText(label(value) + "×", cx, cy - radius + 36 * d, paint); paint.setFakeBoldText(false);
  }

  static String label(float z) { String s = String.format(Locale.US, "%.1f", z); return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s; }
}
