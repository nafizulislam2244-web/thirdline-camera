package com.nabil.thirdline;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Level line, histogram and focus peaking drawn over the preview. */
final class Assist extends View {
  boolean level, scopes; float roll;
  private final int[] bins = new int[64];
  private Bitmap peaks;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  Assist(Context c) { super(c); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }

  void analyse(Bitmap frame) {
    int w = 180, h = Math.max(3, w * frame.getHeight() / frame.getWidth());
    int[] px = new int[w * h], mark = new int[w * h];
    Bitmap.createScaledBitmap(frame, w, h, true).getPixels(px, 0, w, 0, 0, w, h);
    java.util.Arrays.fill(bins, 0);
    for (int i = 0; i < px.length; i++) px[i] = (77 * (px[i] >> 16 & 255) + 150 * (px[i] >> 8 & 255) + 29 * (px[i] & 255)) >> 8;
    for (int v : px) bins[v >> 2]++;
    for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
      int i = y * w + x;
      if (Math.abs(4 * px[i] - px[i - 1] - px[i + 1] - px[i - w] - px[i + w]) > 70) mark[i] = 0xffff3b30;
    }
    peaks = Bitmap.createBitmap(mark, w, h, Bitmap.Config.ARGB_8888);
    invalidate();
  }

  @Override protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
    if (scopes) {
      if (peaks != null) c.drawBitmap(peaks, null, new RectF(0, 0, w, h), null);
      int max = 1; for (int b : bins) max = Math.max(max, b);
      paint.setColor(0x88000000); c.drawRect(8 * d, 8 * d, 136 * d, 56 * d, paint);
      paint.setColor(Color.WHITE);
      for (int i = 0; i < 64; i++) c.drawRect((8 + i * 2) * d, (56 - 46f * bins[i] / max) * d, (10 + i * 2) * d, 56 * d, paint);
    }
    if (level) {
      paint.setColor(Math.abs(roll) < 1 ? Ui.ACCENT : 0xaaffffff); paint.setStrokeWidth(2 * d);
      c.save(); c.rotate(roll, w / 2, h / 2); c.drawLine(w * .3f, h / 2, w * .7f, h / 2, paint); c.restore();
    }
  }
}
