package com.nabil.thirdline;

import android.graphics.*;

/**
 * Pose library: 12 body stances x 20 arm positions = 240 outlines.
 * Joints (x, y in a 100 x 200 box): 0 head, 1 neck, 2/3 shoulders, 4/5 elbows, 6/7 wrists, 8/9 hips, 10/11 knees, 12/13 ankles.
 * "Left" means the left side of the screen.
 */
final class Poses {
  static final String[] STANCES = {"Standing", "Hip shift", "Wide stance", "Crossed legs", "Walking", "Knee bent",
      "Chair sit", "Cross-leg sit", "Floor sit", "Kneeling", "Crouch", "Wall lean"};
  static final String[] ARMS = {"arms relaxed", "hands on hips", "one hand on hip", "arms crossed", "hands in pockets", "wave",
      "arms up", "hand in hair", "hand to chin", "hand on cheek", "peace sign", "hands behind back", "hands clasped", "one arm high",
      "arms open", "holding jacket", "pointing", "hand on shoulder", "framing face", "shading eyes"};
  static final int COUNT = STANCES.length * ARMS.length;

  // legs: hips, knees, ankles (x,y pairs) then neck shift x, torso drop y
  private static final float[][] LEGS = {
    {42,100, 58,100, 41,142, 59,142, 40,186, 60,186, 0,0},
    {40,100, 56,97, 39,142, 63,138, 40,186, 72,180, 4,0},
    {41,100, 59,100, 32,140, 68,140, 24,184, 76,184, 0,2},
    {43,100, 57,100, 50,142, 47,142, 62,186, 36,186, 0,0},
    {43,100, 57,100, 34,140, 66,138, 22,182, 74,184, 2,0},
    {42,100, 58,100, 41,142, 70,134, 40,186, 56,166, -2,0},
    {42,118, 58,118, 30,138, 70,138, 30,184, 70,184, 0,18},
    {42,120, 58,120, 34,134, 66,134, 72,168, 30,182, 0,20},
    {42,152, 58,152, 14,172, 86,172, 52,186, 48,186, 0,52},
    {42,122, 58,122, 40,180, 60,180, 56,188, 76,188, 0,22},
    {40,134, 60,134, 18,124, 82,124, 34,186, 66,186, 0,30},
    {48,100, 62,100, 42,142, 54,142, 30,186, 42,186, 9,0}};
  // arms: left elbow, left wrist, right elbow, right wrist, relative to the neck
  private static final float[][] ARM = {
    {-19,36,-21,66, 19,36,21,66}, {-33,32,-14,56, 33,32,14,56}, {-33,32,-14,56, 19,36,21,66}, {-20,38,14,32, 20,38,-14,30},
    {-22,36,-12,60, 22,36,12,60}, {-19,36,-21,66, 34,10,36,-22}, {-30,-12,-22,-44, 30,-12,22,-44}, {-19,36,-21,66, 32,-8,8,-24},
    {-20,40,12,38, 12,30,4,-2}, {-19,36,-21,66, 24,22,11,-12}, {-19,36,-21,66, 26,28,24,0}, {-24,36,-5,58, 24,36,5,58},
    {-20,36,-2,54, 20,36,2,54}, {-19,36,-21,66, 22,-18,14,-50}, {-34,14,-52,4, 34,14,52,4}, {-24,34,-8,22, 24,34,8,22},
    {-19,36,-21,66, 30,14,50,4}, {-19,36,-21,66, 8,30,-12,8}, {-32,8,-13,-14, 32,8,13,-14}, {-19,36,-21,66, 34,0,10,-18}};

  static String name(int i) { return STANCES[i / ARMS.length] + ", " + ARMS[i % ARMS.length]; }

  static float[][] joints(int index) {
    float[] l = LEGS[index / ARMS.length], a = ARM[index % ARMS.length];
    float nx = 50 + l[12], ny = 42 + l[13];
    float[][] j = new float[14][];
    j[0] = new float[]{nx, ny - 18}; j[1] = new float[]{nx, ny};
    j[2] = new float[]{nx - 15, ny + 6}; j[3] = new float[]{nx + 15, ny + 6};
    j[4] = new float[]{nx + a[0], ny + a[1]}; j[6] = new float[]{nx + a[2], ny + a[3]};
    j[5] = new float[]{nx + a[4], ny + a[5]}; j[7] = new float[]{nx + a[6], ny + a[7]};
    for (int k = 0; k < 6; k++) j[8 + k] = new float[]{l[k * 2], l[k * 2 + 1]};
    return j;
  }

  static void draw(Canvas c, int index, RectF box, Paint paint, int color) {
    float[][] j = joints(index);
    float k = Math.min(box.width() / 110, box.height() / 205), ox = box.centerX() - 50 * k, oy = box.centerY() - 100 * k;
    int[][] bones = {{2,3},{2,4},{4,6},{3,5},{5,7},{2,8},{3,9},{8,9},{8,10},{10,12},{9,11},{11,13},{0,1}};
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeCap(Paint.Cap.ROUND);
    for (int pass = 0; pass < 2; pass++) {
      paint.setStrokeWidth(k * (pass == 0 ? 9 : 2)); paint.setColor(pass == 0 ? (color & 0xffffff) | 0x38000000 : color);
      for (int[] b : bones) c.drawLine(ox + j[b[0]][0] * k, oy + j[b[0]][1] * k, ox + j[b[1]][0] * k, oy + j[b[1]][1] * k, paint);
      c.drawCircle(ox + j[0][0] * k, oy + j[0][1] * k, 11 * k, paint);
    }
  }
}
