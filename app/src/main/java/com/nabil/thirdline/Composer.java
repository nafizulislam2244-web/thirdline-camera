package com.nabil.thirdline;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;

/** On-device framing suggestion: keeps the strongest detail and places it near a third. */
final class Composer {
  /** Returns a crop in 0..1 coordinates of the given preview. ratio = width / height. */
  static RectF suggest(Bitmap src, float ratio) {
    int w = 96, h = Math.max(8, Math.round(96f * src.getHeight() / src.getWidth()));
    Bitmap s = Bitmap.createScaledBitmap(src, w, h, true);
    float[][] lum = new float[h][w];
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
      int p = s.getPixel(x, y);
      lum[y][x] = .299f * Color.red(p) + .587f * Color.green(p) + .114f * Color.blue(p);
    }
    double sum = 0, sx = 0, sy = 0;
    for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
      double e = Math.abs(lum[y][x + 1] - lum[y][x - 1]) + Math.abs(lum[y + 1][x] - lum[y - 1][x]);
      e = e * e; sum += e; sx += e * x; sy += e * y;
    }
    float cx = sum > 0 ? (float) (sx / sum) / w : .5f, cy = sum > 0 ? (float) (sy / sum) / h : .5f;
    float imageRatio = (float) src.getWidth() / src.getHeight();
    float cw = .7f, ch = cw * imageRatio / ratio;
    if (ch > .9f) { ch = .9f; cw = ch * ratio / imageRatio; }
    float px = cx < .45f ? 1f / 3 : cx > .55f ? 2f / 3 : .5f;
    float py = cy < .45f ? 1f / 3 : cy > .55f ? 2f / 3 : .5f;
    float left = Math.max(0, Math.min(1 - cw, cx - px * cw));
    float top = Math.max(0, Math.min(1 - ch, cy - py * ch));
    return new RectF(left, top, left + cw, top + ch);
  }
}
