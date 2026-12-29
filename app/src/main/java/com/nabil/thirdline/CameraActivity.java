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
import android.net.Uri;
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
import java.io.File;

public class CameraActivity extends ComponentActivity implements SensorEventListener {
  private static final String[] RATIO_NAMES = {"3:4", "4:5", "1:1", "9:16"};
  private static final int[][] RATIOS = {{3, 4}, {4, 5}, {1, 1}, {9, 16}};
  private int ratio, lens = CameraSelector.LENS_FACING_BACK, flash = ImageCapture.FLASH_MODE_OFF;
  private PreviewView preview; private Overlay overlay; private TextView hint;
  private FrameLayout stage, box; private SeekBar zoom, exposure;
  private Camera camera; private ImageCapture capture; private Button shutter;
  private SensorManager sensors;
  private ActivityResultLauncher<String> permission, picker;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    permission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
      if (ok) start(); else hint.setText("Allow camera access in Settings to take photos. Import still works.");
    });
    picker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> { if (uri != null) edit(uri, ""); });

    LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
    LinearLayout top = Ui.scrollRow(this, root);
    Ui.button(this, top, "3:4", v -> { ratio = (ratio + 1) % 4; ((Button) v).setText(RATIO_NAMES[ratio]); overlay.target = null; layoutBox(); });
    Ui.button(this, top, "Flash off", v -> {
      flash = flash == ImageCapture.FLASH_MODE_OFF ? ImageCapture.FLASH_MODE_AUTO
          : flash == ImageCapture.FLASH_MODE_AUTO ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF;
      ((Button) v).setText(flash == ImageCapture.FLASH_MODE_OFF ? "Flash off" : flash == ImageCapture.FLASH_MODE_AUTO ? "Flash auto" : "Flash on");
      if (capture != null) capture.setFlashMode(flash);
    });
    Ui.button(this, top, "Grid", v -> { overlay.grid = !overlay.grid; overlay.invalidate(); });
    Ui.button(this, top, "Pose: Off", v -> {
      overlay.pose = (overlay.pose + 1) % Overlay.POSES.length;
      ((Button) v).setText("Pose: " + Overlay.POSES[overlay.pose]); overlay.invalidate();
    });
    Ui.button(this, top, "Flip", v -> {
      lens = lens == CameraSelector.LENS_FACING_BACK ? CameraSelector.LENS_FACING_FRONT : CameraSelector.LENS_FACING_BACK;
      overlay.target = null; start();
    });

    stage = new FrameLayout(this);
    box = new FrameLayout(this);
    preview = new PreviewView(this);
    preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
    overlay = new Overlay(this);
    overlay.onDrawn = () -> guide(overlay.target);
    box.addView(preview); box.addView(overlay);
    stage.addView(box);
    root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
    stage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol || b - t != ob - ot) v.post(this::layoutBox); });

    hint = new TextView(this); hint.setGravity(Gravity.CENTER); hint.setTextColor(0xffffb454);
    hint.setText("Tap Scan, or drag a box around what you like"); root.addView(hint);
    zoom = slider(root, "Zoom", p -> { if (camera != null) camera.getCameraControl().setLinearZoom(p / 100f); });
    exposure = slider(root, "Light", p -> {
      if (camera == null) return;
      android.util.Range<Integer> r = camera.getCameraInfo().getExposureState().getExposureCompensationRange();
      camera.getCameraControl().setExposureCompensationIndex(Math.round(r.getLower() + (r.getUpper() - r.getLower()) * p / 100f));
    });
    exposure.setProgress(50);

    LinearLayout bottom = new LinearLayout(this); bottom.setGravity(Gravity.CENTER);
    Ui.button(this, bottom, "Import", v -> picker.launch("image/*"));
    Ui.button(this, bottom, "Scan", v -> scan());
    shutter = Ui.button(this, bottom, "⬤", v -> shoot()); shutter.setTextSize(40);
    Ui.button(this, bottom, "Clear", v -> { overlay.target = null; overlay.invalidate(); shutter.setTextColor(Color.WHITE); hint.setText(""); });
    root.addView(bottom);
    setContentView(root);

    sensors = getSystemService(SensorManager.class);
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start();
    else permission.launch(Manifest.permission.CAMERA);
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
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
    var future = ProcessCameraProvider.getInstance(this);
    future.addListener(() -> {
      try {
        ProcessCameraProvider provider = future.get();
        Preview p = new Preview.Builder().build();
        p.setSurfaceProvider(preview.getSurfaceProvider());
        capture = new ImageCapture.Builder().setFlashMode(flash).build();
        ViewPort port = new ViewPort.Builder(new Rational(RATIOS[ratio][0], RATIOS[ratio][1]), Surface.ROTATION_0).build();
        provider.unbindAll();
        camera = provider.bindToLifecycle(this, new CameraSelector.Builder().requireLensFacing(lens).build(),
            new UseCaseGroup.Builder().setViewPort(port).addUseCase(p).addUseCase(capture).build());
        zoom.setProgress(0); exposure.setProgress(50);
      } catch (Exception e) { hint.setText("Camera unavailable: " + e.getMessage()); }
    }, ContextCompat.getMainExecutor(this));
  }

  private void scan() {
    Bitmap frame = preview.getBitmap();
    if (frame == null) return;
    overlay.target = Composer.suggest(frame, (float) RATIOS[ratio][0] / RATIOS[ratio][1]);
    overlay.invalidate(); guide(overlay.target);
  }

  private void guide(RectF t) {
    float dx = t.centerX() - .5f, dy = t.centerY() - .5f, fill = Math.max(t.width(), t.height());
    StringBuilder s = new StringBuilder();
    if (Math.abs(dx) > .06f) s.append(dx < 0 ? "Turn left. " : "Turn right. ");
    if (Math.abs(dy) > .06f) s.append(dy < 0 ? "Tilt up. " : "Tilt down. ");
    if (fill < .85f) s.append(String.format(java.util.Locale.US, "Zoom in about %.1fx.", Math.min(1 / fill, 4f)));
    boolean lined = Math.abs(dx) <= .06f && Math.abs(dy) <= .06f;
    shutter.setTextColor(lined ? 0xff7fe0c2 : Color.WHITE);
    hint.setText(s.length() == 0 ? "Lined up. Shoot!" : s.toString().trim());
  }

  private void shoot() {
    if (capture == null) return;
    shutter.setEnabled(false);
    File f = new File(getCacheDir(), "shot.jpg");
    var meta = new ImageCapture.Metadata(); meta.setReversedHorizontal(lens == CameraSelector.LENS_FACING_FRONT);
    var options = new ImageCapture.OutputFileOptions.Builder(f).setMetadata(meta).build();
    float z = camera.getCameraInfo().getZoomState().getValue().getZoomRatio();
    capture.takePicture(options, ContextCompat.getMainExecutor(this), new ImageCapture.OnImageSavedCallback() {
      public void onImageSaved(ImageCapture.OutputFileResults r) {
        shutter.setEnabled(true); edit(Uri.fromFile(f), String.format(java.util.Locale.US, "%.1fx zoom", z));
      }
      public void onError(ImageCaptureException e) { shutter.setEnabled(true); hint.setText("Couldn't take the photo. Try again."); }
    });
  }

  private void edit(Uri uri, String specs) {
    startActivity(new Intent(this, EditActivity.class).setData(uri).putExtra("specs", specs));
  }

  @Override protected void onResume() {
    super.onResume();
    Sensor g = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    if (g != null) sensors.registerListener(this, g, SensorManager.SENSOR_DELAY_UI);
  }
  @Override protected void onPause() { super.onPause(); sensors.unregisterListener(this); }
  @Override public void onSensorChanged(SensorEvent e) {
    float roll = (float) Math.toDegrees(Math.atan2(e.values[0], e.values[1]));
    if (Math.abs(roll - overlay.roll) > .5f) { overlay.roll = roll; overlay.invalidate(); }
  }
  @Override public void onAccuracyChanged(Sensor s, int a) {}
}
