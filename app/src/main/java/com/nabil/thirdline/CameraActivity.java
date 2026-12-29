package com.nabil.thirdline;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import androidx.camera.core.Camera;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.os.Build;
import android.os.Bundle;
import android.util.Range;
import android.util.Rational;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.camera2.interop.*;
import androidx.camera.core.*;
import androidx.camera.extensions.ExtensionMode;
import androidx.camera.extensions.ExtensionsManager;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.*;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import java.io.File;
import java.util.Locale;

@androidx.annotation.OptIn(markerClass = ExperimentalCamera2Interop.class)
public class CameraActivity extends ComponentActivity implements SensorEventListener {
  private static final String[] MODES = {"TIME-LAPSE", "SLO-MO", "CINEMATIC", "VIDEO", "PHOTO", "PORTRAIT", "PRO", "FILTERS"};
  private static final String[] RATIO_NAMES = {"3:4", "4:5", "1:1", "9:16"};
  private static final int[][] RATIOS = {{3, 4}, {4, 5}, {1, 1}, {9, 16}};
  private static final String[] SCENES = {"HDR off", "HDR", "Night"}, WB = {"WB auto", "Sunny", "Cloudy", "Tungsten", "Fluoro"};
  private static final int[] WB_MODES = {CaptureRequest.CONTROL_AWB_MODE_AUTO, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
      CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT, CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT};
  private static final String IDLE = "";

  private String mode = "PHOTO";
  private int ratio, lens = CameraSelector.LENS_FACING_BACK, flash = ImageCapture.FLASH_MODE_OFF;
  private int scene, wb, timer, quality, style, toneAmount, warmth, ticks, steady, poseSteady;
  private boolean videoMode, wantSixty, stabilise = true, counting, raw, rawReady, manual, visible, autoShot = true, paused, live, pendingRecord, quickTake;
  private float lastZoom = 1, focus = -1, focusA = -1, focusB = -1, glideA = 0, glideB = 0, aspectFill;
  private int glideSeconds = 4;
  private int iso = 200; private long exposureNs = 10_000_000L;
  private Range<Integer> isoRange; private Range<Long> timeRange; private float closest;

