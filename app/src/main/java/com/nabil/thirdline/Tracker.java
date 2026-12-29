package com.nabil.thirdline;

import android.graphics.Bitmap;
import android.graphics.RectF;

/** Follows the picked subject between frames by matching a small grey patch. */
final class Tracker {
  private static final int W = 120, N = 16;
  private float[] patch;           // N x N samples, zero mean
  private float bw, bh, cx, cy;    // box size and centre in grey-image pixels
  private int h;
  int lost;

  private float[] grey(Bitmap b) {
    h = Math.max(N, Math.round((float) W * b.getHeight() / b.getWidth()));
    Bitmap s = Bitmap.createScaledBitmap(b, W, h, true);
    int[] px = new int[W * h]; s.getPixels(px, 0, W, 0, 0, W, h);
    float[] g = new float[px.length];
    for (int i = 0; i < px.length; i++) g[i] = .299f * (px[i] >> 16 & 255) + .587f * (px[i] >> 8 & 255) + .114f * (px[i] & 255);
    return g;
  }

  private float[] sample(float[] g, float x, float y, float w, float ht) {
    float[] out = new float[N * N]; float mean = 0;
    for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) {
      int px = Math.max(0, Math.min(W - 1, Math.round(x - w / 2 + w * (i + .5f) / N)));
      int py = Math.max(0, Math.min(h - 1, Math.round(y - ht / 2 + ht * (j + .5f) / N)));
      mean += out[j * N + i] = g[py * W + px];
    }
    mean /= out.length;
    for (int i = 0; i < out.length; i++) out[i] -= mean;
    return out;
  }

  private static float match(float[] a, float[] b) {
    float ab = 0, aa = 0, bb = 0;
    for (int i = 0; i < a.length; i++) { ab += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i]; }
    return aa < 1 || bb < 1 ? 0 : (float) (ab / Math.sqrt(aa * bb));
  }

  /** box is in 0..1 of the frame. */
  void lock(Bitmap frame, RectF box) {
    float[] g = grey(frame);
    bw = Math.max(10, box.width() * W); bh = Math.max(10, box.height() * h);
    cx = box.centerX() * W; cy = box.centerY() * h;
    patch = sample(g, cx, cy, bw, bh); lost = 0;
  }

  boolean locked() { return patch != null; }
  void clear() { patch = null; }

  /** Returns the subject box in 0..1, or null when it can't be found in this frame. */
  RectF update(Bitmap frame) {
    if (patch == null) return null;
    float[] g = grey(frame);
    float best = -1, bx = cx, by = cy;
    for (int dy = -12; dy <= 12; dy += 2) for (int dx = -12; dx <= 12; dx += 2) {
      float score = match(patch, sample(g, cx + dx, cy + dy, bw, bh));
      if (score > best) { best = score; bx = cx + dx; by = cy + dy; }
    }
    if (best < .5f) { lost++; return null; }
    lost = 0; cx = bx; cy = by;
    if (best > .8f) {                     // adapt slowly to changes in angle and light
      float[] now = sample(g, cx, cy, bw, bh);
      for (int i = 0; i < patch.length; i++) patch[i] = patch[i] * .9f + now[i] * .1f;
    }
    return new RectF((cx - bw / 2) / W, (cy - bh / 2) / h, (cx + bw / 2) / W, (cy + bh / 2) / h);
  }
}
