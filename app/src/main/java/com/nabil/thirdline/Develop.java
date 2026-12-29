package com.nabil.thirdline;

import android.graphics.*;
import java.util.Random;

/** Film looks, adjustments and print borders. */
final class Develop {
  static final String[] LOOKS = {"Original", "Warm Days", "Cool Mist", "Faded", "Punchy", "Mono", "Sepia"};
  // exposure, contrast, saturation, warmth, tint, fade, grain, vignette (-100..100)
  static final int[][] PRESETS = {
    {0,0,0,0,0,0,0,0}, {5,8,5,35,5,15,15,20}, {0,-5,-15,-35,0,20,10,10}, {5,-20,-25,10,0,55,25,0},
    {0,30,30,0,0,0,0,25}, {0,25,-100,0,0,5,30,30}, {0,5,-100,55,5,25,25,35}};
  static final String[] SLIDERS = {"Exposure", "Contrast", "Saturation", "Warmth", "Tint", "Fade", "Grain", "Vignette"};
  static final String[] FRAMES = {"No frame", "White", "Paper", "Black", "Film strip", "Specs"};

  static Bitmap render(Bitmap src, int[] v, int frame, String date, String specs) {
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
