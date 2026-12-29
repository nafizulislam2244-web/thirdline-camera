package com.nabil.thirdline;

import android.app.Activity;
import android.view.View;
import android.widget.*;

final class Ui {
  static int dp(View v, float d) { return Math.round(d * v.getResources().getDisplayMetrics().density); }
  static Button button(Activity a, LinearLayout parent, String text, View.OnClickListener l) {
    Button b = new Button(a, null, android.R.attr.borderlessButtonStyle);
    b.setText(text); b.setAllCaps(false); b.setTextColor(0xffffffff); b.setMinWidth(0); b.setMinimumWidth(0);
    b.setPadding(dp(parent, 12), 0, dp(parent, 12), 0);
    b.setOnClickListener(l); parent.addView(b); return b;
  }
  static LinearLayout scrollRow(Activity a, LinearLayout parent) {
    HorizontalScrollView s = new HorizontalScrollView(a);
    LinearLayout row = new LinearLayout(a);
    s.addView(row); parent.addView(s); return row;
  }
}
