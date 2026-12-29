package com.nabil.thirdline;

import java.io.*;

/** A 3D .cube colour table with trilinear sampling. */
final class Lut {
  private final int n; private final float[] table;
  private Lut(int n, float[] table) { this.n = n; this.table = table; }

  static Lut read(File file) throws IOException {
    int n = 0, count = 0; float[] t = null;
    try (BufferedReader in = new BufferedReader(new FileReader(file))) {
      for (String line; (line = in.readLine()) != null;) {
        String[] p = line.trim().split("\\s+");
        if (p[0].equals("LUT_3D_SIZE")) {
          n = Integer.parseInt(p[1]);
          if (n < 2 || n > 65) throw new IOException("size");
          t = new float[n * n * n * 3];
        } else if (t != null && p.length == 3 && "-.0123456789".indexOf(p[0].charAt(0)) >= 0) {
          if (count + 3 > t.length) throw new IOException("too long");
          for (String x : p) t[count++] = Float.parseFloat(x);
        }
      }
    }
    if (t == null || count != t.length) throw new IOException("incomplete");
    return new Lut(n, t);
  }

  int apply(int color) {
    float r = (color >> 16 & 255) * (n - 1) / 255f, g = (color >> 8 & 255) * (n - 1) / 255f, b = (color & 255) * (n - 1) / 255f;
    int r0 = (int) r, g0 = (int) g, b0 = (int) b;
    float fr = r - r0, fg = g - g0, fb = b - b0;
    float x = 0, y = 0, z = 0;
    for (int i = 0; i < 8; i++) {
      int dr = i & 1, dg = i >> 1 & 1, db = i >> 2;
      float weight = (dr == 1 ? fr : 1 - fr) * (dg == 1 ? fg : 1 - fg) * (db == 1 ? fb : 1 - fb);
      if (weight == 0) continue;
      int at = 3 * (Math.min(n - 1, r0 + dr) + n * (Math.min(n - 1, g0 + dg) + n * Math.min(n - 1, b0 + db)));
      x += table[at] * weight; y += table[at + 1] * weight; z += table[at + 2] * weight;
    }
    return (color & 0xff000000) | clamp(x) << 16 | clamp(y) << 8 | clamp(z);
  }

  private static int clamp(float v) { return Math.max(0, Math.min(255, Math.round(v * 255))); }
}
