package com.nabil.thirdline;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.*;

/** Dark pills with a yellow accent, shared by every screen. */
final class Ui {
  static final int ACCENT = 0xffffcc00;
  static int dp(View v, float d) { return Math.round(d * v.getResources().getDisplayMetrics().density); }
  static GradientDrawable pill(int color) {
    GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(100); return d;
  }
  static Button button(Activity a, LinearLayout parent, String text, View.OnClickListener l) {
    Button b = new Button(a, null, android.R.attr.borderlessButtonStyle);
    b.setText(text); b.setAllCaps(false); b.setTextColor(0xffffffff); b.setTextSize(13);
    b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(0); b.setMinimumHeight(0);
    b.setBackground(pill(0xff23252b));
    b.setPadding(dp(parent, 16), 0, dp(parent, 16), 0);
    b.setOnClickListener(l);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(parent, 40));
    p.setMargins(dp(parent, 4), dp(parent, 4), dp(parent, 4), dp(parent, 4));
    parent.addView(b, p); return b;
  }
  static LinearLayout scrollRow(Activity a, LinearLayout parent) {
    HorizontalScrollView s = new HorizontalScrollView(a); s.setHorizontalScrollBarEnabled(false);
    LinearLayout row = new LinearLayout(a);
    s.addView(row); parent.addView(s); return row;
  }
}
