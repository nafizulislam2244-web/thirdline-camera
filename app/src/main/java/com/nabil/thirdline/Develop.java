package com.nabil.thirdline;

import android.graphics.*;
import java.util.Random;
import java.util.stream.IntStream;

/** The darkroom: tone, colour, film effects, portrait blur and print borders. */
final class Develop {
  // Indexes into the settings array.
  static final int EXPOSURE = 0, CONTRAST = 1, HIGHLIGHTS = 2, SHADOWS = 3, WHITES = 4, BLACKS = 5, TEMPERATURE = 6, TINT = 7, FADE = 8,
      SATURATION = 9, GRAIN = 10, VIGNETTE = 11, HALATION = 12, GLOW = 13, LEAK = 14, SCRATCHES = 15, DUST = 16, MOTION = 17,
      SHADOW_HUE = 18, SHADOW_AMT = 19, MID_HUE = 20, MID_AMT = 21, HIGH_HUE = 22, HIGH_AMT = 23,
      RED_HUE = 24, RED_SAT = 25, GREEN_HUE = 26, GREEN_SAT = 27, BLUE_HUE = 28, BLUE_SAT = 29, MARGIN = 30, FOOT = 31, COUNT = 32;
  static final String[] NAMES = {"Exposure", "Contrast", "Highlights", "Shadows", "Whites", "Blacks", "Temperature", "Tint", "Fade",
      "Saturation", "Grain", "Vignette", "Halation", "Glow", "Light leak", "Scratches", "Dust", "Motion blur",
      "Shadow hue", "Shadow tint", "Mid hue", "Mid tint", "High hue", "High tint",
      "Red hue", "Red sat", "Green hue", "Green sat", "Blue hue", "Blue sat", "Margin", "Bottom"};
  static int min(int i) { return i >= GRAIN && i <= HIGH_AMT || i == FADE || i >= MARGIN ? 0 : -100; }
  static int max(int i) { return i == SHADOW_HUE || i == MID_HUE || i == HIGH_HUE ? 360 : 100; }

  static final String[] LOOKS = {"Original", "Vintage", "Analog", "Cinema", "Retro", "B&W", "Natural film", "CCD", "Y2K"};
  private static final int[][][] LOOK_VALUES = {
    {},
    {{CONTRAST,-8},{FADE,30},{TEMPERATURE,30},{SATURATION,-18},{GRAIN,22},{VIGNETTE,30},{DUST,25}},
    {{CONTRAST,8},{HIGHLIGHTS,-25},{SHADOWS,15},{TEMPERATURE,12},{GRAIN,35},{HALATION,35},{FADE,10}},
    {{CONTRAST,18},{HIGHLIGHTS,-20},{SATURATION,-8},{SHADOW_HUE,190},{SHADOW_AMT,35},{HIGH_HUE,35},{HIGH_AMT,30},{VIGNETTE,22},{GLOW,15}},
    {{FADE,20},{TEMPERATURE,22},{TINT,10},{SATURATION,15},{LEAK,55},{GRAIN,18}},
    {{SATURATION,-100},{CONTRAST,28},{BLACKS,-10},{GRAIN,28},{VIGNETTE,25}},
    {{CONTRAST,6},{HIGHLIGHTS,-15},{SHADOWS,10},{SATURATION,6},{TEMPERATURE,6},{GRAIN,8}},
    {{EXPOSURE,10},{CONTRAST,22},{TEMPERATURE,-12},{SATURATION,18},{GRAIN,20},{GLOW,20},{WHITES,20}},
    {{EXPOSURE,12},{TINT,22},{TEMPERATURE,-18},{SATURATION,28},{GLOW,45},{FADE,8},{HIGH_HUE,310},{HIGH_AMT,30}}};
  static int[] look(int i) {
    int[] v = new int[COUNT];
    for (int[] pair : LOOK_VALUES[i]) v[pair[0]] = pair[1];
    return v;
  }

