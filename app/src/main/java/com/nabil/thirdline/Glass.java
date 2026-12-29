package com.nabil.thirdline;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

/** Translucent glass-style surfaces, haptics and small widgets for the camera screen. */
final class Glass {
  static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
  static GradientDrawable bg(Context c, float radius) {
    GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x70505058, 0x8018181c});
    d.setCornerRadius(dp(c, radius)); d.setStroke(Math.max(1, dp(c, .8f)), 0x45ffffff); return d;
  }
  static void tick(View v) { v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); }
  static TextView chip(Context c, LinearLayout parent, String text, View.OnClickListener l) {
    TextView t = new TextView(c); t.setText(text); t.setTextColor(Color.WHITE); t.setTextSize(13); t.setGravity(Gravity.CENTER);
    t.setPadding(dp(c, 12), 0, dp(c, 12), 0); t.setMinWidth(dp(c, 42));
    t.setBackground(bg(c, 20));
    if (l != null) t.setOnClickListener(v -> { tick(v); press(v); l.onClick(v); });
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(c, 38)); p.setMargins(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
    if (parent != null) parent.addView(t, p);
    return t;
  }
  static void press(View v) { v.animate().scaleX(.9f).scaleY(.9f).setDuration(70).withEndAction(() -> v.animate().scaleX(1).scaleY(1).setDuration(130)).start(); }
  static void lit(TextView t, boolean on) { t.setTextColor(on ? Ui.ACCENT : Color.WHITE); }
  static LinearLayout row(Context c, LinearLayout parent) {
    HorizontalScrollView s = new HorizontalScrollView(c); s.setHorizontalScrollBarEnabled(false);
    LinearLayout row = new LinearLayout(c); s.addView(row); s.setFillViewport(true); row.setGravity(Gravity.CENTER);
    parent.addView(s, -1, -2); return row;
  }
  interface Change { void to(int p); }
  static SeekBar slider(Context c, LinearLayout parent, String name, int max, int at, Change change) {
    LinearLayout row = new LinearLayout(c); row.setGravity(Gravity.CENTER_VERTICAL);
    TextView t = new TextView(c); t.setText(name); t.setTextColor(Color.WHITE); t.setTextSize(12); t.setPadding(dp(c, 10), 0, 0, 0);
    SeekBar s = new SeekBar(c); s.setMax(max); s.setProgress(at); s.setContentDescription(name);
    s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) change.to(p); }
      public void onStartTrackingTouch(SeekBar b) {}
      public void onStopTrackingTouch(SeekBar b) {}
    });
    row.addView(t, dp(c, 76), -2); row.addView(s, new LinearLayout.LayoutParams(0, dp(c, 34), 1)); parent.addView(row, -1, -2);
    return s;
  }
}
