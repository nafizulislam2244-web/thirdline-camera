package com.nabil.thirdline;

import android.graphics.*;
import java.util.Random;
import java.util.stream.IntStream;

/** Film looks, adjustments and print borders. */
final class Develop {
  static final String[] LOOKS = {"Original", "Warm Days", "Cool Mist", "Faded", "Punchy", "Mono", "Sepia"};
  // exposure, contrast, saturation, warmth, tint, fade, grain, vignette (-100..100)
  static final int[][] PRESETS = {
    {0,0,0,0,0,0,0,0}, {5,8,5,35,5,15,15,20}, {0,-5,-15,-35,0,20,10,10}, {5,-20,-25,10,0,55,25,0},
    {0,30,30,0,0,0,0,25}, {0,25,-100,0,0,5,30,30}, {0,5,-100,55,5,25,25,35}};
  static final String[] SLIDERS = {"Exposure", "Contrast", "Saturation", "Warmth", "Tint", "Fade", "Grain", "Vignette"};
  static final String[] FRAMES = {"No frame", "White", "Paper", "Black", "Film strip", "Specs"};

  static final String[] BANDS = {"Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta"};
  private static final float[] HUES = {0, 30, 60, 120, 180, 240, 280, 320, 360};

  /** Curve channels (all, red, green, blue) and hue/saturation/lightness per colour band. */
  static final class Tone {
    final float[][] curves = new float[4][5];
    final int[][] hsl = new int[8][3];
    Lut lut; Bitmap mask; int blur;
    Tone() { reset(); }
    void reset() {
      for (float[] c : curves) for (int i = 0; i < 5; i++) c[i] = i / 4f;
      for (int[] band : hsl) java.util.Arrays.fill(band, 0);
    }
    boolean curved() { for (float[] c : curves) for (int i = 0; i < 5; i++) if (Math.abs(c[i] - i / 4f) > .001f) return true; return false; }
    boolean mixed() { for (int[] b : hsl) if (b[0] != 0 || b[1] != 0 || b[2] != 0) return true; return false; }
  }

  /** Smooth monotone interpolation through five evenly spaced points. */
  static int[] curve(float[] y) {
    float[] d = new float[4], m = new float[5];
    for (int i = 0; i < 4; i++) d[i] = (y[i + 1] - y[i]) * 4;
    m[0] = d[0]; m[4] = d[3];
    for (int i = 1; i < 4; i++) m[i] = d[i - 1] * d[i] <= 0 ? 0 : 2 * d[i - 1] * d[i] / (d[i - 1] + d[i]);
    int[] lut = new int[256];
    for (int x = 0; x < 256; x++) {
      int i = Math.min(3, x * 4 / 255);
      float t = x / 255f * 4 - i, t2 = t * t, t3 = t2 * t;
      float v = (2 * t3 - 3 * t2 + 1) * y[i] + (t3 - 2 * t2 + t) * m[i] / 4 + (-2 * t3 + 3 * t2) * y[i + 1] + (t3 - t2) * m[i + 1] / 4;
      lut[x] = Math.max(0, Math.min(255, Math.round(v * 255)));
    }
    return lut;
  }

  private static void grade(Bitmap bitmap, Tone tone) {
    boolean curved = tone.curved(), mixed = tone.mixed();
    Lut lut = tone.lut;
    if (!curved && !mixed && lut == null) return;
    int w = bitmap.getWidth(), h = bitmap.getHeight();
    int[] px = new int[w * h]; bitmap.getPixels(px, 0, w, 0, 0, w, h);
    int[] all = curve(tone.curves[0]);
    int[][] rgb = new int[3][256];
    for (int c = 0; c < 3; c++) { int[] one = curve(tone.curves[c + 1]); for (int i = 0; i < 256; i++) rgb[c][i] = one[all[i]]; }
    // Per-degree adjustments, blended between neighbouring bands.
    float[][] shift = new float[361][3];
    for (int deg = 0; deg <= 360; deg++) {
      int b = 0; while (b < 7 && deg >= HUES[b + 1]) b++;
      float t = Math.min(1, (deg - HUES[b]) / (HUES[b + 1] - HUES[b]));
      for (int k = 0; k < 3; k++) shift[deg][k] = tone.hsl[b][k] * (1 - t) + tone.hsl[(b + 1) % 8][k] * t;
    }
    IntStream.range(0, h).parallel().forEach(y -> {
      float[] hsv = new float[3];
      for (int i = y * w; i < (y + 1) * w; i++) {
        int p = px[i], r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
        if (curved) { r = rgb[0][r]; g = rgb[1][g]; b = rgb[2][b]; }
        int out = (p & 0xff000000) | r << 16 | g << 8 | b;
        if (mixed) {
          Color.RGBToHSV(r, g, b, hsv);
          float[] a = shift[(int) hsv[0]];
          float colour = Math.min(1, hsv[1] * 2.5f);   // leave greys alone
          hsv[0] = (hsv[0] + a[0] * .3f * colour + 360) % 360;
          hsv[1] = Math.max(0, Math.min(1, hsv[1] * (1 + a[1] / 100f * colour)));
          hsv[2] = Math.max(0, Math.min(1, hsv[2] * (1 + a[2] / 200f * colour)));
          out = Color.HSVToColor(p >>> 24, hsv);
        }
        px[i] = lut == null ? out : lut.apply(out);
      }
    });
    bitmap.setPixels(px, 0, w, 0, 0, w, h);
  }

