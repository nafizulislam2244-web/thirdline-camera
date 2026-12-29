package com.nabil.thirdline;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import org.json.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;

/** Non-destructive editor: the original stays untouched, only settings are saved. */
public class EditActivity extends Activity {
  private static final String[] CHANNELS = {"All", "Red", "Green", "Blue"};
  private static final int[] COLOURS = {0xffffffff, 0xffff6b6b, 0xff63d471, 0xff6ba8ff};
  private File item;
  private Bitmap full, small;
  private final int[] values = new int[8];
  private final Develop.Tone tone = new Develop.Tone();
  private int frame, channel, band; private boolean stamp, useRaw;
  private String specs = "", date = "";
  private ImageView image; private CurveView curve;
  private Button frameButton, stampButton;
  private final List<Runnable> sync = new ArrayList<>();
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private int revision;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    String name = getIntent().getStringExtra("item");
    item = new File(Library.root(this), name == null ? "" : name);
    if (name == null || !Library.photo(item).exists()) { fail(); return; }
    JSONObject saved = Library.read(item);
    restore(saved);
    try { load(); } catch (Exception e) { fail(); return; }

    LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
    image = new ImageView(this); image.setPadding(16, 16, 16, 16); image.setContentDescription("Preview");
    root.addView(image, new LinearLayout.LayoutParams(-1, 0, 5));

    LinearLayout tabs = Ui.scrollRow(this, root);
    FrameLayout panels = new FrameLayout(this);
    View[] pages = {looksPage(), lightPage(), curvePage(), mixPage()};
    String[] titles = {"Looks", "Light", "Curves", "Colour mix"};
    for (int i = 0; i < pages.length; i++) {
      int index = i;
      panels.addView(pages[i]);
      Ui.button(this, tabs, titles[i], v -> { for (int j = 0; j < pages.length; j++) pages[j].setVisibility(j == index ? View.VISIBLE : View.GONE); });
      pages[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE);
    }
    root.addView(panels, new LinearLayout.LayoutParams(-1, 0, 4));

