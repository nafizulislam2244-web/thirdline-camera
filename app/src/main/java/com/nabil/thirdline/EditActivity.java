package com.nabil.thirdline;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.graphics.Color;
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
  private final int[] values = new int[Develop.COUNT];
  private final List<String> undo = new ArrayList<>(), redo = new ArrayList<>();
  private String last = "";
  private boolean comparing;
  private LinearLayout panels;
  private final Develop.Tone tone = new Develop.Tone();
  private int frame, channel, band, turn, crop; private boolean stamp, useRaw;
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

    TextView note = new TextView(this); note.setText("Hold the photo to see the original"); note.setTextSize(11); note.setGravity(Gravity.CENTER);
    root.addView(note);
    image.setOnTouchListener((v, ev) -> {
      int action = ev.getAction();
      if (action == MotionEvent.ACTION_DOWN) { comparing = true; revision++; image.setImageBitmap(small); }
      else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) { comparing = false; refresh(); }
      return true;
    });
    LinearLayout tabs = Ui.scrollRow(this, root);
    panels = new LinearLayout(this); panels.setOrientation(LinearLayout.VERTICAL);
    View[] pages = {looksPage(), slidersPage(0, 10), curvePage(), mixPage(), slidersPage(Develop.SHADOW_HUE, Develop.RED_HUE),
        slidersPage(Develop.RED_HUE, Develop.MARGIN), slidersPage(Develop.GRAIN, Develop.SHADOW_HUE), portraitPage(), framePage()};
    String[] titles = {"Presets", "Light", "Curves", "HSL", "Grading", "Calibration", "Effects", "Portrait", "Frame"};
    Button[] heads = new Button[titles.length];
    for (int i = 0; i < pages.length; i++) {
      int index = i;
      panels.addView(pages[i], new LinearLayout.LayoutParams(-1, -1));
      heads[i] = Ui.button(this, tabs, titles[i], v -> { for (int j = 0; j < pages.length; j++) { pages[j].setVisibility(j == index ? View.VISIBLE : View.GONE); heads[j].setTextColor(j == index ? Ui.ACCENT : Color.WHITE); } });
      pages[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE);
    }
    heads[0].setTextColor(Ui.ACCENT);
    root.addView(panels, new LinearLayout.LayoutParams(-1, 0, 4));

    LinearLayout actions = Ui.scrollRow(this, root);
    Ui.button(this, actions, "Save", v -> export(false));
    Ui.button(this, actions, "Share", v -> export(true));
    Ui.button(this, actions, "Delete", v -> new android.app.AlertDialog.Builder(this)
        .setMessage("Move to Recently deleted? Copies saved to your gallery stay.")
        .setPositiveButton("Delete", (d, w) -> { Library.mark(Library.deleted(item)); finish(); })
        .setNegativeButton("Cancel", null).show());
    Ui.button(this, actions, "Undo", v -> step(undo, redo));
    Ui.button(this, actions, "Redo", v -> step(redo, undo));
    Ui.button(this, actions, "Revert", v -> { apply(new JSONObject()); });
    Ui.button(this, actions, "Album", v -> albumDialog());
    Ui.button(this, actions, "Beauty", v -> {
      tone.beauty = tone.beauty >= 100 ? 0 : tone.beauty + 50;
      toast(tone.beauty == 0 ? "Beauty off" : "Beauty " + tone.beauty + "%");
      if (tone.faces == null) findFaces(); else refresh();
    });
    Ui.button(this, actions, "Rotate", v -> { turn = (turn + 1) % 4; reshape(); });
    Ui.button(this, actions, "Crop", v -> {
      crop = (crop + 1) % 4; toast(new String[]{"Original", "1:1", "4:5", "16:9"}[crop]); reshape(); });
    Ui.button(this, actions, Library.favourite(item).exists() ? "★" : "☆", v -> {
      File f = Library.favourite(item); if (f.exists()) f.delete(); else Library.mark(f);
      ((Button) v).setText(f.exists() ? "★" : "☆");
    }).setContentDescription("Favourite");
    if (Library.live(item).exists()) Ui.button(this, actions, "Play Live", v -> startActivity(new Intent(this, VideoActivity.class)
        .setData(Uri.fromFile(Library.live(item)))));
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
    root.setFitsSystemWindows(true);
    setContentView(root);
    File cube = new File(item, "look.cube");
    if (cube.exists()) try { tone.lut = Lut.read(cube); } catch (Exception e) { toast("Couldn't load the saved LUT"); }
    if (tone.blur > 0) findPerson(false);
    if (tone.beauty > 0) findFaces();
    last = snapshot().toString();
    loadHistory();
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

  private void reshape() {
    try { load(); } catch (Exception e) { fail(); return; }
    tone.mask = null; tone.faces = null;
    if (tone.blur > 0) findPerson(false);
    if (tone.beauty > 0) findFaces();
    refresh();
  }

  private void findFaces() {
    var detector = com.google.mlkit.vision.face.FaceDetection.getClient();
    Bitmap on = small;
    detector.process(com.google.mlkit.vision.common.InputImage.fromBitmap(on, 0))
        .addOnSuccessListener(found -> {
          if (on != small) return;
          List<RectF> faces = new ArrayList<>();
          for (var f : found) {
            Rect r = f.getBoundingBox();
            faces.add(new RectF((float) r.left / on.getWidth(), (float) r.top / on.getHeight(),
                (float) r.right / on.getWidth(), (float) r.bottom / on.getHeight()));
          }
          if (faces.isEmpty()) toast("No face found");
          tone.faces = faces; refresh();
        })
        .addOnCompleteListener(t -> detector.close());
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
      public void onStopTrackingTouch(SeekBar b) { commit(); }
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
      int[] preset = Develop.look(i); int index = i;
      LinearLayout cell = new LinearLayout(this); cell.setOrientation(LinearLayout.VERTICAL); cell.setGravity(Gravity.CENTER);
      cell.setPadding(Ui.dp(list, 6), Ui.dp(list, 6), Ui.dp(list, 6), 0);
      ImageView v = new ImageView(this); v.setScaleType(ImageView.ScaleType.CENTER_CROP);
      v.setImageBitmap(Develop.render(tiny, preset, new Develop.Tone(), 0, null, ""));
      TextView t = new TextView(this); t.setText(Develop.LOOKS[i]); t.setGravity(Gravity.CENTER); t.setTextSize(12);
      cell.addView(v, Ui.dp(list, 72), Ui.dp(list, 90)); cell.addView(t);
      cell.setContentDescription(Develop.LOOKS[i] + " preset");
      cell.setOnClickListener(x -> {
        System.arraycopy(preset, 0, values, 0, Develop.MARGIN);
        if (index == 0) { tone.reset(); tone.style = tone.styleTone = tone.styleWarmth = 0; }
        sync(); refresh(); commit();
      });
      list.addView(cell);
    }
    return scroll;
  }

  private View slidersPage(int from, int to) {
    LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
    for (int i = from; i < to; i++) {
      int index = i;
      slider(list, Develop.NAMES[i], Develop.min(i), Develop.max(i), () -> values[index], x -> values[index] = x);
    }
    return page(list);
  }

  private View portraitPage() {
    LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
    TextView t = new TextView(this); t.setText("Background blur works on people. Depth is estimated from a person mask."); t.setTextSize(12); t.setPadding(24, 8, 24, 8); list.addView(t);
    LinearLayout row = Ui.scrollRow(this, list);
    Button[] styles = new Button[Develop.BOKEH.length];
    for (int i = 0; i < styles.length; i++) {
      int index = i;
      styles[i] = Ui.button(this, row, Develop.BOKEH[i], v -> {
        tone.bokeh = index; if (tone.blur == 0) tone.blur = 55; sync();
        if (tone.mask == null) findPerson(true); else refresh(); commit();
      });
    }
    sync.add(() -> { for (int i = 0; i < styles.length; i++) styles[i].setTextColor(i == tone.bokeh && tone.blur > 0 ? Ui.ACCENT : Color.WHITE); });
    slider(list, "Blur", 0, 100, () -> tone.blur, x -> { tone.blur = x; if (x > 0 && tone.mask == null) findPerson(false); });
    return page(list);
  }

  private View framePage() {
    LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
    LinearLayout row = Ui.scrollRow(this, list);
    Button[] frames = new Button[Develop.FRAMES.length];
    for (int i = 0; i < frames.length; i++) {
      int index = i;
      frames[i] = Ui.button(this, row, Develop.FRAMES[i], v -> { frame = index; sync(); refresh(); commit(); });
    }
    Button dateButton = Ui.button(this, list, "Date stamp", v -> { stamp = !stamp; sync(); refresh(); commit(); });
    sync.add(() -> { for (int i = 0; i < frames.length; i++) frames[i].setTextColor(i == frame ? Ui.ACCENT : Color.WHITE); dateButton.setTextColor(stamp ? Ui.ACCENT : Color.WHITE); });
    slider(list, "Margin size", 0, 100, () -> values[Develop.MARGIN], x -> values[Develop.MARGIN] = x);
    slider(list, "Bottom", 0, 100, () -> values[Develop.FOOT], x -> values[Develop.FOOT] = x);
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
    specs = o.optString("specs", specs); date = o.optString("date", date.isEmpty() ? new SimpleDateFormat("yyyy.MM.dd", Locale.US).format(new Date()) : date);
    JSONArray v = o.optJSONArray("v2"), c = o.optJSONArray("curves"), h = o.optJSONArray("hsl");
    tone.reset();
    tone.blur = o.optInt("blur"); tone.beauty = o.optInt("beauty"); tone.bokeh = o.optInt("bokeh") % 5;
    tone.style = o.optInt("style") % Develop.STYLES.length; tone.styleTone = o.optInt("styleTone"); tone.styleWarmth = o.optInt("styleWarmth");
    turn = o.optInt("turn") % 4; crop = o.optInt("crop") % 4;
    for (int i = 0; i < Develop.COUNT; i++) values[i] = v == null ? (i == Develop.MARGIN ? 30 : 0) : v.optInt(i);
    if (c != null) for (int i = 0; i < 20; i++) tone.curves[i / 5][i % 5] = (float) c.optDouble(i, (i % 5) / 4.0);
    if (h != null) for (int i = 0; i < 24; i++) tone.hsl[i / 3][i % 3] = h.optInt(i);
  }

  private JSONObject snapshot() {
    try {
      JSONArray v = new JSONArray(), c = new JSONArray(), h = new JSONArray();
      for (int x : values) v.put(x);
      for (float[] line : tone.curves) for (float x : line) c.put(x);
      for (int[] line : tone.hsl) for (int x : line) h.put(x);
      return new JSONObject().put("frame", frame).put("stamp", stamp).put("useRaw", useRaw)
          .put("specs", specs).put("date", date).put("blur", tone.blur).put("beauty", tone.beauty).put("bokeh", tone.bokeh)
          .put("style", tone.style).put("styleTone", tone.styleTone).put("styleWarmth", tone.styleWarmth)
          .put("turn", turn).put("crop", crop).put("v2", v).put("curves", c).put("hsl", h);
    } catch (JSONException e) { return new JSONObject(); }
  }

  private void persist() {
    commit();
    Library.write(item, snapshot());
    JSONObject history = new JSONObject();
    try { history.put("undo", new JSONArray(undo)); } catch (JSONException ignored) {}
    try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(item, "history.json")), java.nio.charset.StandardCharsets.UTF_8)) { w.write(history.toString()); }
    catch (IOException ignored) {}
  }

  private void loadHistory() {
    try {
      String text = new String(java.nio.file.Files.readAllBytes(new File(item, "history.json").toPath()), java.nio.charset.StandardCharsets.UTF_8);
      JSONArray a = new JSONObject(text).getJSONArray("undo");
      for (int i = 0; i < a.length(); i++) undo.add(a.getString(i));
    } catch (Exception ignored) {}
  }

  /** Records one step of history if anything changed. */
  private void commit() {
    String now = snapshot().toString();
    if (last.isEmpty() || now.equals(last)) return;
    undo.add(last); if (undo.size() > 40) undo.remove(0);
    redo.clear(); last = now;
  }

  private void step(List<String> from, List<String> to) {
    if (from.isEmpty()) { toast("Nothing more"); return; }
    to.add(last); last = from.remove(from.size() - 1);
    try { restore(new JSONObject(last)); } catch (JSONException ignored) {}
    sync(); reshape();
  }

  private void apply(JSONObject o) {
    useRaw = false; restore(o); sync(); reshape(); commit();
  }

  private void albumDialog() {
    List<String> names = new ArrayList<>(Library.albums(this));
    names.add("New album…"); names.add("Remove from album");
    new android.app.AlertDialog.Builder(this).setTitle("Album").setItems(names.toArray(new String[0]), (d, i) -> {
      if (i == names.size() - 1) { Library.setAlbum(item, ""); toast("Removed from album"); }
      else if (i == names.size() - 2) {
        EditText input = new EditText(this); input.setHint("Album name");
        new android.app.AlertDialog.Builder(this).setTitle("New album").setView(input).setPositiveButton("Create", (x, y) -> {
          String n = input.getText().toString().trim();
          if (!n.isEmpty()) { Library.setAlbum(item, n); toast("Added to " + n); }
        }).setNegativeButton("Cancel", null).show();
      } else { Library.setAlbum(item, names.get(i)); toast("Added to " + names.get(i)); }
    }).show();
  }

  private File source() { return useRaw && Library.raw(item).exists() ? Library.raw(item) : Library.photo(item); }

  private void load() throws IOException { full = null; small = decode(3200); float k = Math.min(1f, 900f / Math.max(small.getWidth(), small.getHeight()));
    small = Bitmap.createScaledBitmap(small, Math.round(small.getWidth() * k), Math.round(small.getHeight() * k), true); }

  private Bitmap decode(int limit) throws IOException {
    File file = source();
    // ImageDecoder applies EXIF orientation itself.
    Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (d, info, s) -> {
      d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
      int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
      if (longest > limit) d.setTargetSize(info.getSize().getWidth() * limit / longest, info.getSize().getHeight() * limit / longest);
    });
    if (turn != 0) {
      Matrix m = new Matrix(); m.postRotate(turn * 90);
      b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }
    if (crop != 0) {
      float want = new float[]{0, 1, .8f, 16f / 9}[crop];
      int w = Math.min(b.getWidth(), Math.round(b.getHeight() * want)), h = Math.min(b.getHeight(), Math.round(b.getWidth() / want));
      b = Bitmap.createBitmap(b, (b.getWidth() - w) / 2, (b.getHeight() - h) / 2, w, h);
    }
    return b;
  }

  private Bitmap render(Bitmap src) { return Develop.render(src, values, tone, frame, stamp ? date : null, specs); }

  private void refresh() {
    if (comparing) return;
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
    worker.execute(() -> {
      try {
        Bitmap out;
        try { out = render(decode(20000)); }
        catch (OutOfMemoryError big) { out = render(decode(3200)); runOnUiThread(() -> toast("Not enough memory for full size; saved a smaller copy")); }
        File f = new File(getCacheDir(), "share.jpg");
        try (OutputStream o = new FileOutputStream(f)) { out.compress(Bitmap.CompressFormat.JPEG, 97, o); }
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
