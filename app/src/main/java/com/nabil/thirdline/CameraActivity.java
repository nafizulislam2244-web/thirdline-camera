package com.nabil.thirdline;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.util.Rational;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import androidx.camera.camera2.interop.*;
import androidx.camera.extensions.ExtensionMode;
import androidx.camera.extensions.ExtensionsManager;
import androidx.camera.video.*;
import java.io.File;

@androidx.annotation.OptIn(markerClass = ExperimentalCamera2Interop.class)
public class CameraActivity extends ComponentActivity implements SensorEventListener {
  private static final String[] RATIO_NAMES = {"3:4", "4:5", "1:1", "9:16"};
  private static final int[][] RATIOS = {{3, 4}, {4, 5}, {1, 1}, {9, 16}};
  private int ratio, lens = CameraSelector.LENS_FACING_BACK, flash = ImageCapture.FLASH_MODE_OFF;
  private PreviewView preview; private Overlay overlay; private TextView hint;
  private FrameLayout stage, box; private SeekBar zoom, exposure;
  private Camera camera; private ImageCapture capture; private Button shutter;
  private SensorManager sensors;
  private LinearLayout tray, zoomRow; private ImageView thumbnail;
  private Button scanButton; private boolean autoShot = true; private int steady; private float lastZoom = 1;
  private final Tracker tracker = new Tracker();
  private Coach coach; private String advice = "";
  private RectF home, anchor;     // planned frame and subject position when it was planned
  private boolean raw, rawReady, manual, visible;
  private android.util.Range<Integer> isoRange; private android.util.Range<Long> timeRange;
  private static final String[] SCENES = {"Standard", "HDR", "Night"}, WB = {"WB auto", "Sunny", "Cloudy", "Tungsten", "Fluoro"};
  private static final int[] WB_MODES = {CaptureRequest.CONTROL_AWB_MODE_AUTO, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
      CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT, CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT};
  private boolean videoMode, counting; private int scene, wb, timer;
  private ExtensionsManager extensions;
  private VideoCapture<Recorder> video; private Recording recording; private boolean paused;
  private Button pauseButton, sceneButton;
  private android.animation.ValueAnimator zoomAnimator;
  private ActivityResultLauncher<String> microphone;
  private int iso = 200; private long exposureNs = 10_000_000L;
  private LinearLayout manualPanel; private SeekBar isoBar, timeBar; private TextView manualText;
  private Button rawButton, manualButton, ratioButton;
  private ActivityResultLauncher<String> permission, picker;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    permission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
      if (ok) start(); else hint.setText("Allow camera access in Settings to take photos. Import still works.");
    });
    picker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
      if (uri == null) return;
      File item = Library.create(this);
      try { Library.copy(this, uri, Library.photo(item)); open(item, "", takenDate(item)); }
      catch (Exception e) { Library.delete(item); hint.setText("Couldn't import that photo."); }
    });
    coach = new Coach();
    microphone = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> record(ok));

    getWindow().setStatusBarColor(Color.BLACK); getWindow().setNavigationBarColor(Color.BLACK);
    LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Color.BLACK);

    LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
    root.addView(top, new LinearLayout.LayoutParams(-1, dp(52)));
    cell(top, chip("⚡ Off", v -> {
      flash = flash == ImageCapture.FLASH_MODE_OFF ? ImageCapture.FLASH_MODE_AUTO
          : flash == ImageCapture.FLASH_MODE_AUTO ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF;
      ((Button) v).setText(flash == ImageCapture.FLASH_MODE_OFF ? "⚡ Off" : flash == ImageCapture.FLASH_MODE_AUTO ? "⚡ Auto" : "⚡ On");
      if (capture != null) capture.setFlashMode(flash);
    }));
    rawButton = chip("RAW off", v -> {
      if (!rawReady) { hint.setText("This camera doesn't offer RAW to apps."); return; }
      raw = !raw; start();
    });
    cell(top, rawButton);
    cell(top, chip("⌃", v -> {
      boolean show = tray.getVisibility() != View.VISIBLE;
      tray.setVisibility(show ? View.VISIBLE : View.GONE); ((Button) v).setText(show ? "⌄" : "⌃");
    }));
    manualButton = chip("Auto", v -> toggleManual());
    cell(top, manualButton);
    ratioButton = chip("3:4", v -> {
      if (recording != null) return;
      ratio = (ratio + 1) % 4; ((Button) v).setText(RATIO_NAMES[ratio]); clearSubject(); layoutBox(); });
    cell(top, ratioButton);

    stage = new FrameLayout(this);
    box = new FrameLayout(this);
    preview = new PreviewView(this);
    preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
    overlay = new Overlay(this);
    overlay.onSizing = () -> { tracker.clear(); overlay.subject = null; hint.setText("Size your frame. It holds when you lift your finger."); };
    overlay.onDrawn = () -> {
      RectF t = overlay.target;
      follow(t, new RectF(t.centerX() - t.width() / 3, t.centerY() - t.height() / 3, t.centerX() + t.width() / 3, t.centerY() + t.height() / 3));
      overlay.subject = null; advice = ""; guide(t);
    };
    overlay.onTap = (x, y) -> {
      if (camera != null) camera.getCameraControl().startFocusAndMetering(new FocusMeteringAction.Builder(
          preview.getMeteringPointFactory().createPoint(x * preview.getWidth(), y * preview.getHeight())).build());
      RectF s = new RectF(x - .12f, y - .08f, x + .12f, y + .08f);
      follow(new RectF(overlay.target == null ? frameAround(x, y) : overlay.target), s);
      advice = ""; guide(overlay.target);
    };
    box.addView(preview); box.addView(overlay);
    stage.addView(box);

    LinearLayout floating = new LinearLayout(this); floating.setOrientation(LinearLayout.VERTICAL); floating.setGravity(Gravity.CENTER_HORIZONTAL);
    hint = new TextView(this); hint.setGravity(Gravity.CENTER); hint.setTextColor(0xffffb454); hint.setMaxLines(3);
    hint.setShadowLayer(6, 0, 1, Color.BLACK); hint.setText(IDLE); hint.setPadding(dp(16), 0, dp(16), dp(6));
    floating.addView(hint);
    zoomRow = new LinearLayout(this); zoomRow.setBackground(round(0x66000000)); zoomRow.setPadding(dp(4), dp(3), dp(4), dp(3));
    floating.addView(zoomRow, new LinearLayout.LayoutParams(-2, -2));
    FrameLayout.LayoutParams low = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM); low.bottomMargin = dp(10);
    stage.addView(floating, low);
    root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
    stage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol || b - t != ob - ot) v.post(this::layoutBox); });

    tray = new LinearLayout(this); tray.setOrientation(LinearLayout.VERTICAL); tray.setVisibility(View.GONE);
    zoom = slider(tray, "Zoom", p -> { if (camera != null) camera.getCameraControl().setLinearZoom(p / 100f); });
    exposure = slider(tray, "Light", p -> {
      if (camera == null) return;
      android.util.Range<Integer> r = camera.getCameraInfo().getExposureState().getExposureCompensationRange();
      camera.getCameraControl().setExposureCompensationIndex(Math.round(r.getLower() + (r.getUpper() - r.getLower()) * p / 100f));
    });
    exposure.setProgress(50);
    LinearLayout extras = new LinearLayout(this); tray.addView(extras);
    cell(extras, chip("Grid", v -> { overlay.grid = !overlay.grid; overlay.invalidate(); }));
    cell(extras, chip("Import", v -> picker.launch("image/*")));
    cell(extras, chip("Flip", v -> {
      lens = lens == CameraSelector.LENS_FACING_BACK ? CameraSelector.LENS_FACING_FRONT : CameraSelector.LENS_FACING_BACK;
      clearSubject(); manual = false; raw = false; start();
    }));
    LinearLayout more = new LinearLayout(this); tray.addView(more);
    sceneButton = chip(SCENES[0], v -> { scene = (scene + 1) % 3; raw = false; start(); });
    cell(more, sceneButton);
    cell(more, chip(WB[0], v -> { wb = (wb + 1) % WB.length; ((Button) v).setText(WB[wb]); applyManual(); }));
    cell(more, chip("Timer off", v -> { timer = timer == 0 ? 3 : timer == 3 ? 10 : 0; ((Button) v).setText(timer == 0 ? "Timer off" : "Timer " + timer + "s"); }));
    cell(extras, chip("Auto shot on", v -> { autoShot = !autoShot; ((Button) v).setText(autoShot ? "Auto shot on" : "Auto shot off"); }));
    root.addView(tray);

    manualPanel = new LinearLayout(this); manualPanel.setOrientation(LinearLayout.VERTICAL);
    manualText = new TextView(this); manualText.setGravity(Gravity.CENTER); manualPanel.addView(manualText);
    isoBar = slider(manualPanel, "ISO", p -> {
      iso = (int) Math.round(isoRange.getLower() * Math.pow((double) isoRange.getUpper() / isoRange.getLower(), p / 100.0)); applyManual(); });
    timeBar = slider(manualPanel, "Speed", p -> {
      long max = Math.min(timeRange.getUpper(), 1_000_000_000L);
      exposureNs = Math.round(timeRange.getLower() * Math.pow((double) max / timeRange.getLower(), p / 100.0)); applyManual(); });
    manualPanel.setVisibility(View.GONE); root.addView(manualPanel);

    LinearLayout modes = new LinearLayout(this); modes.setGravity(Gravity.CENTER);
    cell(modes, mode("PHOTO", v -> { setVideo(false); clearSubject(); hint.setText(""); overlay.pose = 0; overlay.invalidate(); if (manual) toggleManual(); }));
    cell(modes, mode("VIDEO", v -> { setVideo(true); hint.setText("Tap the shutter to record. Hold a zoom button for a crash zoom."); }));
    cell(modes, mode("COACH", v -> scan()));
    cell(modes, mode("POSE", v -> {
      overlay.pose = (overlay.pose + 1) % Overlay.POSES.length; overlay.invalidate();
      hint.setText(overlay.pose == 0 ? "Pose guide off" : "Pose: " + Overlay.POSES[overlay.pose] + ". Tap POSE for the next one.");
    }));
    cell(modes, mode("PRO", v -> toggleManual()));
    modeButtons[0].setTextColor(0xffffb454);
    root.addView(modes, new LinearLayout.LayoutParams(-1, dp(44)));

    pauseButton = chip("Pause", v -> {
      if (recording == null) return;
      paused = !paused; if (paused) recording.pause(); else recording.resume();
      pauseButton.setText(paused ? "Resume" : "Pause");
    });
    pauseButton.setVisibility(View.GONE); root.addView(pauseButton, new LinearLayout.LayoutParams(-1, dp(40)));
    FrameLayout bottom = new FrameLayout(this);
    thumbnail = new ImageView(this); thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
    thumbnail.setBackground(round(0xff222222)); thumbnail.setClipToOutline(true); thumbnail.setContentDescription("Library");
    thumbnail.setOnClickListener(v -> startActivity(new Intent(this, LibraryActivity.class)));
    FrameLayout.LayoutParams left = new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER_VERTICAL | Gravity.LEFT); left.leftMargin = dp(28);
    bottom.addView(thumbnail, left);
    shutter = new Button(this); shutter.setStateListAnimator(null); shutter.setContentDescription("Take photo");
    shutter.setOnClickListener(v -> press()); setShutter(false);
    bottom.addView(shutter, new FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER));
    scanButton = chip("✦", v -> { if (tracker.locked()) { clearSubject(); hint.setText(IDLE); } else scan(); });
    scanButton.setTextSize(24); scanButton.setTextColor(0xffffb454); scanButton.setContentDescription("Scan scene or cancel frame");
    scanButton.setBackground(round(0xff222222));
    FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER_VERTICAL | Gravity.RIGHT); right.rightMargin = dp(28);
    bottom.addView(scanButton, right);
    root.addView(bottom, new LinearLayout.LayoutParams(-1, dp(108)));
    setContentView(root);

    sensors = getSystemService(SensorManager.class);
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start();
    else permission.launch(Manifest.permission.CAMERA);
  }

  private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

  private static android.graphics.drawable.GradientDrawable round(int color) {
    var d = new android.graphics.drawable.GradientDrawable(); d.setColor(color); d.setCornerRadius(100); return d;
  }

  private Button chip(String text, View.OnClickListener l) {
    Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
    b.setText(text); b.setAllCaps(false); b.setTextSize(13); b.setTextColor(Color.WHITE);
    b.setMinWidth(0); b.setMinimumWidth(0); b.setPadding(0, 0, 0, 0); b.setOnClickListener(l);
    return b;
  }

  private void cell(LinearLayout row, View v) { row.addView(v, new LinearLayout.LayoutParams(0, dp(44), 1)); }

  private final Button[] modeButtons = new Button[5];
  private Button mode(String text, View.OnClickListener action) {
    int index = java.util.Arrays.asList("PHOTO", "VIDEO", "COACH", "POSE", "PRO").indexOf(text);
    Button b = chip(text, v -> {
      for (Button other : modeButtons) other.setTextColor(Color.WHITE);
      ((Button) v).setTextColor(0xffffb454); action.onClick(v);
    });
    b.setLetterSpacing(.04f); modeButtons[index] = b;
    return b;
  }

  /** White ring around a white disc; turns yellow when the shot is lined up. */
  private void setShutter(boolean lined) {
    var ring = new android.graphics.drawable.GradientDrawable();
    ring.setShape(android.graphics.drawable.GradientDrawable.OVAL); ring.setStroke(dp(4), lined ? 0xffffb454 : Color.WHITE);
    var disc = new android.graphics.drawable.GradientDrawable();
    disc.setShape(android.graphics.drawable.GradientDrawable.OVAL); disc.setColor(lined ? 0xffffb454 : Color.WHITE);
    var layers = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{ring, disc});
    layers.setLayerInset(1, dp(7), dp(7), dp(7), dp(7));
    shutter.setBackground(layers);
  }

  private void toggleManual() {
    if (isoRange == null) { hint.setText("This camera doesn't allow manual shutter and ISO."); return; }
    manual = !manual; applyManual();
  }

  private void zoomButtons() {
    zoomRow.removeAllViews();
    var state = camera.getCameraInfo().getZoomState().getValue();
    float min = state.getMinZoomRatio(), max = state.getMaxZoomRatio();
    for (float z : new float[]{min < .95f ? min : 0, 1, 2, 5}) {
      if (z == 0 || z > max + .01f) continue;
      String label = z < 1 ? String.format(java.util.Locale.US, "%.1f", z) : String.valueOf((int) z);
      Button b = chip(label, v -> {
        zoomTo(z, 900);
        for (int i = 0; i < zoomRow.getChildCount(); i++) {
          Button o = (Button) zoomRow.getChildAt(i); o.setTextColor(Color.WHITE); o.setBackground(null);
        }
        ((Button) v).setTextColor(0xffffb454); v.setBackground(round(0x99000000));
      });
      b.setContentDescription("Zoom " + label);
      b.setOnLongClickListener(v -> { zoomTo(z == 1 ? Math.min(3, max) : z, 180); return true; });
      if (z == 1) { b.setTextColor(0xffffb454); b.setBackground(round(0x99000000)); }
      zoomRow.addView(b, new LinearLayout.LayoutParams(dp(40), dp(40)));
    }
  }

  private void zoomTo(float target, long millis) {
    if (camera == null) return;
    if (zoomAnimator != null) zoomAnimator.cancel();
    zoomAnimator = android.animation.ValueAnimator.ofFloat(zoomNow(), target);
    zoomAnimator.setDuration(millis);
    zoomAnimator.addUpdateListener(a -> camera.getCameraControl().setZoomRatio((float) a.getAnimatedValue()));
    zoomAnimator.start();
  }

  private void setVideo(boolean on) {
    if (videoMode == on || recording != null) return;
    videoMode = on; raw = false; clearSubject(); ratio = on ? 3 : 0; ratioButton.setText(RATIO_NAMES[ratio]);
    setShutter(false); layoutBox();
  }

  /** Shutter: record in video mode, otherwise photo with optional countdown. */
  private void press() {
    if (videoMode) {
      if (recording != null) { recording.stop(); return; }
      if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record(true);
      else microphone.launch(Manifest.permission.RECORD_AUDIO);
    } else if (timer == 0) shoot();
    else if (!counting) { counting = true; count(timer); }
  }

  private void count(int left) {
    if (!visible) { counting = false; return; }
    if (left == 0) { counting = false; hint.setText(""); shoot(); return; }
    hint.setText(String.valueOf(left));
    hint.postDelayed(() -> count(left - 1), 1000);
  }

  private void record(boolean sound) {
    if (video == null || recording != null) return;
    var values = new android.content.ContentValues();
    values.put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, "Thirdline_" + System.currentTimeMillis() + ".mp4");
    values.put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4");
    if (android.os.Build.VERSION.SDK_INT >= 29) values.put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "Movies/Thirdline");
    var out = new MediaStoreOutputOptions.Builder(getContentResolver(), android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        .setContentValues(values).build();
    try {
      var pending = video.getOutput().prepareRecording(this, out);
      if (sound && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        pending = pending.withAudioEnabled();
      paused = false;
      recording = pending.start(ContextCompat.getMainExecutor(this), event -> {
        if (event instanceof VideoRecordEvent.Status) {
          long seconds = event.getRecordingStats().getRecordedDurationNanos() / 1_000_000_000L;
          hint.setText(String.format(java.util.Locale.US, "● %02d:%02d%s", seconds / 60, seconds % 60, paused ? " paused" : ""));
        } else if (event instanceof VideoRecordEvent.Finalize) {
          recording = null; pauseButton.setVisibility(View.GONE); pauseButton.setText("Pause"); setShutter(false);
          VideoRecordEvent.Finalize done = (VideoRecordEvent.Finalize) event;
          hint.setText(done.hasError() && done.getError() != VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE
              ? "The video couldn't be saved." : "Video saved to Movies/Thirdline");
        }
      });
      pauseButton.setVisibility(View.VISIBLE);
      shutter.setBackground(round(0xffff453a));
    } catch (Exception e) { hint.setText("Couldn't start recording."); }
  }

  private void showLatest() {
    var items = Library.list(this);
    if (items.isEmpty()) { thumbnail.setImageDrawable(null); return; }
    java.io.File file = Library.thumb(items.get(0));
    var o = new android.graphics.BitmapFactory.Options();
    if (!file.exists()) { file = Library.photo(items.get(0)); o.inSampleSize = 8; }
    thumbnail.setImageBitmap(android.graphics.BitmapFactory.decodeFile(file.getPath(), o));
  }

  interface Change { void to(int p); }
  private SeekBar slider(LinearLayout root, String name, Change change) {
    LinearLayout row = new LinearLayout(this);
    TextView t = new TextView(this); t.setText("  " + name); t.setWidth(Ui.dp(row, 64));
    SeekBar s = new SeekBar(this);
    s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) change.to(p); }
      public void onStartTrackingTouch(SeekBar b) {}
      public void onStopTrackingTouch(SeekBar b) {}
    });
    row.addView(t); row.addView(s, new LinearLayout.LayoutParams(0, -2, 1)); root.addView(row);
    return s;
  }

  private void layoutBox() {
    int w = stage.getWidth(), h = stage.getHeight();
    if (w == 0 || h == 0) return;
    int bw = w, bh = w * RATIOS[ratio][1] / RATIOS[ratio][0];
    if (bh > h) { bh = h; bw = h * RATIOS[ratio][0] / RATIOS[ratio][1]; }
    box.setLayoutParams(new FrameLayout.LayoutParams(bw, bh, Gravity.CENTER));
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
              try { extensions = loading.get(); start(); }
              catch (Exception e) { scene = 0; start(); }
            }, ContextCompat.getMainExecutor(this));
            return;
          }
          int wanted = scene == 1 ? ExtensionMode.HDR : ExtensionMode.NIGHT;
          if (extensions.isExtensionAvailable(selector, wanted)) selector = extensions.getExtensionEnabledCameraSelector(selector, wanted);
          else { hint.setText("This phone doesn't offer " + SCENES[scene] + " mode to apps."); scene = 0; }
        }
        sceneButton.setText(SCENES[scene]);
        rawReady = scene == 0 && !videoMode && ImageCapture.getImageCaptureCapabilities(provider.getCameraInfo(selector))
            .getSupportedOutputFormats().contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG);
        raw = raw && rawReady;
        ViewPort port = new ViewPort.Builder(new Rational(RATIOS[ratio][0], RATIOS[ratio][1]), Surface.ROTATION_0).build();
        try { bind(provider, selector, port, p); }
        catch (Exception e) {
          if (!raw) throw e;
          raw = false; rawReady = false; bind(provider, selector, port, p);
          hint.setText("RAW isn't available on this camera.");
        }
        rawButton.setText(raw ? "RAW on" : "RAW off");
        Camera2CameraInfo info = Camera2CameraInfo.from(camera.getCameraInfo());
        int[] caps = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        boolean sensor = false;
        if (caps != null) for (int c : caps) sensor |= c == CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR;
        isoRange = sensor ? info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) : null;
        timeRange = sensor ? info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) : null;
        if (timeRange == null) isoRange = null;
        zoom.setProgress(0); exposure.setProgress(50); zoomButtons(); applyManual();
      } catch (Exception e) { hint.setText("Camera unavailable: " + e.getMessage()); }
    }, ContextCompat.getMainExecutor(this));
  }

  private void bind(ProcessCameraProvider provider, CameraSelector selector, ViewPort port, Preview p) {
    if (videoMode) {
      provider.unbindAll();
      Recorder recorder = new Recorder.Builder().setQualitySelector(QualitySelector.fromOrderedList(
          java.util.Arrays.asList(Quality.UHD, Quality.FHD, Quality.HD), FallbackStrategy.lowerQualityOrHigherThan(Quality.HD))).build();
      VideoCapture.Builder<Recorder> builder = new VideoCapture.Builder<>(recorder);
      if (Recorder.getVideoCapabilities(provider.getCameraInfo(selector)).isStabilizationSupported()) builder.setVideoStabilizationEnabled(true);
      video = builder.build(); capture = null;
      camera = provider.bindToLifecycle(this, selector,
          new UseCaseGroup.Builder().setViewPort(port).addUseCase(p).addUseCase(video).build());
      return;
    }
    video = null;
    capture = new ImageCapture.Builder().setFlashMode(flash)
        .setOutputFormat(raw ? ImageCapture.OUTPUT_FORMAT_RAW_JPEG : ImageCapture.OUTPUT_FORMAT_JPEG).build();
    provider.unbindAll();
    camera = provider.bindToLifecycle(this, selector,
        new UseCaseGroup.Builder().setViewPort(port).addUseCase(p).addUseCase(capture).build());
  }

  private void applyManual() {
    if (camera == null) return;
    if (isoRange == null) manual = false;
    manualButton.setText(manual ? "Manual" : "Auto");
    manualPanel.setVisibility(manual ? View.VISIBLE : View.GONE);
    ((View) exposure.getParent()).setVisibility(manual ? View.GONE : View.VISIBLE);
    Camera2CameraControl control = Camera2CameraControl.from(camera.getCameraControl());
    CaptureRequestOptions.Builder options = new CaptureRequestOptions.Builder();
    if (wb != 0) options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, WB_MODES[wb]);
    if (!manual) { control.setCaptureRequestOptions(options.build()); return; }
    long max = Math.min(timeRange.getUpper(), 1_000_000_000L);
    iso = isoRange.clamp(iso); exposureNs = Math.max(timeRange.getLower(), Math.min(max, exposureNs));
    control.setCaptureRequestOptions(options
        .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
        .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
        .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureNs).build());
    isoBar.setProgress((int) Math.round(100 * Math.log((double) iso / isoRange.getLower()) / Math.log((double) isoRange.getUpper() / isoRange.getLower())));
    timeBar.setProgress((int) Math.round(100 * Math.log((double) exposureNs / timeRange.getLower()) / Math.log((double) max / timeRange.getLower())));
    manualText.setText("ISO " + iso + "  ·  " + speed(exposureNs));
  }

  private static String speed(long ns) {
    double s = ns / 1e9;
    return s >= .5 ? String.format(java.util.Locale.US, "%.1fs", s) : "1/" + Math.round(1 / s) + "s";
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

  private RectF frameAround(float x, float y) {
    float px = x < .45f ? 1f / 3 : x > .55f ? 2f / 3 : .5f, py = y < .45f ? 1f / 3 : y > .55f ? 2f / 3 : .5f;
    float left = x - px * .7f, top = y - py * .7f;
    return new RectF(left, top, left + .7f, top + .7f);
  }

  private void follow(RectF frame, RectF subject) {
    Bitmap now = preview.getBitmap();
    home = new RectF(frame); overlay.target = new RectF(frame);
    steady = 0; lastZoom = zoomNow(); scanButton.setText("✕");
    if (now != null) { tracker.lock(now, subject); anchor = new RectF(subject); overlay.subject = new RectF(subject); }
    overlay.invalidate();
  }

  private void clearSubject() {
    tracker.clear(); home = null; steady = 0; if (scanButton != null) scanButton.setText("✦"); anchor = null; advice = "";
    overlay.target = null; overlay.subject = null; overlay.lined = false; overlay.invalidate();
    if (shutter != null) setShutter(false);
  }

  private static final String IDLE = "Drag to draw your frame, or tap ✦ to scan";

  private float zoomNow() {
    if (camera == null) return 1;
    var state = camera.getCameraInfo().getZoomState().getValue();
    return state == null ? 1 : state.getZoomRatio();
  }

  private static void scale(RectF r, float k) {
    r.set(.5f + (r.left - .5f) * k, .5f + (r.top - .5f) * k, .5f + (r.right - .5f) * k, .5f + (r.bottom - .5f) * k);
  }

  private static boolean centred(RectF t) { return Math.abs(t.centerX() - .5f) <= .07f && Math.abs(t.centerY() - .5f) <= .07f; }

  /** Once the frame is centred, move in on it, then take the photo. */
  private void drive(RectF t) {
    if (!autoShot || camera == null || !shutter.isEnabled() || !centred(t)) { steady = 0; return; }
    float fill = Math.max(t.width(), t.height());
    var state = camera.getCameraInfo().getZoomState().getValue();
    if (fill < .86f && state.getZoomRatio() < state.getMaxZoomRatio() - .05f) {
      steady = 0;
      camera.getCameraControl().setZoomRatio(Math.min(state.getMaxZoomRatio(), state.getZoomRatio() * Math.min(1.07f, .9f / fill)));
      hint.setText("Hold steady, moving in…");
    } else if (++steady >= 6) {
      clearSubject(); hint.setText("Framed"); if (!videoMode) shoot();
    } else hint.setText("Hold it…");
  }

  private final Runnable track = new Runnable() {
    public void run() {
      if (!visible) return;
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
    hint.setText((s.length() == 0 ? "Lined up. Shoot!" : s.toString().trim()) + (advice.isEmpty() ? "" : "\n" + advice));
  }

  private void shoot() {
    if (capture == null || camera == null) return;
    shutter.setEnabled(false);
    File item = Library.create(this);
    var meta = new ImageCapture.Metadata(); meta.setReversedHorizontal(lens == CameraSelector.LENS_FACING_FRONT);
    var jpeg = new ImageCapture.OutputFileOptions.Builder(Library.photo(item)).setMetadata(meta).build();
    float z = camera.getCameraInfo().getZoomState().getValue().getZoomRatio();
    String specs = String.format(java.util.Locale.US, "%.1fx", z) + (manual ? "  ISO " + iso + "  " + speed(exposureNs) : "");
    boolean wantRaw = raw;
    var callback = new ImageCapture.OnImageSavedCallback() {
      int remaining = wantRaw ? 2 : 1; boolean failed;
      public void onImageSaved(ImageCapture.OutputFileResults r) {
        if (--remaining > 0 || failed) return;
        shutter.setEnabled(true); open(item, specs, new java.text.SimpleDateFormat("yyyy.MM.dd", java.util.Locale.US).format(new java.util.Date()));
      }
      public void onError(ImageCaptureException e) {
        if (failed) return;
        failed = true; shutter.setEnabled(true); Library.delete(item); hint.setText("Couldn't take the photo. Try again.");
      }
    };
    if (wantRaw) capture.takePicture(new ImageCapture.OutputFileOptions.Builder(Library.raw(item)).build(), jpeg,
        ContextCompat.getMainExecutor(this), callback);
    else capture.takePicture(jpeg, ContextCompat.getMainExecutor(this), callback);
  }

  private String takenDate(File item) {
    try {
      String taken = new androidx.exifinterface.media.ExifInterface(Library.photo(item))
          .getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL);
      if (taken != null && taken.length() >= 10) return taken.substring(0, 10).replace(':', '.');
    } catch (java.io.IOException ignored) {}
    return new java.text.SimpleDateFormat("yyyy.MM.dd", java.util.Locale.US).format(new java.util.Date());
  }

  private void open(File item, String specs, String date) {
    try { Library.write(item, new org.json.JSONObject().put("specs", specs).put("date", date)); }
    catch (org.json.JSONException ignored) {}
    startActivity(new Intent(this, EditActivity.class).putExtra("item", item.getName()));
  }

  @Override protected void onDestroy() { super.onDestroy(); coach.close(); }

  @Override protected void onResume() {
    super.onResume();
    showLatest();
    visible = true; overlay.removeCallbacks(track); overlay.post(track);
    Sensor g = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    if (g != null) sensors.registerListener(this, g, SensorManager.SENSOR_DELAY_UI);
  }
  @Override protected void onPause() { super.onPause(); if (recording != null) recording.stop(); visible = false; clearSubject(); sensors.unregisterListener(this); }
  @Override public void onSensorChanged(SensorEvent e) {
    float roll = (float) Math.toDegrees(Math.atan2(e.values[0], e.values[1]));
    if (Math.abs(roll - overlay.roll) > .5f) { overlay.roll = roll; overlay.invalidate(); }
  }
  @Override public void onAccuracyChanged(Sensor s, int a) {}
}