  /** Soft background, sharp person. */
  private static Bitmap portrait(Bitmap src, Bitmap mask, int amount) {
    int w = src.getWidth(), h = src.getHeight();
    float k = 1 + amount / 100f * Math.max(w, h) / 90f;
    Bitmap tiny = Bitmap.createScaledBitmap(src, Math.max(1, Math.round(w / k)), Math.max(1, Math.round(h / k)), true);
    Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
    Rect all = new Rect(0, 0, w, h);
    c.drawBitmap(tiny, null, all, smooth);
    Bitmap person = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas p = new Canvas(person);
    p.drawBitmap(src, 0, 0, null);
    Paint keep = new Paint(Paint.FILTER_BITMAP_FLAG);
    keep.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    p.drawBitmap(mask, null, all, keep);
    c.drawBitmap(person, 0, 0, null);
    return out;
  }

  static Bitmap render(Bitmap src, int[] v, Tone tone, int frame, String date, String specs) {
    if (tone.blur > 0 && tone.mask != null) src = portrait(src, tone.mask, tone.blur);
    int w = src.getWidth(), h = src.getHeight();
    Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
    ColorMatrix m = new ColorMatrix(); m.setSaturation(1 + v[2] / 100f);
    float gain = (float) Math.pow(2, v[0] / 100f), k = 1 + v[1] / 200f, fade = v[5] * .6f;
    float scale = gain * k * (1 - fade / 255f), shift = 128 * (1 - k) + fade;
    m.postConcat(new ColorMatrix(new float[]{
        scale,0,0,0, shift + v[3] * .3f,
        0,scale,0,0, shift - v[4] * .3f,
        0,0,scale,0, shift - v[3] * .3f,
        0,0,0,1,0}));
    p.setColorFilter(new ColorMatrixColorFilter(m));
    c.drawBitmap(src, 0, 0, p);
    grade(out, tone);
    if (v[7] > 0) {
      Paint shade = new Paint();
      shade.setShader(new RadialGradient(w / 2f, h / 2f, (float) Math.hypot(w, h) / 2,
          new int[]{0, 0, Color.argb(v[7] * 2, 0, 0, 0)}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, shade);
    }
    if (v[6] > 0) {
      Random r = new Random(7);
      int[] noise = new int[256 * 256];
      for (int i = 0; i < noise.length; i++) {
        int g = r.nextBoolean() ? 255 : 0;
        noise[i] = Color.argb(r.nextInt(1 + v[6]), g, g, g);
      }
      Paint grain = new Paint();
      grain.setShader(new BitmapShader(Bitmap.createBitmap(noise, 256, 256, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
      c.drawRect(0, 0, w, h, grain);
    }
    float unit = Math.min(w, h);
    Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    if (date != null) {
      text.setColor(0xffff9a3c); text.setTypeface(Typeface.MONOSPACE); text.setTextSize(unit * .04f);
      text.setTextAlign(Paint.Align.RIGHT); text.setShadowLayer(4, 0, 0, 0x99000000);
      c.drawText(date, w - unit * .05f, h - unit * .05f, text);
      text.clearShadowLayer();
    }
    if (frame == 0) return out;
    int side = Math.round(unit * .05f), bottom = frame == 5 ? Math.round(unit * .14f) : side;
    int color = frame == 2 ? 0xfff1e9d8 : frame == 3 || frame == 4 ? 0xff0b0b0b : 0xffffffff;
    Bitmap framed = Bitmap.createBitmap(w + side * 2, h + side + bottom, Bitmap.Config.ARGB_8888);
    Canvas f = new Canvas(framed);
    f.drawColor(color); f.drawBitmap(out, side, side, null);
    if (frame == 4) {
      Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG); hole.setColor(0xffdddddd);
      for (float y = side; y < h; y += side * 1.6f) {
        f.drawRoundRect(side * .25f, y, side * .75f, y + side * .7f, side * .1f, side * .1f, hole);
        f.drawRoundRect(framed.getWidth() - side * .75f, y, framed.getWidth() - side * .25f, y + side * .7f, side * .1f, side * .1f, hole);
      }
    }
    if (frame == 5) {
      text.setColor(0xff222222); text.setTextAlign(Paint.Align.CENTER); text.setTextSize(unit * .032f);
      f.drawText("THIRDLINE" + (specs.isEmpty() ? "" : "  ·  " + specs), framed.getWidth() / 2f, h + side + bottom * .6f, text);
    }
    return framed;
  }
}