    LinearLayout actions = Ui.scrollRow(this, root);
    Ui.button(this, actions, "Save", v -> export(false));
    Ui.button(this, actions, "Share", v -> export(true));
    Ui.button(this, actions, "Delete", v -> new android.app.AlertDialog.Builder(this)
        .setMessage("Delete this photo from the library? Copies saved to your gallery stay.")
        .setPositiveButton("Delete", (d, w) -> { Library.delete(item); finish(); })
        .setNegativeButton("Cancel", null).show());
    frameButton = Ui.button(this, actions, Develop.FRAMES[frame], v -> {
      frame = (frame + 1) % Develop.FRAMES.length; frameButton.setText(Develop.FRAMES[frame]); refresh(); });
    stampButton = Ui.button(this, actions, stamp ? "Date on" : "Date off", v -> {
      stamp = !stamp; stampButton.setText(stamp ? "Date on" : "Date off"); refresh(); });
    Ui.button(this, actions, "Blur", v -> blurDialog());
    Ui.button(this, actions, "Import LUT", v -> startActivityForResult(
        new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 7));
    Ui.button(this, actions, "Remove LUT", v -> { tone.lut = null; new File(item, "look.cube").delete(); refresh(); });
    if (Library.raw(item).exists()) {
      Ui.button(this, actions, useRaw ? "From RAW" : "From JPEG", v -> {
        useRaw = !useRaw;
        try { load(); } catch (Exception e) { useRaw = false; toast("This phone can't read that RAW file here"); }
        ((Button) v).setText(useRaw ? "From RAW" : "From JPEG"); refresh();
      });
      Ui.button(this, actions, "Export DNG", v -> toast(
          Library.toGallery(this, Library.raw(item), "Thirdline_" + item.getName() + ".dng", "image/x-adobe-dng")
              ? "RAW saved to your gallery" : "Couldn't save the RAW file"));
    }
    setContentView(root);
    File cube = new File(item, "look.cube");
    if (cube.exists()) try { tone.lut = Lut.read(cube); } catch (Exception e) { toast("Couldn't load the saved LUT"); }
    if (tone.blur > 0) findPerson(false);
    refresh();
  }

  @Override protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request != 7 || result != RESULT_OK || data == null) return;
    File cube = new File(item, "look.cube"), incoming = new File(item, "incoming.cube");
    try {
      incoming.delete(); Library.copy(this, data.getData(), incoming);
      tone.lut = Lut.read(incoming); incoming.renameTo(cube); refresh();
    } catch (Exception e) { incoming.delete(); toast("That isn't a 3D .cube LUT"); }
  }

  private void blurDialog() {
    SeekBar s = new SeekBar(this); s.setMax(100); s.setProgress(tone.blur); s.setContentDescription("Background blur");
    s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b, int p, boolean user) {}
      public void onStartTrackingTouch(SeekBar b) {}
      public void onStopTrackingTouch(SeekBar b) {
        tone.blur = b.getProgress();
        if (tone.mask == null) findPerson(true); else refresh();
      }
    });
    new android.app.AlertDialog.Builder(this).setTitle("Background blur (people)").setView(s).setPositiveButton("Done", null).show();
  }

  private void findPerson(boolean tell) {
    var segmenter = com.google.mlkit.vision.segmentation.Segmentation.getClient(
        new com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions.Builder()
            .setDetectorMode(com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build());
    segmenter.process(com.google.mlkit.vision.common.InputImage.fromBitmap(small, 0))
        .addOnSuccessListener(m -> {
          java.nio.FloatBuffer buffer = m.getBuffer().asFloatBuffer();
          int[] px = new int[m.getWidth() * m.getHeight()]; float sum = 0;
          for (int i = 0; i < px.length; i++) { float a = buffer.get(i); sum += a; px[i] = Math.round(a * 255) << 24; }
          if (sum / px.length < .02f) { if (tell) toast("No person found to keep sharp"); tone.blur = 0; return; }
          tone.mask = Bitmap.createBitmap(px, m.getWidth(), m.getHeight(), Bitmap.Config.ARGB_8888);
          refresh();
        })
        .addOnFailureListener(e -> { if (tell) toast("Blur isn't available for this photo"); })
        .addOnCompleteListener(t -> segmenter.close());
  }

  private void fail() { toast("Couldn't open that photo"); finish(); }
  private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

  private View page(LinearLayout list) {
    ScrollView s = new ScrollView(this); list.setOrientation(LinearLayout.VERTICAL); s.addView(list); return s;
  }

  private void slider(LinearLayout list, String label, int min, int max, java.util.function.IntSupplier get, IntConsumer set) {
    LinearLayout row = new LinearLayout(this);
    TextView t = new TextView(this); t.setText("  " + label); t.setWidth(Ui.dp(row, 100));
    SeekBar s = new SeekBar(this); s.setMin(min + 100); s.setMax(max + 100); s.setContentDescription(label);
    s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) { set.accept(p - 100); refresh(); } }
      public void onStartTrackingTouch(SeekBar b) {}
      public void onStopTrackingTouch(SeekBar b) {}
    });
    Runnable r = () -> s.setProgress(get.getAsInt() + 100); r.run(); sync.add(r);
    row.addView(t); row.addView(s, new LinearLayout.LayoutParams(0, Ui.dp(row, 40), 1)); list.addView(row);
  }

  private void sync() { for (Runnable r : sync) r.run(); curve.invalidate(); }

  private View looksPage() {
    LinearLayout list = new LinearLayout(this);
    HorizontalScrollView scroll = new HorizontalScrollView(this); scroll.addView(list);
    float k = 160f / Math.max(small.getWidth(), small.getHeight());
    Bitmap tiny = Bitmap.createScaledBitmap(small, Math.round(small.getWidth() * k), Math.round(small.getHeight() * k), true);
    for (int i = 0; i < Develop.LOOKS.length; i++) {
      int[] preset = Develop.PRESETS[i];
      LinearLayout cell = new LinearLayout(this); cell.setOrientation(LinearLayout.VERTICAL); cell.setGravity(Gravity.CENTER);
      cell.setPadding(Ui.dp(list, 6), Ui.dp(list, 6), Ui.dp(list, 6), 0);
      ImageView v = new ImageView(this); v.setScaleType(ImageView.ScaleType.CENTER_CROP);
      v.setImageBitmap(Develop.render(tiny, preset, new Develop.Tone(), 0, null, ""));
      TextView t = new TextView(this); t.setText(Develop.LOOKS[i]); t.setGravity(Gravity.CENTER); t.setTextSize(12);
      cell.addView(v, Ui.dp(list, 72), Ui.dp(list, 90)); cell.addView(t);
      cell.setContentDescription(Develop.LOOKS[i] + " look");
      cell.setOnClickListener(x -> {
        System.arraycopy(preset, 0, values, 0, 8);
        if (preset == Develop.PRESETS[0]) tone.reset();
        sync(); refresh();
      });
      list.addView(cell);
    }
    return scroll;
  }

  private View lightPage() {
    LinearLayout list = new LinearLayout(this);
    for (int i = 0; i < 8; i++) {
      int index = i;
      slider(list, Develop.SLIDERS[i], i >= 5 ? 0 : -100, 100, () -> values[index], x -> values[index] = x);
    }
    return page(list);
  }

  private View curvePage() {
    LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
    LinearLayout row = new LinearLayout(this);
    curve = new CurveView(this); curve.points = tone.curves[0]; curve.changed = this::refresh;
    for (int i = 0; i < 4; i++) {
      int index = i;
      Button b = Ui.button(this, row, CHANNELS[i], v -> { channel = index; curve.points = tone.curves[index]; curve.color = COLOURS[index]; curve.invalidate(); });
      b.setTextColor(COLOURS[i]);
    }
    Ui.button(this, row, "Reset", v -> { for (int i = 0; i < 5; i++) tone.curves[channel][i] = i / 4f; curve.invalidate(); refresh(); });
    list.addView(row);
    list.addView(curve, new LinearLayout.LayoutParams(-1, 0, 1));
    return list;
  }

  private View mixPage() {
    LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
    LinearLayout row = Ui.scrollRow(this, list);
    TextView current = new TextView(this); current.setText("  Editing: " + Develop.BANDS[0]);
    int[] swatch = {0xffff5a5a, 0xffff9f43, 0xffffe156, 0xff63d471, 0xff4dd9d0, 0xff6ba8ff, 0xffb58cff, 0xffff77d0};
    for (int i = 0; i < 8; i++) {
      int index = i;
      Ui.button(this, row, Develop.BANDS[i], v -> { band = index; current.setText("  Editing: " + Develop.BANDS[index]); sync(); }).setTextColor(swatch[i]);
    }
    list.addView(current);
    String[] names = {"Hue", "Saturation", "Lightness"};
    for (int i = 0; i < 3; i++) {
      int index = i;
      slider(list, names[i], -100, 100, () -> tone.hsl[band][index], x -> tone.hsl[band][index] = x);
    }
    return page(list);
  }

  private void restore(JSONObject o) {
    frame = o.optInt("frame") % Develop.FRAMES.length; stamp = o.optBoolean("stamp"); useRaw = o.optBoolean("useRaw");
    specs = o.optString("specs"); date = o.optString("date", new SimpleDateFormat("yyyy.MM.dd", Locale.US).format(new Date()));
    JSONArray v = o.optJSONArray("values"), c = o.optJSONArray("curves"), h = o.optJSONArray("hsl");
    tone.blur = o.optInt("blur");
    if (v != null) for (int i = 0; i < 8; i++) values[i] = v.optInt(i);
    if (c != null) for (int i = 0; i < 20; i++) tone.curves[i / 5][i % 5] = (float) c.optDouble(i, (i % 5) / 4.0);
    if (h != null) for (int i = 0; i < 24; i++) tone.hsl[i / 3][i % 3] = h.optInt(i);
  }

  private void persist() {
    try {
      JSONArray v = new JSONArray(), c = new JSONArray(), h = new JSONArray();
      for (int x : values) v.put(x);
      for (float[] line : tone.curves) for (float x : line) c.put(x);
      for (int[] line : tone.hsl) for (int x : line) h.put(x);
      Library.write(item, new JSONObject().put("frame", frame).put("stamp", stamp).put("useRaw", useRaw)
          .put("specs", specs).put("date", date).put("blur", tone.blur).put("values", v).put("curves", c).put("hsl", h));
    } catch (JSONException ignored) {}
  }

  private void load() throws IOException {
    File file = useRaw && Library.raw(item).exists() ? Library.raw(item) : Library.photo(item);
    // ImageDecoder applies EXIF orientation itself.
    Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (d, info, s) -> {
      d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
      int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
      if (longest > 3200) d.setTargetSize(info.getSize().getWidth() * 3200 / longest, info.getSize().getHeight() * 3200 / longest);
    });
    full = b;
    float k = Math.min(1f, 900f / Math.max(b.getWidth(), b.getHeight()));
    small = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
  }

  private Bitmap render(Bitmap src) { return Develop.render(src, values, tone, frame, stamp ? date : null, specs); }

  private void refresh() {
    int mine = ++revision; Bitmap source = small;
    worker.execute(() -> {
      if (mine != revision) return;     // a newer change is queued
      Bitmap out = render(source);
      runOnUiThread(() -> { if (mine == revision) image.setImageBitmap(out); });
    });
  }

  @Override protected void onPause() {
    super.onPause();
    if (small == null || !item.exists()) return;
    persist();
    Bitmap source = small;
    worker.execute(() -> {
      try (OutputStream o = new FileOutputStream(Library.thumb(item))) {
        Bitmap b = render(source);
        float k = 360f / Math.max(b.getWidth(), b.getHeight());
        Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true).compress(Bitmap.CompressFormat.JPEG, 85, o);
      } catch (IOException ignored) {}
    });
  }

  @Override protected void onDestroy() { super.onDestroy(); worker.shutdown(); }

  private void export(boolean share) {
    if (!share && Build.VERSION.SDK_INT < 29
        && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1); return;
    }
    persist(); toast("Developing…");
    Bitmap source = full;
    worker.execute(() -> {
      try {
        File f = new File(getCacheDir(), "share.jpg");
        try (OutputStream o = new FileOutputStream(f)) { render(source).compress(Bitmap.CompressFormat.JPEG, 95, o); }
        if (share) {
          Uri u = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
          Intent send = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
          send.setClipData(ClipData.newRawUri("", u));
          runOnUiThread(() -> startActivity(Intent.createChooser(send, "Share photo")));
        } else {
          boolean ok = Library.toGallery(this, f, "Thirdline_" + System.currentTimeMillis() + ".jpg", "image/jpeg");
          runOnUiThread(() -> toast(ok ? "Saved to your gallery" : "Couldn't save the photo"));
        }
      } catch (Exception | OutOfMemoryError e) { runOnUiThread(() -> toast("Couldn't save the photo")); }
    });
  }
}