  static final String[] STYLES = {"Standard", "Rich contrast", "Vibrant", "Warm", "Cool", "Golden", "Rose", "Muted", "Mono", "Noir"};
  // saturation, contrast, red gain, green gain, blue gain
  private static final float[][] STYLE = {{1,1,1,1,1}, {1.05f,1.18f,1,1,1}, {1.35f,1.05f,1,1,1}, {1.02f,1,1.07f,1.01f,.92f},
      {1,1,.93f,1,1.08f}, {1.1f,1.03f,1.1f,1.02f,.86f}, {1,1,1.07f,.96f,1.01f}, {.65f,.9f,1,1,1}, {0,1.02f,1,1,1}, {0,1.35f,1,1,1}};
  static ColorMatrix styleMatrix(int style, int tone, int warmth) {
    float[] s = STYLE[style];
    float k = s[1] * (1 + tone / 300f), w = warmth / 100f * .12f, shift = 128 * (1 - k);
    ColorMatrix m = new ColorMatrix(); m.setSaturation(s[0]);
    m.postConcat(new ColorMatrix(new float[]{
        k * (s[2] + w),0,0,0,shift, 0,k * s[3],0,0,shift, 0,0,k * (s[4] - w),0,shift, 0,0,0,1,0}));
    return m;
  }

  static final String[] FRAMES = {"No frame", "White", "Black", "Paper", "Negative", "Film strip", "Specs"};
  static final String[] BOKEH = {"Soft", "Round", "Hexagon", "Anamorphic", "Swirl"};
  static final String[] BANDS = {"Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta"};
  private static final float[] HUES = {0, 30, 60, 120, 180, 240, 280, 320, 360};

  /** Curve channels (all, red, green, blue) and hue/saturation/lightness per colour band. */
  static final class Tone {
    final float[][] curves = new float[4][5];
    final int[][] hsl = new int[8][3];
    Lut lut; Bitmap mask; int blur, beauty, bokeh, style, styleTone, styleWarmth; java.util.List<RectF> faces;
    Tone() { reset(); }
    void reset() {
      for (float[] c : curves) for (int i = 0; i < 5; i++) c[i] = i / 4f;
      for (int[] band : hsl) java.util.Arrays.fill(band, 0);
    }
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

  private static int clamp(float v) { return v < 0 ? 0 : v > 255 ? 255 : (int) v; }

