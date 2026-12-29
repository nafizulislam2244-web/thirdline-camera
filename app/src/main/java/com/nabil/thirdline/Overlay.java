package com.nabil.thirdline;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Grid, level line, pose outline, target frame and preview gestures. */
final class Overlay extends View {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  RectF target, subject;    // 0..1 of this view
  int pose = -1; float roll; boolean grid = true, lined, drawing, matte;
  private float startX, startY, downX, downY;
  private boolean sizing, pinched;
  Runnable onDrawn, onSizing;
  java.util.function.BiConsumer<Float, Float> onTap;
  java.util.function.Consumer<Integer> onSwipe;
  java.util.function.Consumer<Float> onPinch;
  private final ScaleGestureDetector pinch;

  Overlay(Context c) {
    super(c);
    pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
      @Override public boolean onScale(ScaleGestureDetector d) { pinched = true; if (onPinch != null) onPinch.accept(d.getScaleFactor()); return true; }
    });
  }

  /** Swipe changes mode, pinch zooms, tap focuses. In draw mode, drag to draw or resize a frame. */
  @Override public boolean onTouchEvent(MotionEvent e) {
    pinch.onTouchEvent(e);
    float x = Math.max(0, Math.min(1, e.getX() / getWidth())), y = Math.max(0, Math.min(1, e.getY() / getHeight()));
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      startX = downX = x; startY = downY = y; sizing = false; pinched = false;
      if (drawing && target != null) for (float cx : new float[]{target.left, target.right}) for (float cy : new float[]{target.top, target.bottom})
        if (Math.abs(x - cx) < .08f && Math.abs(y - cy) < .06f) {
          startX = cx == target.left ? target.right : target.left; startY = cy == target.top ? target.bottom : target.top;
        }
      return true;
    }
    if (pinched || e.getPointerCount() > 1) return true;
    boolean up = action == MotionEvent.ACTION_UP;
    if (drawing) {
      RectF r = new RectF(Math.min(x, startX), Math.min(y, startY), Math.max(x, startX), Math.max(y, startY));
      if (r.width() > .1f && r.height() > .07f) {
        if (!sizing && onSizing != null) onSizing.run();
        sizing = true; target = r; lined = false; invalidate();
      }
      if (up && sizing && onDrawn != null) onDrawn.run();
    }
    if (up && !sizing) {
      if (!drawing && Math.abs(x - downX) > .18f && Math.abs(y - downY) < .15f) { if (onSwipe != null) onSwipe.accept(x < downX ? 1 : -1); }
      else if (Math.abs(x - downX) < .03f && Math.abs(y - downY) < .03f && onTap != null) onTap.accept(x, y);
    }
    return true;
  }

  @Override protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
    paint.setStyle(Paint.Style.FILL);
    if (matte) {      // 2.39:1 composition guide; the recording itself stays full frame
      float bar = Math.max(0, (h - w / 2.39f) / 2); paint.setColor(0x99000000);
      c.drawRect(0, 0, w, bar, paint); c.drawRect(0, h - bar, w, h, paint);
    }
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeCap(Paint.Cap.ROUND);
    if (grid) {
      paint.setColor(0x40ffffff); paint.setStrokeWidth(d);
      for (int i = 1; i < 3; i++) { c.drawLine(w * i / 3, 0, w * i / 3, h, paint); c.drawLine(0, h * i / 3, w, h * i / 3, paint); }
    }
    paint.setStrokeWidth(2 * d); paint.setColor(Math.abs(roll) < 1.5f ? Ui.ACCENT : 0x66ffffff);
    c.save(); c.rotate(roll, w / 2, h / 2); c.drawLine(w * .42f, h / 2, w * .58f, h / 2, paint); c.restore();
    if (pose >= 0) Poses.draw(c, pose, new RectF(w * .14f, h * .1f, w * .86f, h * .9f), paint, 0xddffffff);
    paint.setStyle(Paint.Style.STROKE);
    if (target != null) {
      paint.setStrokeWidth(2.5f * d); paint.setColor(lined ? 0xff7fe0c2 : Ui.ACCENT);
      c.drawRoundRect(target.left * w, target.top * h, target.right * w, target.bottom * h, 14 * d, 14 * d, paint);
      paint.setStyle(Paint.Style.FILL);
      for (float x : new float[]{target.left, target.right}) for (float y : new float[]{target.top, target.bottom}) c.drawCircle(x * w, y * h, 5 * d, paint);
      paint.setStyle(Paint.Style.STROKE); c.drawCircle(target.centerX() * w, target.centerY() * h, 9 * d, paint);
      paint.setColor(0x88ffffff); c.drawCircle(w / 2, h / 2, 13 * d, paint);
    }
    if (subject != null) { paint.setColor(0xccffffff); paint.setStrokeWidth(d); c.drawRect(subject.left * w, subject.top * h, subject.right * w, subject.bottom * h, paint); }
  }
}
