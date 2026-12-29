package com.nabil.thirdline;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

public class EditActivity extends Activity {
  private Bitmap full, small;
  private final int[] values = new int[8];
  private int frame; private boolean stamp;
  private String specs = "", date = "";
  private ImageView image;
  private final SeekBar[] bars = new SeekBar[8];

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    specs = getIntent().getStringExtra("specs");
    try { load(getIntent().getData()); }
    catch (Exception e) { Toast.makeText(this, "Couldn't open that photo", Toast.LENGTH_LONG).show(); finish(); return; }
    LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
    image = new ImageView(this); image.setPadding(16, 16, 16, 16);
    root.addView(image, new LinearLayout.LayoutParams(-1, 0, 3));

    LinearLayout looks = Ui.scrollRow(this, root);
    for (int i = 0; i < Develop.LOOKS.length; i++) {
      int[] preset = Develop.PRESETS[i];
      Ui.button(this, looks, Develop.LOOKS[i], v -> {
        System.arraycopy(preset, 0, values, 0, 8);
        for (int j = 0; j < 8; j++) bars[j].setProgress(values[j] + 100);
        refresh();
      });
    }
    ScrollView scroll = new ScrollView(this);
    LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
    for (int i = 0; i < 8; i++) {
      int index = i;
      LinearLayout row = new LinearLayout(this);
      TextView t = new TextView(this); t.setText("  " + Develop.SLIDERS[i]); t.setWidth(Ui.dp(row, 100));
      SeekBar s = bars[i] = new SeekBar(this);
      s.setMin(i >= 5 ? 100 : 0); s.setMax(200); s.setProgress(100);
      s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
        public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) { values[index] = p - 100; refresh(); } }
        public void onStartTrackingTouch(SeekBar b) {}
        public void onStopTrackingTouch(SeekBar b) {}
      });
      row.addView(t); row.addView(s, new LinearLayout.LayoutParams(0, Ui.dp(row, 40), 1)); list.addView(row);
    }
    scroll.addView(list); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 2));

    LinearLayout actions = Ui.scrollRow(this, root);
    Ui.button(this, actions, Develop.FRAMES[0], v -> { frame = (frame + 1) % Develop.FRAMES.length; ((Button) v).setText(Develop.FRAMES[frame]); refresh(); });
    Ui.button(this, actions, "Date stamp", v -> { stamp = !stamp; refresh(); });
    Ui.button(this, actions, "Save", v -> export(false));
    Ui.button(this, actions, "Share", v -> export(true));
    setContentView(root);
    refresh();
  }

  private void load(Uri uri) throws IOException {
    ImageDecoder.Source source = null;
    if (Build.VERSION.SDK_INT >= 28) source = ImageDecoder.createSource(getContentResolver(), uri);
    Bitmap b;
    int degrees = 0; boolean mirror = false;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      ExifInterface exif = new ExifInterface(in);
      degrees = exif.getRotationDegrees(); mirror = exif.isFlipped();
      String taken = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);
      if (taken != null && taken.length() >= 10) date = taken.substring(0, 10).replace(':', '.');
    }
    if (date.isEmpty()) date = new SimpleDateFormat("yyyy.MM.dd", Locale.US).format(new Date());
    if (source != null) {
      // ImageDecoder applies EXIF orientation itself.
      b = ImageDecoder.decodeBitmap(source, (d, info, s) -> {
        d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
        if (longest > 3200) d.setTargetSize(info.getSize().getWidth() * 3200 / longest, info.getSize().getHeight() * 3200 / longest);
      });
    } else {
      BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
      try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
      o.inSampleSize = 1;
      while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 3200) o.inSampleSize *= 2;
      o.inJustDecodeBounds = false;
      try (InputStream in = getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o); }
      Matrix m = new Matrix(); if (mirror) m.postScale(-1, 1); m.postRotate(degrees);
      b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }
    full = b;
    float k = Math.min(1f, 1080f / Math.max(b.getWidth(), b.getHeight()));
    small = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
  }

  private void refresh() { image.setImageBitmap(Develop.render(small, values, frame, stamp ? date : null, specs)); }

  private void export(boolean share) {
    if (!share && Build.VERSION.SDK_INT < 29
        && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1); return;
    }
    try {
      Bitmap out = Develop.render(full, values, frame, stamp ? date : null, specs);
      String name = "Thirdline_" + System.currentTimeMillis() + ".jpg";
      if (share) {
        File f = new File(getCacheDir(), "share.jpg");
        try (OutputStream o = new FileOutputStream(f)) { out.compress(Bitmap.CompressFormat.JPEG, 95, o); }
        Uri u = FileProvider.getUriForFile(this, "com.nabil.thirdline.files", f);
        Intent send = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("", u));
        startActivity(Intent.createChooser(send, "Share photo"));
      } else {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        if (Build.VERSION.SDK_INT >= 29) cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Thirdline");
        Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
        try (OutputStream o = getContentResolver().openOutputStream(u)) { out.compress(Bitmap.CompressFormat.JPEG, 95, o); }
        Toast.makeText(this, "Saved to your gallery", Toast.LENGTH_SHORT).show();
      }
    } catch (Exception e) { Toast.makeText(this, "Couldn't save the photo", Toast.LENGTH_LONG).show(); }
  }
}