  /** One pass over every pixel: light, temperature, calibration, curves, mixer, grading, LUT. */
  private static void grade(Bitmap bitmap, int[] v, Tone tone) {
    int w = bitmap.getWidth(), h = bitmap.getHeight();
    int[] all = curve(tone.curves[0]);
    int[][] rgb = new int[3][256];
    float gain = (float) Math.pow(2, v[EXPOSURE] / 100f), contrast = 1 + v[CONTRAST] / 200f;
    float[] warm = {v[TEMPERATURE] * .3f, -v[TINT] * .3f, -v[TEMPERATURE] * .3f};
    for (int c = 0; c < 3; c++) {
      int[] one = curve(tone.curves[c + 1]);
      for (int i = 0; i < 256; i++) {
        float x = i / 255f * gain;
        float dark = (1 - Math.min(1, x)) * (1 - Math.min(1, x));
        x += v[SHADOWS] / 100f * .9f * x * dark + v[HIGHLIGHTS] / 100f * .9f * Math.max(0, x - .3f) * x * Math.max(0, 1.15f - x);
        x += v[WHITES] / 100f * .2f * x * x * x + v[BLACKS] / 100f * .2f * dark;
        x = (x - .5f) * contrast + .5f;
        float fade = v[FADE] / 100f * .25f; x = x * (1 - fade) + fade;
        rgb[c][i] = one[all[clamp(x * 255 + warm[c])]];
      }
    }
    boolean mixed = tone.mixed();
    float[][] shift = new float[361][3];
    for (int deg = 0; deg <= 360; deg++) {
      int b = 0; while (b < 7 && deg >= HUES[b + 1]) b++;
      float t = Math.min(1, (deg - HUES[b]) / (HUES[b + 1] - HUES[b]));
      for (int k = 0; k < 3; k++) shift[deg][k] = tone.hsl[b][k] * (1 - t) + tone.hsl[(b + 1) % 8][k] * t;
    }
    // Camera calibration: a 3x3 mix of the primaries. Grey stays grey.
    float[][] cal = {{1,0,0},{0,1,0},{0,0,1}};
    for (int p = 0; p < 3; p++) {
      float hue = v[RED_HUE + p * 2] / 100f * .3f, sat = v[RED_SAT + p * 2] / 100f * .3f;
      cal[p][p] += sat; cal[p][(p + 1) % 3] -= sat / 2; cal[p][(p + 2) % 3] -= sat / 2;
      cal[(p + 1) % 3][p] += hue; cal[(p + 1) % 3][(p + 1) % 3] -= hue;
    }
    boolean calibrated = false; for (int i = RED_HUE; i <= BLUE_SAT; i++) calibrated |= v[i] != 0;
    boolean calib = calibrated;
    float[][] tint = new float[3][3];
    for (int z = 0; z < 3; z++) {
      int c = Color.HSVToColor(new float[]{v[SHADOW_HUE + z * 2] % 360, 1, 1});
      float r = Color.red(c), g = Color.green(c), b = Color.blue(c), grey = .299f * r + .587f * g + .114f * b, a = v[SHADOW_AMT + z * 2] / 100f * .22f;
      tint[z][0] = (r - grey) * a; tint[z][1] = (g - grey) * a; tint[z][2] = (b - grey) * a;
    }
    boolean graded = v[SHADOW_AMT] != 0 || v[MID_AMT] != 0 || v[HIGH_AMT] != 0;
    float saturation = 1 + v[SATURATION] / 100f;
    Lut lut = tone.lut;
    IntStream.range(0, h).parallel().forEach(y -> {
      int[] row = new int[w]; float[] hsv = new float[3];
      bitmap.getPixels(row, 0, w, 0, y, w, 1);
      for (int i = 0; i < w; i++) {
        int p = row[i];
        float r = rgb[0][p >> 16 & 255], g = rgb[1][p >> 8 & 255], b = rgb[2][p & 255];
        if (calib) {
          float nr = cal[0][0] * r + cal[0][1] * g + cal[0][2] * b, ng = cal[1][0] * r + cal[1][1] * g + cal[1][2] * b;
          b = cal[2][0] * r + cal[2][1] * g + cal[2][2] * b; r = nr; g = ng;
        }
        float grey = .299f * r + .587f * g + .114f * b;
        r = grey + (r - grey) * saturation; g = grey + (g - grey) * saturation; b = grey + (b - grey) * saturation;
        if (graded) {
          float l = Math.max(0, Math.min(1, grey / 255)), s = (1 - l) * (1 - l), hi = l * l, mid = 2 * l * (1 - l);
          r += tint[0][0] * s + tint[1][0] * mid + tint[2][0] * hi;
          g += tint[0][1] * s + tint[1][1] * mid + tint[2][1] * hi;
          b += tint[0][2] * s + tint[1][2] * mid + tint[2][2] * hi;
        }
        int out = 0xff000000 | clamp(r) << 16 | clamp(g) << 8 | clamp(b);
        if (mixed) {
          Color.colorToHSV(out, hsv);
          float[] a = shift[(int) hsv[0]];
          float colour = Math.min(1, hsv[1] * 2.5f);
          hsv[0] = (hsv[0] + a[0] * .3f * colour + 360) % 360;
          hsv[1] = Math.max(0, Math.min(1, hsv[1] * (1 + a[1] / 100f * colour)));
          hsv[2] = Math.max(0, Math.min(1, hsv[2] * (1 + a[2] / 200f * colour)));
          out = Color.HSVToColor(hsv);
        }
        row[i] = lut == null ? out : lut.apply(out);
      }
      bitmap.setPixels(row, 0, w, 0, y, w, 1);
    });
  }

