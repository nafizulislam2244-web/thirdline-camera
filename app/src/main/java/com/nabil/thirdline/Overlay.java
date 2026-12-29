package com.nabil.thirdline;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Grid, level line, pose guides and the target frame. */
final class Overlay extends View {
  static final String[] POSES = {"Off", "Standing", "Lean", "Sitting", "Walking", "Wave", "Hands on hips"};
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  RectF target;            // 0..1 of this view
  int pose; float roll; boolean grid = true;
  private float startX, startY;
  RectF subject; boolean lined;
  Runnable onDrawn, onSizing;
  private boolean sizing;
  java.util.function.BiConsumer<Float, Float> onTap;

  Overlay(Context c) { super(c); }

  /** Drag to draw a frame, or drag a corner of the current one to resize it. */
  @Override public boolean onTouchEvent(MotionEvent e) {
    float x = Math.max(0, Math.min(1, e.getX() / getWidth())), y = Math.max(0, Math.min(1, e.getY() / getHeight()));
    if (e.getAction() == MotionEvent.ACTION_DOWN) {
      startX = x; startY = y; sizing = false;
      if (target != null) for (float cx : new float[]{target.left, target.right}) for (float cy : new float[]{target.top, target.bottom})
        if (Math.abs(x - cx) < .08f && Math.abs(y - cy) < .06f) {
          startX = cx == target.left ? target.right : target.left; startY = cy == target.top ? target.bottom : target.top;
        }
      return true;
    }
    RectF r = new RectF(Math.min(x, startX), Math.min(y, startY), Math.max(x, startX), Math.max(y, startY));
    boolean up = e.getAction() == MotionEvent.ACTION_UP;
    if (r.width() > .1f && r.height() > .07f) {
      if (!sizing && onSizing != null) onSizing.run();
      sizing = true; target = r; lined = false; invalidate();
    } else if (up && !sizing && onTap != null) onTap.accept(x, y);
    if (up && sizing && onDrawn != null) onDrawn.run();
    return true;
  }

  @Override protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeCap(Paint.Cap.ROUND);
    if (grid) {
      paint.setColor(0x55ffffff); paint.setStrokeWidth(d);
      for (int i = 1; i < 3; i++) { c.drawLine(w * i / 3, 0, w * i / 3, h, paint); c.drawLine(0, h * i / 3, w, h * i / 3, paint); }
    }
    paint.setStrokeWidth(3 * d);
    paint.setColor(Math.abs(roll) < 1.5f ? 0xff7fe0c2 : 0xaaffffff);
    c.save(); c.rotate(roll, w / 2, h / 2); c.drawLine(w * .4f, h / 2, w * .6f, h / 2, paint); c.restore();
    if (target != null) {
      paint.setColor(lined ? 0xff7fe0c2 : 0xffffb454);
      c.drawRoundRect(target.left * w, target.top * h, target.right * w, target.bottom * h, 8 * d, 8 * d, paint);
      paint.setStyle(Paint.Style.FILL); c.drawCircle(target.right * w, target.bottom * h, 6 * d, paint); paint.setStyle(Paint.Style.STROKE);
    }
    if (subject != null) {
      paint.setColor(0xffffffff); paint.setStrokeWidth(2 * d);
      float l = subject.left * w, t = subject.top * h, rt = subject.right * w, b = subject.bottom * h, n = 16 * d;
      for (float x : new float[]{l, rt}) for (float y : new float[]{t, b}) {
        c.drawLine(x, y, x + (x == l ? n : -n), y, paint); c.drawLine(x, y, x, y + (y == t ? n : -n), paint);
      }
    }
    if (pose > 0) drawPose(c, w, h, d);
  }

  // Each pose: polylines in a 100 x 200 box. First pair is the head centre.
  private static final float[][][] FIGURES = {
    {{50,22}, {50,36,50,105}, {50,48,33,75,31,108}, {50,48,67,75,69,108}, {50,105,41,148,39,192}, {50,105,59,148,61,192}},
    {{62,24}, {59,37,45,105}, {57,49,38,68,52,82}, {57,49,75,76,72,108}, {45,105,52,148,44,192}, {45,105,63,142,38,188}},
    {{45,50}, {45,64,48,125}, {46,76,32,102,62,118}, {46,76,64,98,72,118}, {48,125,82,125,80,180}, {48,125,72,138,58,185}},
    {{52,22}, {51,36,49,105}, {50,48,30,78,35,104}, {50,48,70,70,76,98}, {49,105,34,145,18,186}, {49,105,66,145,70,192}},
    {{50,30}, {50,44,50,110}, {50,56,30,70,26,34}, {50,56,66,84,67,115}, {50,110,42,150,40,194}, {50,110,58,150,60,194}},
    {{50,22}, {50,36,50,105}, {50,48,24,75,46,95}, {50,48,76,75,54,95}, {50,105,36,148,32,192}, {50,105,64,148,68,192}}};

  private void drawPose(Canvas c, float w, float h, float d) {
    float[][] f = FIGURES[pose - 1];
    float k = h * .8f / 200, ox = w / 2 - 50 * k, oy = h * .1f;
    paint.setColor(0xaa7fe0c2); paint.setStrokeWidth(4 * d);
    c.drawCircle(ox + f[0][0] * k, oy + f[0][1] * k, 13 * k, paint);
    for (int i = 1; i < f.length; i++) {
      Path p = new Path(); p.moveTo(ox + f[i][0] * k, oy + f[i][1] * k);
      for (int j = 2; j < f[i].length; j += 2) p.lineTo(ox + f[i][j] * k, oy + f[i][j + 1] * k);
      c.drawPath(p, paint);
    }
  }
}