  private PreviewView preview; private Overlay overlay; private Assist assist;
  private FrameLayout root, box;
  private TextView hint, ratioChip, rawChip, flashChip, drawChip, poseChip, pauseChip, sceneChip, fpsChip;
  private LinearLayout zoomRow, panel, sheet, modeRow;
  private HorizontalScrollView carousel;
  private ZoomArc arc; private View shutter; private ImageView thumbnail;
  private GlideCurve curve;
  private Camera camera; private ImageCapture capture; private VideoCapture<Recorder> video; private Recording recording;
  private ExtensionsManager extensions;
  private SensorManager sensors;
  private android.animation.ValueAnimator zoomAnimator, focusAnimator;
  private ActivityResultLauncher<String> permission, microphone, picker, videoPicker, storage;
  private final Tracker tracker = new Tracker();
  private Coach coach; private PoseMatch poses; private String advice = "";
  private RectF home, anchor;
  private final Runnable hideArc = () -> arc.animate().alpha(0).setDuration(200).withEndAction(() -> arc.setVisibility(View.GONE)).start();

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    permission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
      if (ok) start(); else hint.setText("Allow camera access in Settings. Import still works.");
    });
    microphone = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> record(ok));
    storage = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {});
    picker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
      if (uri == null) return;
      File item = Library.create(this);
      try {
        Library.copy(this, uri, Library.photo(item));
        startActivity(new Intent(this, EditActivity.class).putExtra("item", item.getName()));
      } catch (Exception e) { Library.delete(item); hint.setText("Couldn't import that photo."); }
    });
    videoPicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
      if (uri != null) startActivity(new Intent(this, VideoActivity.class).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    });
    coach = new Coach(); poses = new PoseMatch();
    getWindow().setStatusBarColor(Color.BLACK); getWindow().setNavigationBarColor(Color.BLACK);
    build();
    sensors = getSystemService(SensorManager.class);
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start();
    else permission.launch(Manifest.permission.CAMERA);
    if (Build.VERSION.SDK_INT < 29) root.post(() -> storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE));
  }

  private int dp(float v) { return Glass.dp(this, v); }

  private void build() {
    root = new FrameLayout(this); root.setBackgroundColor(Color.BLACK); root.setFitsSystemWindows(true);
    box = new FrameLayout(this);
    preview = new PreviewView(this); preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
    overlay = new Overlay(this); assist = new Assist(this);
    box.addView(preview); box.addView(assist); box.addView(overlay);
    root.addView(box);
    overlay.onSizing = () -> { tracker.clear(); overlay.subject = null; hint.setText("Size your frame. It holds when you lift your finger."); };
    overlay.onDrawn = () -> {
      RectF t = overlay.target;
      follow(t, new RectF(t.centerX() - t.width() / 3, t.centerY() - t.height() / 3, t.centerX() + t.width() / 3, t.centerY() + t.height() / 3));
      overlay.subject = null; advice = ""; guide(t);
    };
    overlay.onTap = (x, y) -> {
      if (camera == null) return;
      if (sheet.getVisibility() == View.VISIBLE) { sheet.setVisibility(View.GONE); return; }
      camera.getCameraControl().startFocusAndMetering(new FocusMeteringAction.Builder(
          preview.getMeteringPointFactory().createPoint(x * preview.getWidth(), y * preview.getHeight())).build());
      Glass.tick(overlay);
      // Tap also locks live tracking on what you touched.
      if (!overlay.drawing) {
        float px = x < .45f ? 1f / 3 : x > .55f ? 2f / 3 : .5f, py = y < .45f ? 1f / 3 : y > .55f ? 2f / 3 : .5f;
        RectF f = new RectF(x - px * .7f, y - py * .7f, x - px * .7f + .7f, y - py * .7f + .7f);
        follow(f, new RectF(x - .12f, y - .09f, x + .12f, y + .09f)); advice = ""; guide(overlay.target);
      }
    };
    overlay.onSwipe = step -> {
      int i = java.util.Arrays.asList(MODES).indexOf(mode) + step;
      if (i >= 0 && i < MODES.length) setMode(MODES[i]);
    };
    overlay.onPinch = factor -> { if (camera != null) { setZoom(zoomNow() * factor); showArc(); } };

    // Top glass bar
    LinearLayout top = new LinearLayout(this); top.setOrientation(LinearLayout.VERTICAL);
    LinearLayout tools = Glass.row(this, top);
    flashChip = Glass.chip(this, tools, "⚡ Off", v -> {
      flash = flash == ImageCapture.FLASH_MODE_OFF ? ImageCapture.FLASH_MODE_AUTO : flash == ImageCapture.FLASH_MODE_AUTO ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF;
      flashChip.setText(flash == ImageCapture.FLASH_MODE_OFF ? "⚡ Off" : flash == ImageCapture.FLASH_MODE_AUTO ? "⚡ Auto" : "⚡ On");
      Glass.lit(flashChip, flash != ImageCapture.FLASH_MODE_OFF);
      if (capture != null) capture.setFlashMode(flash);
      if (camera != null && videoMode) camera.getCameraControl().enableTorch(flash == ImageCapture.FLASH_MODE_ON);
    });
    rawChip = Glass.chip(this, tools, "RAW", v -> {
      if (!rawReady) { hint.setText("RAW isn't offered by this camera in this mode."); return; }
      raw = !raw; if (raw) live = false; Glass.lit(rawChip, raw); start();
    });
    ratioChip = Glass.chip(this, tools, "3:4", v -> {
      if (recording != null) return;
      ratio = (ratio + 1) % 4; ratioChip.setText(RATIO_NAMES[ratio]); clearSubject(); layoutBox(); });
    drawChip = Glass.chip(this, tools, "⬚ Frame", v -> {
      overlay.drawing = !overlay.drawing; Glass.lit(drawChip, overlay.drawing);
      if (overlay.drawing) hint.setText("Drag on the picture to draw your frame."); else clearSubject();
    });
    Glass.chip(this, tools, "✦ Scan", v -> { if (tracker.locked()) { clearSubject(); hint.setText(IDLE); } else scan(); });
    poseChip = Glass.chip(this, tools, "🧍 Pose", v -> posePicker());
    Glass.chip(this, tools, "•••", v -> sheet.setVisibility(sheet.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
    hint = new TextView(this); hint.setTextColor(Color.WHITE); hint.setGravity(Gravity.CENTER); hint.setTextSize(13);
    hint.setShadowLayer(6, 0, 1, Color.BLACK); hint.setPadding(dp(14), dp(6), dp(14), dp(6));
    top.addView(hint, -1, -2);
    sheet = new LinearLayout(this); sheet.setOrientation(LinearLayout.VERTICAL); sheet.setBackground(Glass.bg(this, 22));
    sheet.setPadding(dp(6), dp(8), dp(6), dp(8)); sheet.setVisibility(View.GONE);
    buildSheet();
    top.addView(sheet, -1, -2);
    root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

    // Bottom stack
    LinearLayout bottom = new LinearLayout(this); bottom.setOrientation(LinearLayout.VERTICAL); bottom.setGravity(Gravity.CENTER_HORIZONTAL);
    panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
    bottom.addView(panel, -1, -2);
    arc = new ZoomArc(this); arc.setVisibility(View.GONE);
    arc.changed = z -> { setZoom(z); arc.removeCallbacks(hideArc); };
    arc.released = () -> arc.postDelayed(hideArc, 1500);
    bottom.addView(arc, -1, dp(96));
    zoomRow = new LinearLayout(this); zoomRow.setGravity(Gravity.CENTER);
    bottom.addView(zoomRow, -2, -2);
    carousel = new HorizontalScrollView(this); carousel.setHorizontalScrollBarEnabled(false); carousel.setClipToPadding(false);
    modeRow = new LinearLayout(this); carousel.addView(modeRow);
    for (String name : MODES) {
      TextView m = new TextView(this); m.setText(name); m.setTextSize(13); m.setLetterSpacing(.08f); m.setGravity(Gravity.CENTER);
      m.setTypeface(Typeface.DEFAULT_BOLD); m.setTextColor(name.equals(mode) ? Ui.ACCENT : Color.WHITE); m.setShadowLayer(4, 0, 1, Color.BLACK);
      m.setPadding(dp(12), 0, dp(12), 0);
      m.setOnClickListener(v -> setMode(name));
      modeRow.addView(m, -2, dp(40));
    }
    bottom.addView(carousel, -1, -2);
    pauseChip = Glass.chip(this, null, "❚❚ Pause", v -> {
      if (recording == null) return;
      paused = !paused; if (paused) recording.pause(); else recording.resume();
      pauseChip.setText(paused ? "● Resume" : "❚❚ Pause");
    });
    pauseChip.setVisibility(View.GONE); bottom.addView(pauseChip, -2, dp(38));
    FrameLayout middle = new FrameLayout(this);
    thumbnail = new ImageView(this); thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
    thumbnail.setBackground(Glass.bg(this, 12)); thumbnail.setClipToOutline(true); thumbnail.setContentDescription("Library");
    thumbnail.setOnClickListener(v -> startActivity(new Intent(this, LibraryActivity.class)));
    FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER_VERTICAL | Gravity.LEFT); l.leftMargin = dp(28);
    middle.addView(thumbnail, l);
    shutter = new View(this); shutter.setContentDescription("Shutter");
    setShutter(false);
    var gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
      @Override public boolean onSingleTapUp(MotionEvent e) { press(); return true; }
      @Override public void onLongPress(MotionEvent e) { quickTake(); }
    });
    shutter.setOnTouchListener((v, e) -> {
      gestures.onTouchEvent(e);
      if (e.getAction() == MotionEvent.ACTION_DOWN) v.animate().scaleX(.9f).scaleY(.9f).setDuration(80);
      if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
        v.animate().scaleX(1).scaleY(1).setDuration(120);
        if (quickTake) endQuickTake();
      }
      return true;
    });
    shutter.setOnClickListener(v -> press());     // used by accessibility services
    middle.addView(shutter, new FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER));
    TextView flip = Glass.chip(this, null, "⟲", v -> {
      if (recording != null) return;
      v.animate().rotationBy(180);
      lens = lens == CameraSelector.LENS_FACING_BACK ? CameraSelector.LENS_FACING_FRONT : CameraSelector.LENS_FACING_BACK;
      clearSubject(); manual = false; raw = false; start();
    });
    flip.setTextSize(22); flip.setContentDescription("Switch camera"); flip.setBackground(Glass.bg(this, 26));
    FrameLayout.LayoutParams r = new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER_VERTICAL | Gravity.RIGHT); r.rightMargin = dp(28);
    middle.addView(flip, r);
    bottom.addView(middle, -1, dp(96));
    root.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    root.addOnLayoutChangeListener((v, a, b, c, d, oa, ob, oc, od) -> { if (c - a != oc - oa || d - b != od - ob) v.post(this::layoutBox); });
    setContentView(root);
    root.post(() -> centreMode(false));
  }

  private void buildSheet() {
    LinearLayout one = Glass.row(this, sheet);
    sceneChip = Glass.chip(this, one, SCENES[0], v -> { scene = (scene + 1) % 3; raw = false; live = false; start(); });
    Glass.chip(this, one, WB[0], v -> { wb = (wb + 1) % WB.length; ((TextView) v).setText(WB[wb]); apply(); });
    Glass.chip(this, one, "Timer off", v -> { timer = timer == 0 ? 3 : timer == 3 ? 10 : 0; ((TextView) v).setText(timer == 0 ? "Timer off" : "Timer " + timer + "s"); });
    Glass.chip(this, one, "Live off", v -> { if (recording != null) return; live = !live; raw = false; ((TextView) v).setText(live ? "Live on" : "Live off"); start(); });
    Glass.chip(this, one, "Align shutter on", v -> { autoShot = !autoShot; ((TextView) v).setText(autoShot ? "Align shutter on" : "Align shutter off"); });
    LinearLayout two = Glass.row(this, sheet);
    Glass.chip(this, two, "Video: 4K", v -> { if (recording != null) return; quality = (quality + 1) % 3; ((TextView) v).setText(new String[]{"Video: 4K", "Video: 1080p", "Video: 720p"}[quality]); start(); });
    fpsChip = Glass.chip(this, two, "30 fps", v -> { if (recording != null) return; wantSixty = !wantSixty; fpsChip.setText(wantSixty ? "60 fps" : "30 fps"); start(); });
    Glass.chip(this, two, "Stabilise on", v -> { if (recording != null) return; stabilise = !stabilise; ((TextView) v).setText(stabilise ? "Stabilise on" : "Stabilise off"); start(); });
    Glass.chip(this, two, "Grid", v -> { overlay.grid = !overlay.grid; overlay.invalidate(); });
    Glass.chip(this, two, "Level", v -> { assist.level = !assist.level; assist.invalidate(); });
    Glass.chip(this, two, "Histogram + peaking", v -> { assist.scopes = !assist.scopes; assist.invalidate(); });
    LinearLayout three = Glass.row(this, sheet);
    Glass.chip(this, three, "Import photo", v -> picker.launch("image/*"));
    Glass.chip(this, three, "Edit video", v -> videoPicker.launch("video/*"));
    Glass.chip(this, three, "What this phone supports", v -> supports());
    Glass.slider(this, sheet, "Exposure", 100, 50, p -> {
      if (camera == null) return;
      Range<Integer> range = camera.getCameraInfo().getExposureState().getExposureCompensationRange();
      camera.getCameraControl().setExposureCompensationIndex(Math.round(range.getLower() + (range.getUpper() - range.getLower()) * p / 100f));
    });
  }

  private void supports() {
    if (camera == null) return;
    var info = camera.getCameraInfo(); var z = info.getZoomState().getValue();
    var caps = Recorder.getVideoCapabilities(info);
    boolean uhd = caps.getSupportedQualities(DynamicRange.SDR).contains(Quality.UHD);
    Integer[] oisModes = null;
    int[] ois = Camera2CameraInfo.from(info).getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
    String text = "Zoom: " + ZoomArc.label(z.getMinZoomRatio()) + "× to " + ZoomArc.label(z.getMaxZoomRatio()) + "× (above the optical lenses it is digital)\n"
        + "4K video: " + yes(uhd) + "\n60 fps: " + yes(sixty(info)) + "\nVideo stabilisation: " + yes(caps.isStabilizationSupported())
        + "\nOptical stabilisation: " + yes(ois != null && ois.length > 1) + "\nManual ISO and shutter: " + yes(isoRange != null)
        + "\nManual focus: " + yes(closest > 0) + "\nRAW: " + yes(rawReady) + "\nFlash: " + yes(info.hasFlashUnit());
    new android.app.AlertDialog.Builder(this).setTitle("This camera").setMessage(text).setPositiveButton("OK", null).show();
  }
  private static String yes(boolean b) { return b ? "yes" : "no"; }
  private static boolean sixty(CameraInfo info) {
    for (Range<Integer> r : info.getSupportedFrameRateRanges()) if (r.getUpper() == 60) return true;
    return false;
  }

  private void posePicker() {
    var dialog = new android.app.Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar);
    LinearLayout page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setBackgroundColor(0xff0b0b0d); page.setFitsSystemWindows(true);
    LinearLayout tabs = Glass.row(this, page);
    GridView grid = new GridView(this); grid.setNumColumns(3);
    int[] stance = {0};
    BaseAdapter adapter = new BaseAdapter() {
      public int getCount() { return Poses.ARMS.length; }
      public Object getItem(int i) { return i; }
      public long getItemId(int i) { return i; }
      public View getView(int i, View old, ViewGroup parent) {
        int index = stance[0] * Poses.ARMS.length + i;
        LinearLayout cell = new LinearLayout(CameraActivity.this); cell.setOrientation(LinearLayout.VERTICAL); cell.setGravity(Gravity.CENTER);
        ImageView v = new ImageView(CameraActivity.this);
        Bitmap b = Bitmap.createBitmap(dp(100), dp(160), Bitmap.Config.ARGB_8888);
        Poses.draw(new Canvas(b), index, new RectF(0, 0, b.getWidth(), b.getHeight()), new Paint(Paint.ANTI_ALIAS_FLAG), Color.WHITE);
        v.setImageBitmap(b);
        TextView t = new TextView(CameraActivity.this); t.setText(Poses.ARMS[i]); t.setTextColor(Color.WHITE); t.setTextSize(11); t.setGravity(Gravity.CENTER);
        cell.addView(v); cell.addView(t); cell.setPadding(0, dp(8), 0, dp(8)); cell.setContentDescription(Poses.name(index));
        return cell;
      }
    };
    TextView[] chips = new TextView[Poses.STANCES.length];
    for (int i = 0; i < Poses.STANCES.length; i++) {
      int index = i;
      chips[i] = Glass.chip(this, tabs, Poses.STANCES[i], v -> { stance[0] = index; for (int j = 0; j < chips.length; j++) Glass.lit(chips[j], j == index); adapter.notifyDataSetChanged(); });
    }
    Glass.lit(chips[0], true);
    Glass.chip(this, page, "Turn pose guide off", v -> { overlay.pose = -1; overlay.invalidate(); Glass.lit(poseChip, false); dialog.dismiss(); });
    grid.setAdapter(adapter);
    grid.setOnItemClickListener((a, v, i, id) -> {
      if (!mode.equals("PHOTO") && recording == null) setMode("PHOTO");
      overlay.pose = stance[0] * Poses.ARMS.length + i; overlay.invalidate(); Glass.lit(poseChip, true);
      hint.setText(Poses.name(overlay.pose)); dialog.dismiss();
    });
    page.addView(grid, -1, -1);
    dialog.setContentView(page); dialog.show();
  }

  private void matchPose() {
    Bitmap frame = preview.getBitmap();
    if (frame == null) return;
    int chosen = overlay.pose;
    poses.check(frame, chosen, (score, tip) -> {
      if (isDestroyed() || overlay.pose != chosen) return;
      hint.setText("Pose match " + score + "%. " + tip);
      setShutter(score >= 80);
      poseSteady = score >= 80 ? poseSteady + 1 : 0;
      if (autoShot && poseSteady >= 3 && !counting) {
        poseSteady = 0; overlay.pose = -1; overlay.invalidate(); Glass.lit(poseChip, false); setShutter(false); shoot();
      }
    });
  }

  private static boolean centred(RectF t) { return Math.abs(t.centerX() - .5f) <= .07f && Math.abs(t.centerY() - .5f) <= .07f; }

  private static void scale(RectF r, float k) {
    r.set(.5f + (r.left - .5f) * k, .5f + (r.top - .5f) * k, .5f + (r.right - .5f) * k, .5f + (r.bottom - .5f) * k);
  }

  private void setShutter(boolean lined) {
    var ring = new android.graphics.drawable.GradientDrawable();
    ring.setShape(android.graphics.drawable.GradientDrawable.OVAL); ring.setStroke(dp(4), lined ? Ui.ACCENT : Color.WHITE);
    var disc = new android.graphics.drawable.GradientDrawable();
    boolean recordingNow = recording != null;
    disc.setShape(recordingNow ? android.graphics.drawable.GradientDrawable.RECTANGLE : android.graphics.drawable.GradientDrawable.OVAL);
    disc.setCornerRadius(dp(8));
    disc.setColor(videoMode ? 0xffff453a : lined ? Ui.ACCENT : Color.WHITE);
    var layers = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{ring, disc});
    int inset = dp(recordingNow ? 24 : 7); layers.setLayerInset(1, inset, inset, inset, inset);
    shutter.setBackground(layers);
  }

  private void centreMode(boolean smooth) {
    carousel.post(() -> {
      modeRow.setPadding(carousel.getWidth() / 2, 0, carousel.getWidth() / 2, 0);
      carousel.post(() -> {
        View v = modeRow.getChildAt(java.util.Arrays.asList(MODES).indexOf(mode));
        int x = v.getLeft() - (carousel.getWidth() - v.getWidth()) / 2;
        if (smooth) carousel.smoothScrollTo(x, 0); else carousel.scrollTo(x, 0);
      });
    });
  }

  private void setMode(String name) {
    if (recording != null || counting) return;
    mode = name; Glass.tick(modeRow); clearSubject(); sheet.setVisibility(View.GONE);
    for (int i = 0; i < MODES.length; i++) ((TextView) modeRow.getChildAt(i)).setTextColor(MODES[i].equals(name) ? Ui.ACCENT : Color.WHITE);
    centreMode(true);
    overlay.pose = -1; Glass.lit(poseChip, false); overlay.matte = name.equals("CINEMATIC"); overlay.invalidate();
    if (focusAnimator != null) focusAnimator.cancel();
    boolean moving = name.equals("VIDEO") || name.equals("SLO-MO") || name.equals("TIME-LAPSE") || name.equals("CINEMATIC");
    videoMode = moving; raw = false; focus = -1; focusA = focusB = -1; glideA = glideB = 0;
    Glass.lit(rawChip, false);
    ratio = moving ? 3 : 0; ratioChip.setText(RATIO_NAMES[ratio]);
    if (name.equals("SLO-MO")) { wantSixty = true; fpsChip.setText("60 fps"); }
    else if (name.equals("VIDEO")) { fpsChip.setText(wantSixty ? "60 fps" : "30 fps"); }
    manual = name.equals("PRO");
    panel.removeAllViews();
    hint.setText(IDLE);
    preview.animate().alpha(.35f).setDuration(90).withEndAction(() -> preview.animate().alpha(1).setStartDelay(250).setDuration(220));
    switch (name) {
      case "VIDEO": glidePanel(); break;
      case "CINEMATIC": glidePanel(); hint.setText("2.39:1 guide. Use Rack focus for focus pulls."); break;
      case "SLO-MO": hint.setText("Records at 60 fps where supported, then saves at half speed."); break;
      case "TIME-LAPSE": hint.setText("Record, then save at 8× or 16×."); break;
      case "PORTRAIT": hint.setText("For people. Pick the bokeh style and strength after the shot."); break;
      case "PRO": proPanel(); break;
      case "FILTERS": filtersPanel(); break;
      default: break;
    }
    layoutBox(); setShutter(false); filterPreview();
  }

  private void proPanel() {
    if (isoRange == null && closest <= 0) { hint.setText("This camera doesn't allow manual controls."); return; }
    LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setBackground(Glass.bg(this, 20));
    LinearLayout row = Glass.row(this, card);
    TextView readout = new TextView(this); readout.setTextColor(Ui.ACCENT); readout.setTextSize(12); row.addView(readout);
    Glass.chip(this, row, "Auto", v -> { manual = false; focus = -1; apply(); readout.setText("Auto exposure  "); });
    if (isoRange != null) {
      Glass.slider(this, card, "ISO", 100, position(iso, isoRange.getLower(), isoRange.getUpper()), p -> {
        iso = (int) Math.round(isoRange.getLower() * Math.pow((double) isoRange.getUpper() / isoRange.getLower(), p / 100.0));
        manual = true; apply(); readout.setText("ISO " + iso + "  " + speed(exposureNs) + "  "); });
      long max = Math.min(timeRange.getUpper(), 1_000_000_000L);
      Glass.slider(this, card, "Shutter", 100, position(exposureNs, timeRange.getLower(), max), p -> {
        exposureNs = Math.round(timeRange.getLower() * Math.pow((double) max / timeRange.getLower(), p / 100.0));
        manual = true; apply(); readout.setText("ISO " + iso + "  " + speed(exposureNs) + "  "); });
      readout.setText("ISO " + iso + "  " + speed(exposureNs) + "  ");
    }
    if (closest > 0) Glass.slider(this, card, "Focus", 100, 0, p -> { focus = p / 100f; apply(); });
    panel.addView(card);
  }
  private static int position(double v, double min, double max) { return (int) Math.round(100 * Math.log(Math.max(min, Math.min(max, v)) / min) / Math.log(max / min)); }

  /** Smooth Glide zoom (A to B) and rack focus, sharing one editable timing curve. */
  private void glidePanel() {
    LinearLayout row = Glass.row(this, panel);
    curve = new GlideCurve(this); curve.setVisibility(View.GONE);
    Glass.chip(this, row, "Set A", v -> { glideA = zoomNow(); ((TextView) v).setText("A " + ZoomArc.label(glideA) + "×"); });
    Glass.chip(this, row, "Set B", v -> { glideB = zoomNow(); ((TextView) v).setText("B " + ZoomArc.label(glideB) + "×"); });
    Glass.chip(this, row, glideSeconds + "s", v -> { glideSeconds = glideSeconds == 2 ? 4 : glideSeconds == 4 ? 8 : 2; ((TextView) v).setText(glideSeconds + "s"); });
    Glass.chip(this, row, "Smooth", v -> { ((TextView) v).setText(curve.next()); curve.setVisibility(View.VISIBLE); });
    Glass.chip(this, row, "Glide ▶", v -> {
      if (glideA == 0 || glideB == 0) { hint.setText("Zoom to the start, tap Set A, zoom to the end, tap Set B."); return; }
      curve.setVisibility(View.GONE); glide(glideA, glideB, glideSeconds * 1000L, curve.interpolator());
    });
    if (mode.equals("CINEMATIC")) {
      LinearLayout focusRow = Glass.row(this, panel);
      Glass.slider(this, panel, "Focus", 100, 0, p -> { if (closest <= 0) { hint.setText("This lens has fixed focus."); return; } focus = p / 100f; apply(); });
      Glass.chip(this, focusRow, "Focus A", v -> { focusA = Math.max(0, focus); ((TextView) v).setText("Focus A ✓"); });
      Glass.chip(this, focusRow, "Focus B", v -> { focusB = Math.max(0, focus); ((TextView) v).setText("Focus B ✓"); });
      Glass.chip(this, focusRow, "Rack ▶", v -> {
        if (focusA < 0 || focusB < 0) { hint.setText("Slide focus, tap Focus A, slide again, tap Focus B."); return; }
        if (focusAnimator != null) focusAnimator.cancel();
        focusAnimator = android.animation.ValueAnimator.ofFloat(focusA, focusB);
        focusAnimator.setDuration(glideSeconds * 1000L); focusAnimator.setInterpolator(curve.interpolator());
        focusAnimator.addUpdateListener(a -> { focus = (float) a.getAnimatedValue(); apply(); });
        focusAnimator.start();
      });
    }
    panel.addView(curve, dp(180), dp(110));
  }

  private void filtersPanel() {
    LinearLayout row = Glass.row(this, panel);
    TextView[] chips = new TextView[Develop.STYLES.length];
    for (int i = 0; i < chips.length; i++) {
      int index = i;
      chips[i] = Glass.chip(this, row, Develop.STYLES[i], v -> { style = index; for (int j = 0; j < chips.length; j++) Glass.lit(chips[j], j == index); filterPreview(); });
    }
    Glass.lit(chips[style], true);
    Glass.slider(this, panel, "Tone", 200, toneAmount + 100, p -> { toneAmount = p - 100; filterPreview(); });
    Glass.slider(this, panel, "Warmth", 200, warmth + 100, p -> { warmth = p - 100; filterPreview(); });
  }

  /** Live look on the viewfinder; the same matrix is applied when the photo is developed. */
  private void filterPreview() {
    View texture = preview.getChildCount() > 0 ? preview.getChildAt(0) : null;
    if (!(texture instanceof TextureView)) return;
    Paint p = null;
    if (mode.equals("FILTERS")) { p = new Paint(); p.setColorFilter(new ColorMatrixColorFilter(Develop.styleMatrix(style, toneAmount, warmth))); }
    ((TextureView) texture).setLayerPaint(p);
  }

  private float zoomNow() {
    if (camera == null) return 1;
    var z = camera.getCameraInfo().getZoomState().getValue();
    return z == null ? 1 : z.getZoomRatio();
  }

  private void setZoom(float ratioWanted) {
    if (camera == null) return;
    var z = camera.getCameraInfo().getZoomState().getValue();
    if (zoomAnimator != null) zoomAnimator.cancel();
    float v = Math.max(z.getMinZoomRatio(), Math.min(z.getMaxZoomRatio(), ratioWanted));
    camera.getCameraControl().setZoomRatio(v); arc.set(v);
  }

  /** Moves in equal ratios per unit of eased time, which looks even to the eye. */
  private void glide(float from, float to, long millis, android.view.animation.Interpolator timing) {
    if (camera == null) return;
    if (zoomAnimator != null) zoomAnimator.cancel();
    zoomAnimator = android.animation.ValueAnimator.ofFloat(0, 1);
    zoomAnimator.setDuration(millis); zoomAnimator.setInterpolator(timing);
    zoomAnimator.addUpdateListener(a -> {
      float v = (float) (from * Math.pow(to / from, (float) a.getAnimatedValue()));
      camera.getCameraControl().setZoomRatio(v); arc.set(v);
    });
    zoomAnimator.start();
  }

  private void showArc() {
    arc.removeCallbacks(hideArc); arc.animate().cancel(); arc.setAlpha(1); arc.setVisibility(View.VISIBLE); arc.postDelayed(hideArc, 2500);
  }
  private void zoomArcSync() {
    if (camera != null && zoomRow.getChildCount() > 0) for (int i = 0; i < zoomRow.getChildCount(); i++) {
      TextView t = (TextView) zoomRow.getChildAt(i); float stop = (float) t.getTag();
      Glass.lit(t, Math.abs(zoomNow() - stop) < .05f);
    }
  }

  private void zoomButtons() {
    zoomRow.removeAllViews();
    var z = camera.getCameraInfo().getZoomState().getValue();
    float min = z.getMinZoomRatio(), max = z.getMaxZoomRatio();
    arc.min = min; arc.max = max; arc.set(z.getZoomRatio());
    for (float stop : new float[]{min < .95f ? min : 0, 1, 2, 3, 5}) {
      if (stop == 0 || stop > max + .01f) continue;
      TextView t = Glass.chip(this, zoomRow, ZoomArc.label(stop) + "×", v -> {
        glide(zoomNow(), stop, 450, new android.view.animation.DecelerateInterpolator());
      });
      t.setTag(stop);
      t.setOnLongClickListener(v -> { showArc(); return true; });
    }
    zoomArcSync();
  }

  private void press() {
    Glass.tick(shutter); sheet.setVisibility(View.GONE);
    if (videoMode) {
      if (recording != null) { recording.stop(); return; }
      if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record(true);
      else microphone.launch(Manifest.permission.RECORD_AUDIO);
    } else if (timer == 0) shoot();
    else if (!counting) { counting = true; count(timer); }
  }

  /** Hold the shutter in Photo mode to record until you let go. */
  private void quickTake() {
    if (!mode.equals("PHOTO") || recording != null || counting) return;
    shutter.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    quickTake = true; videoMode = true; raw = false; pendingRecord = true; start();
  }
  private void endQuickTake() {
    quickTake = false; pendingRecord = false;
    if (recording != null) recording.stop(); else { videoMode = false; start(); }
  }

  private void count(int left) {
    if (!visible) { counting = false; return; }
    if (left == 0) { counting = false; hint.setText(""); shoot(); return; }
    hint.setText(String.valueOf(left)); Glass.tick(hint);
    hint.postDelayed(() -> count(left - 1), 1000);
  }

  private void record(boolean sound) {
    if (video == null || recording != null) return;
    var values = new android.content.ContentValues();
    values.put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, "Thirdline_" + System.currentTimeMillis() + ".mp4");
    values.put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4");
    if (Build.VERSION.SDK_INT >= 29) values.put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "Movies/Thirdline");
    var out = new MediaStoreOutputOptions.Builder(getContentResolver(), android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        .setContentValues(values).build();
    try {
      var pending = video.getOutput().prepareRecording(this, out);
      if (sound && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        pending = pending.withAudioEnabled();
      paused = false;
      String started = mode;
      recording = pending.start(ContextCompat.getMainExecutor(this), event -> {
        if (event instanceof VideoRecordEvent.Status) {
          long seconds = event.getRecordingStats().getRecordedDurationNanos() / 1_000_000_000L;
          hint.setText(String.format(Locale.US, "● %02d:%02d%s", seconds / 60, seconds % 60, paused ? " paused" : ""));
        } else if (event instanceof VideoRecordEvent.Finalize) {
          recording = null; pauseChip.setVisibility(View.GONE); pauseChip.setText("❚❚ Pause");
          VideoRecordEvent.Finalize done = (VideoRecordEvent.Finalize) event;
          hint.setText(done.hasError() && done.getError() != VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE
              ? "The video couldn't be saved." : "Video saved to Movies/Thirdline");
          android.net.Uri saved = done.getOutputResults().getOutputUri();
          if (mode.equals("PHOTO") && videoMode) { videoMode = false; if (visible) start(); }
          setShutter(false);
          float speed = started.equals("SLO-MO") ? .5f : started.equals("TIME-LAPSE") ? 8 : 0;
          if (speed != 0 && visible && !android.net.Uri.EMPTY.equals(saved))
            startActivity(new Intent(this, VideoActivity.class).setData(saved).putExtra("speed", speed));
        }
      });
      if (!quickTake) pauseChip.setVisibility(View.VISIBLE);
      setShutter(false);
    } catch (Exception e) { hint.setText("Couldn't start recording."); }
  }

  private void layoutBox() {
    int w = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight(), h = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
    if (w <= 0 || h <= 0) return;
    int bw = w, bh = w * RATIOS[ratio][1] / RATIOS[ratio][0];
    if (bh > h) { bh = h; bw = h * RATIOS[ratio][0] / RATIOS[ratio][1]; }
    FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(bw, bh, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    p.topMargin = ratio == 3 ? (h - bh) / 2 : Math.min(h - bh, dp(92));
    box.setLayoutParams(p);
    box.post(this::start);
  }

  private void start() {
    if (recording != null) return;
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
    var future = ProcessCameraProvider.getInstance(this);
    future.addListener(() -> {
      try {
        ProcessCameraProvider provider = future.get();
        Preview p = new Preview.Builder().build();
        p.setSurfaceProvider(preview.getSurfaceProvider());
        CameraSelector selector = new CameraSelector.Builder().requireLensFacing(lens).build();
        if (scene != 0 && !videoMode) {
          if (extensions == null) {
            var loading = ExtensionsManager.getInstanceAsync(this, provider);
            loading.addListener(() -> {
              try { extensions = loading.get(); } catch (Exception e) { scene = 0; }
              start();
            }, ContextCompat.getMainExecutor(this));
            return;
          }
          int wanted = scene == 1 ? ExtensionMode.HDR : ExtensionMode.NIGHT;
          if (extensions.isExtensionAvailable(selector, wanted)) selector = extensions.getExtensionEnabledCameraSelector(selector, wanted);
          else { hint.setText("This phone doesn't offer " + SCENES[scene] + " to apps."); scene = 0; }
        }
        sceneChip.setText(SCENES[scene]); Glass.lit(sceneChip, scene != 0);
        rawReady = scene == 0 && !videoMode && ImageCapture.getImageCaptureCapabilities(provider.getCameraInfo(selector))
            .getSupportedOutputFormats().contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG);
        raw = raw && rawReady;
        ViewPort port = new ViewPort.Builder(new Rational(RATIOS[ratio][0], RATIOS[ratio][1]), Surface.ROTATION_0).build();
        float keepZoom = zoomNow();
        try { bind(provider, selector, port, p); }
        catch (Exception e) {
          if (!raw) throw e;
          raw = false; rawReady = false; bind(provider, selector, port, p);
          hint.setText("RAW isn't available on this camera.");
        }
        Glass.lit(rawChip, raw); rawChip.setAlpha(rawReady ? 1 : .4f);
        Camera2CameraInfo info = Camera2CameraInfo.from(camera.getCameraInfo());
        int[] caps = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        boolean sensor = false;
        if (caps != null) for (int c : caps) sensor |= c == CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR;
        isoRange = sensor ? info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) : null;
        timeRange = sensor ? info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) : null;
        if (timeRange == null) isoRange = null;
        Float near = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        closest = near == null ? 0 : near;
        if (mode.equals("PRO")) { panel.removeAllViews(); proPanel(); }
        if (videoMode && flash == ImageCapture.FLASH_MODE_ON) camera.getCameraControl().enableTorch(true);
        if (quickTake) camera.getCameraControl().setZoomRatio(keepZoom);
        zoomButtons(); apply(); preview.post(this::filterPreview);
        if (pendingRecord) {
          pendingRecord = false;
          record(ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED);
        }
      } catch (Exception e) { hint.setText("Camera unavailable: " + e.getMessage()); }
    }, ContextCompat.getMainExecutor(this));
  }

  private void bind(ProcessCameraProvider provider, CameraSelector selector, ViewPort port, Preview p) {
    provider.unbindAll();
    if (videoMode) {
      CameraInfo info = provider.getCameraInfo(selector);
      Quality top = quality == 0 ? Quality.UHD : quality == 1 ? Quality.FHD : Quality.HD;
      Recorder recorder = new Recorder.Builder().setQualitySelector(
          QualitySelector.from(top, FallbackStrategy.lowerQualityOrHigherThan(top))).build();
      VideoCapture.Builder<Recorder> builder = new VideoCapture.Builder<>(recorder);
      if (stabilise && Recorder.getVideoCapabilities(info).isStabilizationSupported()) builder.setVideoStabilizationEnabled(true);
      int fps = mode.equals("CINEMATIC") ? 24 : wantSixty ? 60 : 30;
      Range<Integer> chosen = null;
      for (Range<Integer> r : info.getSupportedFrameRateRanges())
        if (r.getUpper() == fps && (chosen == null || r.getLower() > chosen.getLower())) chosen = r;
      if (chosen != null) builder.setTargetFrameRate(chosen);
      else if (fps != 30) hint.setText("This camera doesn't offer " + fps + " fps to apps. Using its default.");
      video = builder.build(); capture = null;
      try {
        camera = provider.bindToLifecycle(this, selector, new UseCaseGroup.Builder().setViewPort(port).addUseCase(p).addUseCase(video).build());
      } catch (Exception e) {
        video = VideoCapture.withOutput(recorder); provider.unbindAll();
        camera = provider.bindToLifecycle(this, selector, new UseCaseGroup.Builder().setViewPort(port).addUseCase(p).addUseCase(video).build());
        hint.setText("That video setting isn't supported here. Using safe defaults.");
      }
      return;
    }
    video = null;
    capture = new ImageCapture.Builder().setFlashMode(flash).setJpegQuality(100)
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
        .setOutputFormat(raw ? ImageCapture.OUTPUT_FORMAT_RAW_JPEG : ImageCapture.OUTPUT_FORMAT_JPEG).build();
    UseCaseGroup.Builder group = new UseCaseGroup.Builder().setViewPort(port).addUseCase(p).addUseCase(capture);
    if (live && !raw && scene == 0) {
      video = VideoCapture.withOutput(new Recorder.Builder().setQualitySelector(
          QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD))).build());
      try { camera = provider.bindToLifecycle(this, selector, group.addUseCase(video).build()); return; }
      catch (Exception e) {
        live = false; video = null; hint.setText("Live photos aren't supported by this camera.");
        provider.unbindAll();
        group = new UseCaseGroup.Builder().setViewPort(port).addUseCase(p).addUseCase(capture);
      }
    }
    camera = provider.bindToLifecycle(this, selector, group.build());
  }

  /** All Camera2 overrides go in one request: white balance, focus and manual exposure. */
  private void apply() {
    if (camera == null) return;
    CaptureRequestOptions.Builder options = new CaptureRequestOptions.Builder();
    if (wb != 0) options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, WB_MODES[wb]);
    if (focus >= 0 && closest > 0) options
        .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
        .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, closest * focus);
    if (manual && isoRange != null) {
      iso = isoRange.clamp(iso); exposureNs = Math.max(timeRange.getLower(), Math.min(Math.min(timeRange.getUpper(), 1_000_000_000L), exposureNs));
      options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
          .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
          .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureNs);
    }
    Camera2CameraControl.from(camera.getCameraControl()).setCaptureRequestOptions(options.build());
  }

  private static String speed(long ns) {
    double s = ns / 1e9;
    return s >= .5 ? String.format(Locale.US, "%.1fs", s) : "1/" + Math.round(1 / s) + "s";
  }

  private void shoot() {
    if (capture == null || camera == null || !shutter.isEnabled()) return;
    shutter.setEnabled(false);
    File item = Library.create(this);
    var meta = new ImageCapture.Metadata(); meta.setReversedHorizontal(lens == CameraSelector.LENS_FACING_FRONT);
    var jpeg = new ImageCapture.OutputFileOptions.Builder(Library.photo(item)).setMetadata(meta).build();
    String specs = ZoomArc.label(zoomNow()) + "x" + (manual && isoRange != null ? "  ISO " + iso + "  " + speed(exposureNs) : "");
    String shotMode = mode; int shotStyle = style, shotTone = toneAmount, shotWarmth = warmth;
    boolean wantRaw = raw, clip = live && video != null && !videoMode;
    var callback = new ImageCapture.OnImageSavedCallback() {
      int remaining = (wantRaw ? 2 : 1) + (clip ? 1 : 0); boolean failed;
      public void onImageSaved(ImageCapture.OutputFileResults r) {
        if (--remaining > 0 || failed) return;
        shutter.setEnabled(true); saved(item, specs, shotMode, shotStyle, shotTone, shotWarmth);
      }
      public void onError(ImageCaptureException e) {
        if (failed) return;
        failed = true; shutter.setEnabled(true); Library.delete(item); hint.setText("Couldn't take the photo. Try again.");
      }
    };
    preview.animate().alpha(.2f).setDuration(60).withEndAction(() -> preview.animate().alpha(1).setDuration(160));
    if (clip) {
      try {
        Recording moment = video.getOutput().prepareRecording(this, new FileOutputOptions.Builder(Library.live(item)).build())
            .start(ContextCompat.getMainExecutor(this), event -> { if (event instanceof VideoRecordEvent.Finalize) callback.onImageSaved(null); });
        hint.setText("Live: hold still…"); hint.postDelayed(moment::stop, 2000);
      } catch (Exception e) { callback.remaining--; }
    }
    if (wantRaw) capture.takePicture(new ImageCapture.OutputFileOptions.Builder(Library.raw(item)).build(), jpeg, ContextCompat.getMainExecutor(this), callback);
    else capture.takePicture(jpeg, ContextCompat.getMainExecutor(this), callback);
  }

  /** Keeps the untouched original in the app library and puts a copy in the phone gallery. */
  private void saved(File item, String specs, String shotMode, int shotStyle, int shotTone, int shotWarmth) {
    String date = new java.text.SimpleDateFormat("yyyy.MM.dd", Locale.US).format(new java.util.Date());
    try {
      var o = new org.json.JSONObject().put("specs", specs).put("date", date);
      if (shotMode.equals("FILTERS")) o.put("style", shotStyle).put("styleTone", shotTone).put("styleWarmth", shotWarmth);
      if (shotMode.equals("PORTRAIT")) o.put("blur", 55).put("bokeh", 0);
      Library.write(item, o);
    } catch (org.json.JSONException ignored) {}
    hint.setText("Saved"); showLatest();
    if (shotMode.equals("PORTRAIT") || shotMode.equals("FILTERS"))
      startActivity(new Intent(this, EditActivity.class).putExtra("item", item.getName()));
    else {
      var app = getApplicationContext();
      new Thread(() -> Library.toGallery(app, Library.photo(item), "Thirdline_" + item.getName() + ".jpg", "image/jpeg")).start();
    }
  }

  private void showLatest() {
    var items = Library.list(this);
    if (items.isEmpty()) { thumbnail.setImageDrawable(null); return; }
    File file = Library.thumb(items.get(0));
    var o = new BitmapFactory.Options();
    if (!file.exists()) { file = Library.photo(items.get(0)); o.inSampleSize = 8; }
    Bitmap b = BitmapFactory.decodeFile(file.getPath(), o);
    if (b != null) try {
      int turn = new androidx.exifinterface.media.ExifInterface(file).getRotationDegrees();
      if (turn != 0) { Matrix m = new Matrix(); m.postRotate(turn); b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true); }
    } catch (java.io.IOException ignored) {}
    thumbnail.setImageBitmap(b);
  }

  private void scan() {
    Bitmap frame = preview.getBitmap();
    if (frame == null) return;
    clearSubject(); hint.setText("Reading the scene…");
    coach.scan(frame, (float) RATIOS[ratio][0] / RATIOS[ratio][1], plan -> {
      if (isDestroyed()) return;
      follow(plan.frame, plan.subject);
      advice = plan.tips.isEmpty() ? "" : String.join(" ", plan.tips.subList(0, Math.min(2, plan.tips.size())));
      guide(overlay.target);
    });
  }

  private void follow(RectF frame, RectF subject) {
    Bitmap now = preview.getBitmap();
    home = new RectF(frame); overlay.target = new RectF(frame);
    steady = 0; lastZoom = zoomNow(); 
    if (now != null) { tracker.lock(now, subject); anchor = new RectF(subject); overlay.subject = new RectF(subject); }
    overlay.invalidate();
  }

  private void clearSubject() {
    tracker.clear(); home = null; steady = 0; anchor = null; advice = "";
    overlay.target = null; overlay.subject = null; overlay.lined = false; overlay.invalidate();
    if (shutter != null) setShutter(false);
  }

  /** Once the frame is centred, move in on it, then take the photo. */
  private void drive(RectF t) {
    if (!autoShot || camera == null || !shutter.isEnabled() || !centred(t)) { steady = 0; return; }
    float fill = Math.max(t.width(), t.height());
    var state = camera.getCameraInfo().getZoomState().getValue();
    if (fill < .86f && state.getZoomRatio() < state.getMaxZoomRatio() - .05f) {
      steady = 0;
      setZoom(Math.min(state.getMaxZoomRatio(), state.getZoomRatio() * Math.min(1.07f, .9f / fill)));
      hint.setText("Hold steady, moving in…");
    } else if (++steady >= 6) {
      clearSubject(); hint.setText("Framed"); if (!videoMode) shoot();
    } else hint.setText("Hold it…");
  }

  private final Runnable track = new Runnable() {
    public void run() {
      if (!visible) return;
      if (++ticks % 4 == 0 && mode.equals("PHOTO") && overlay.pose >= 0 && !counting) matchPose();
      if (ticks % 4 == 0 && assist.scopes) {
        Bitmap look = preview.getBitmap();
        if (look != null) {
          if (assist.scopes) assist.analyse(look);
          
        }
      }
      Bitmap now = tracker.locked() ? preview.getBitmap() : null;
      float z = zoomNow();
      if (now != null && Math.abs(z / lastZoom - 1) > .01f) {
        // Zoom scales the picture about its centre: move the frame with it and lock again.
        float k = z / lastZoom; lastZoom = z;
        scale(home, k); scale(anchor, k); overlay.target = new RectF(home);
        tracker.lock(now, anchor); overlay.invalidate();
      } else if (now != null) {
        RectF found = tracker.update(now);
        if (found != null) {
          overlay.subject = found; overlay.target = new RectF(home);
          overlay.target.offset(found.centerX() - anchor.centerX(), found.centerY() - anchor.centerY());
          if (overlay.subject != null && anchor.width() > .3f) overlay.subject = null;
          guide(overlay.target);
          drive(overlay.target);
        } else if (tracker.lost > 8) {
          clearSubject(); hint.setText("Lost the frame. Draw it again or tap ✦.");
        }
        overlay.invalidate();
      }
      zoomArcSync();
      overlay.postDelayed(this, 120);
    }
  };

  private static boolean lined(float dx, float dy) { return Math.abs(dx) <= .07f && Math.abs(dy) <= .07f; }

  private void guide(RectF t) {
    float dx = t.centerX() - .5f, dy = t.centerY() - .5f, fill = Math.max(t.width(), t.height());
    StringBuilder s = new StringBuilder();
    if (Math.abs(dx) > .06f) s.append(dx < 0 ? "Turn left. " : "Turn right. ");
    if (Math.abs(dy) > .06f) s.append(dy < 0 ? "Tilt up. " : "Tilt down. ");
    if (fill < .85f && !(autoShot && lined(dx, dy))) s.append(String.format(java.util.Locale.US, "Zoom in about %.1fx.", Math.min(1 / fill, 4f)));
    boolean lined = Math.abs(dx) <= .06f && Math.abs(dy) <= .06f;
    setShutter(lined); overlay.lined = lined;
    if (Math.abs(overlay.roll) > 3 && Math.abs(overlay.roll) < 30) s.append("Level the phone. ");
    hint.setText((s.length() == 0 ? "Lined up. Shoot!" : s.toString().trim()) + (advice.isEmpty() ? "" : "\n" + advice));
  }

  @Override protected void onDestroy() { super.onDestroy(); coach.close(); poses.close(); }

  @Override protected void onResume() {
    super.onResume();
    showLatest();
    visible = true; overlay.removeCallbacks(track); overlay.post(track);
    Sensor g = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    if (g != null) sensors.registerListener(this, g, SensorManager.SENSOR_DELAY_UI);
  }
  @Override protected void onPause() { super.onPause(); if (recording != null) recording.stop(); visible = false; counting = false; clearSubject(); sensors.unregisterListener(this); }
  @Override public void onSensorChanged(SensorEvent e) {
    float roll = (float) Math.toDegrees(Math.atan2(e.values[0], e.values[1]));
    if (assist.level) { assist.roll = roll; assist.invalidate(); }
    if (Math.abs(roll - overlay.roll) > .5f) { overlay.roll = roll; overlay.invalidate(); }
  }
  @Override public void onAccuracyChanged(Sensor s, int a) {}
}