  /** Gentle skin smoothing inside detected faces, only on skin-coloured pixels. */
  private static Bitmap smooth(Bitmap src, java.util.List<RectF> faces, int amount) {
    Bitmap out = src.copy(Bitmap.Config.ARGB_8888, true);
    for (RectF f : faces) {
      int x = Math.max(0, (int) (f.left * src.getWidth())), y = Math.max(0, (int) (f.top * src.getHeight()));
      int w = Math.min(src.getWidth() - x, (int) (f.width() * src.getWidth())), h = Math.min(src.getHeight() - y, (int) (f.height() * src.getHeight()));
      if (w < 16 || h < 16) continue;
      Bitmap face = Bitmap.createBitmap(src, x, y, w, h);
      Bitmap soft = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(face, Math.max(8, w / 6), Math.max(8, h / 6), true), w, h, true);
      int[] a = new int[w * h], b = new int[w * h];
      face.getPixels(a, 0, w, 0, 0, w, h); soft.getPixels(b, 0, w, 0, 0, w, h);
      for (int i = 0; i < a.length; i++) {
        int r = a[i] >> 16 & 255, g = a[i] >> 8 & 255, bl = a[i] & 255;
        if (!(r > 60 && r > g && g >= bl * .8f && r - bl > 15)) continue;
        float dx = (i % w - w / 2f) / (w / 2f), dy = (i / w - h / 2f) / (h / 2f);
        float k = amount / 100f * .8f * Math.max(0, 1 - (dx * dx + dy * dy));
        int sr = b[i] >> 16 & 255, sg = b[i] >> 8 & 255, sb = b[i] & 255;
        a[i] = 0xff000000 | (int) (r + (sr - r) * k) << 16 | (int) (g + (sg - g) * k) << 8 | (int) (bl + (sb - bl) * k);
      }
      out.setPixels(a, 0, w, x, y, w, h);
    }
    return out;
  }

  /** Blurs the background with a shaped aperture and keeps the masked person sharp. */
  private static Bitmap portrait(Bitmap src, Bitmap mask, int amount, int style) {
    int w = src.getWidth(), h = src.getHeight();
    float k = Math.min(1, 480f / Math.max(w, h));
    int sw = Math.max(2, Math.round(w * k)), sh = Math.max(2, Math.round(h * k));
    Bitmap tiny = Bitmap.createScaledBitmap(src, sw, sh, true);
    float radius = Math.max(1, amount / 100f * Math.max(sw, sh) / 32f);
    java.util.List<float[]> taps = new java.util.ArrayList<>();
    int rings = 5;
    for (int ring = 0; ring <= rings; ring++) {
      int n = ring == 0 ? 1 : ring * 6;
      for (int i = 0; i < n; i++) {
        double a = 2 * Math.PI * i / n;
        float d = radius * ring / rings;
        if (style == 2) d *= (float) (Math.cos(Math.PI / 6) / Math.cos((a % (Math.PI / 3)) - Math.PI / 6));
        float x = (float) Math.cos(a) * d, y = (float) Math.sin(a) * d;
        if (style == 3) { x *= .55f; y *= 1.45f; }
        taps.add(new float[]{x, y});
      }
    }
    int[] in = new int[sw * sh], out = new int[sw * sh];
    tiny.getPixels(in, 0, sw, 0, 0, sw, sh);
    boolean shaped = style != 0;
    IntStream.range(0, sh).parallel().forEach(y -> {
      for (int x = 0; x < sw; x++) {
        float r = 0, g = 0, b = 0, total = 0, cos = 1, sin = 0, stretch = 1;
        if (style == 4) {   // swirl: rotate the aperture around the centre and flatten it outwards
          float dx = x - sw / 2f, dy = y - sh / 2f, dist = (float) Math.hypot(dx, dy) + .001f;
          cos = dx / dist; sin = dy / dist; stretch = 1 - .75f * Math.min(1, dist / (Math.max(sw, sh) * .55f));
        }
        for (float[] t : taps) {
          float tx = t[0], ty = t[1];
          if (style == 4) { float a = tx * stretch, c = ty * 1.3f; tx = a * cos - c * sin; ty = a * sin + c * cos; }
          int p = in[Math.max(0, Math.min(sh - 1, y + Math.round(ty))) * sw + Math.max(0, Math.min(sw - 1, x + Math.round(tx)))];
          int pr = p >> 16 & 255, pg = p >> 8 & 255, pb = p & 255;
          float weight = 1;
          if (shaped) { float l = (pr + pg + pb) / 765f; weight += 6 * l * l * l * l; }   // bright points bloom into discs
          r += pr * weight; g += pg * weight; b += pb * weight; total += weight;
        }
        out[y * sw + x] = 0xff000000 | (int) (r / total) << 16 | (int) (g / total) << 8 | (int) (b / total);
      }
    });
    Bitmap result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(result);
    Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
    Rect all = new Rect(0, 0, w, h);
    c.drawBitmap(Bitmap.createBitmap(out, sw, sh, Bitmap.Config.ARGB_8888), null, all, smooth);
    int layer = c.saveLayer(0, 0, w, h, null);
    c.drawBitmap(src, 0, 0, null);
    Paint keep = new Paint(Paint.FILTER_BITMAP_FLAG);
    keep.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    c.drawBitmap(mask, null, all, keep);
    c.restoreToCount(layer);
    return result;
  }

  /** Halation (red bleed) and glow (soft bloom) from the bright parts only. */
  private static void bloom(Bitmap out, int amount, boolean red) {
    if (amount == 0) return;
    int w = out.getWidth(), h = out.getHeight();
    int sw = Math.max(2, w / 12), sh = Math.max(2, h / 12);
    Bitmap small = Bitmap.createScaledBitmap(out, sw, sh, true).copy(Bitmap.Config.ARGB_8888, true);
    int[] px = new int[sw * sh]; small.getPixels(px, 0, sw, 0, 0, sw, sh);
    for (int i = 0; i < px.length; i++) {
      int r = px[i] >> 16 & 255, g = px[i] >> 8 & 255, b = px[i] & 255;
      float k = Math.max(0, (.299f * r + .587f * g + .114f * b - 165) / 90);
      px[i] = red ? Color.rgb(clamp(r * k), clamp(g * k * .3f), clamp(b * k * .1f)) : Color.rgb(clamp(r * k), clamp(g * k), clamp(b * k));
    }
    small.setPixels(px, 0, sw, 0, 0, sw, sh);
    Bitmap soft = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(small, Math.max(2, sw / 3), Math.max(2, sh / 3), true), sw, sh, true);
    Paint p = new Paint(Paint.FILTER_BITMAP_FLAG); p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN)); p.setAlpha(clamp(amount * 2.55f));
    new Canvas(out).drawBitmap(soft, null, new Rect(0, 0, w, h), p);
  }

  private static void effects(Bitmap out, int[] v) {
    int w = out.getWidth(), h = out.getHeight();
    Canvas c = new Canvas(out);
    float unit = Math.min(w, h);
    if (v[MOTION] > 0) {
      Bitmap copy = out.copy(Bitmap.Config.ARGB_8888, false);
      Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
      for (int i = 1; i <= 10; i++) { p.setAlpha(255 / (i + 1)); c.drawBitmap(copy, v[MOTION] / 100f * unit * .06f * (i / 10f - .5f), 0, p); }
    }
    bloom(out, v[HALATION], true);
    bloom(out, v[GLOW], false);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    if (v[LEAK] > 0) {
      p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
      p.setShader(new RadialGradient(w * .95f, h * .2f, unit * .9f, Color.argb(clamp(v[LEAK] * 2.2f), 255, 110, 30), 0, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, p);
      p.setShader(new RadialGradient(0, h * .85f, unit * .65f, Color.argb(clamp(v[LEAK] * 1.6f), 255, 40, 80), 0, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, p);
      p.setShader(null); p.setXfermode(null);
    }
    if (v[VIGNETTE] > 0) {
      p.setShader(new RadialGradient(w / 2f, h / 2f, (float) Math.hypot(w, h) / 2,
          new int[]{0, 0, Color.argb(v[VIGNETTE] * 2, 0, 0, 0)}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, p); p.setShader(null);
    }
    if (v[GRAIN] > 0) {
      Random r = new Random(7);
      int[] noise = new int[256 * 256];
      for (int i = 0; i < noise.length; i++) { int g = r.nextBoolean() ? 255 : 0; noise[i] = Color.argb(r.nextInt(1 + v[GRAIN]), g, g, g); }
      Paint grain = new Paint(Paint.FILTER_BITMAP_FLAG);
      BitmapShader shader = new BitmapShader(Bitmap.createBitmap(noise, 256, 256, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
      Matrix m = new Matrix(); float size = Math.max(.5f, unit / 1100); m.setScale(size, size); shader.setLocalMatrix(m);
      grain.setShader(shader); c.drawRect(0, 0, w, h, grain);
    }
    Random r = new Random(11);
    if (v[SCRATCHES] > 0) {
      p.setStyle(Paint.Style.STROKE); p.setColor(Color.argb(150, 255, 255, 255));
      for (int i = 0; i < v[SCRATCHES] / 7; i++) {
        p.setStrokeWidth(unit * (.0005f + r.nextFloat() * .001f));
        float x = r.nextFloat() * w, y = r.nextFloat() * h * .6f;
        c.drawLine(x, y, x + (r.nextFloat() - .5f) * unit * .03f, y + r.nextFloat() * h * .5f, p);
      }
      p.setStyle(Paint.Style.FILL);
    }
    for (int i = 0; i < v[DUST] * 3; i++) {
      p.setColor(r.nextBoolean() ? 0xb0ffffff : 0x90000000);
      c.drawCircle(r.nextFloat() * w, r.nextFloat() * h, unit * (.0006f + r.nextFloat() * r.nextFloat() * .0045f), p);
    }
  }

  static Bitmap render(Bitmap src, int[] v, Tone tone, int frame, String date, String specs) {
    if (tone.beauty > 0 && tone.faces != null) src = smooth(src, tone.faces, tone.beauty);
    if (tone.blur > 0 && tone.mask != null) src = portrait(src, tone.mask, tone.blur, tone.bokeh);
    int w = src.getWidth(), h = src.getHeight();
    Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
    p.setColorFilter(new ColorMatrixColorFilter(styleMatrix(tone.style, tone.styleTone, tone.styleWarmth)));
    new Canvas(out).drawBitmap(src, 0, 0, p);
    grade(out, v, tone);
    effects(out, v);
    Canvas c = new Canvas(out);
    float unit = Math.min(w, h);
    Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    if (date != null) {
      text.setColor(0xffff9a3c); text.setTypeface(Typeface.MONOSPACE); text.setTextSize(unit * .04f);
      text.setTextAlign(Paint.Align.RIGHT); text.setShadowLayer(4, 0, 0, 0x99000000);
      c.drawText(date, w - unit * .05f, h - unit * .05f, text);
      text.clearShadowLayer();
    }
    if (frame == 0) return out;
    int side = Math.round(unit * (.015f + v[MARGIN] / 100f * .11f));
    if (frame == 5) side = Math.max(side, Math.round(unit * .07f));
    int bottom = side + Math.round(unit * v[FOOT] / 100f * .2f) + (frame == 6 ? Math.round(unit * .1f) : 0);
    int color = frame == 1 || frame == 6 ? 0xffffffff : frame == 3 ? 0xfff1e9d8 : frame == 4 ? 0xff1b0d06 : 0xff0b0b0b;
    Bitmap framed = Bitmap.createBitmap(w + side * 2, h + side + bottom, Bitmap.Config.ARGB_8888);
    Canvas f = new Canvas(framed);
    f.drawColor(color);
    if (frame == 3) {       // paper fibre
      Random r = new Random(3); Paint fibre = new Paint();
      for (int i = 0; i < 4000; i++) { fibre.setColor(r.nextBoolean() ? 0x22000000 : 0x33ffffff);
        f.drawCircle(r.nextFloat() * framed.getWidth(), r.nextFloat() * framed.getHeight(), unit * .0015f, fibre); }
    }
    f.drawBitmap(out, side, side, null);
    if (frame == 4) {       // orange-brown negative rebate with edge markings
      text.setColor(0xffe8862e); text.setTypeface(Typeface.MONOSPACE); text.setTextAlign(Paint.Align.LEFT); text.setTextSize(side * .5f);
      f.drawText("THIRDLINE 400    ▶ 24A    " + date(date), side, h + side + Math.min(bottom * .65f, side * .75f), text);
    }
    if (frame == 4 || frame == 5) {
      Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG); hole.setColor(0xffdddddd);
      for (float y = side; y < h; y += Math.max(side * 1.6f, unit * .05f)) {
        f.drawRoundRect(side * .25f, y, side * .7f, y + side * .6f, side * .1f, side * .1f, hole);
        f.drawRoundRect(framed.getWidth() - side * .7f, y, framed.getWidth() - side * .25f, y + side * .6f, side * .1f, side * .1f, hole);
      }
    }
    if (frame == 6) {
      text.setColor(0xff222222); text.setTextAlign(Paint.Align.CENTER); text.setTextSize(unit * .032f);
      f.drawText("THIRDLINE" + (specs.isEmpty() ? "" : "  ·  " + specs), framed.getWidth() / 2f, h + side + bottom * .6f, text);
    }
    return framed;
  }
  private static String date(String d) { return d == null ? "" : d; }
}
