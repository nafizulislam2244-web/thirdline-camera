package com.nabil.thirdline;

import android.app.Activity;
import android.content.ContentValues;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import androidx.annotation.OptIn;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.SonicAudioProcessor;
import androidx.media3.common.util.Size;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.*;
import androidx.media3.transformer.*;
import com.google.android.gms.tasks.Tasks;
import com.google.common.collect.ImmutableList;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.*;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;
import java.io.*;
import java.util.*;

/** Trim, speed, look, mute and background blur for a video. Saves a new copy. */
@OptIn(markerClass = UnstableApi.class)
public class VideoActivity extends Activity {
  private static final float[] SPEEDS = {1, .5f, .25f, 2, 8, 16};
  private static final String[] LOOKS = {"Natural", "Warm", "Cool", "Mono", "Punch"};
  private int speed, look; private boolean mute, blur;
  private long length; private SeekBar from, to; private TextView status;
  private Uri source; private Transformer transformer; private VideoView player;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    source = getIntent().getData();
    MediaMetadataRetriever r = new MediaMetadataRetriever();
    try { r.setDataSource(this, source); length = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)); r.release(); }
    catch (Exception e) { Toast.makeText(this, "Couldn't open that video", Toast.LENGTH_SHORT).show(); finish(); return; }
    float wanted = getIntent().getFloatExtra("speed", 1);
    for (int i = 0; i < SPEEDS.length; i++) if (SPEEDS[i] == wanted) speed = i;

    LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
    player = new VideoView(this); player.setVideoURI(source);
    player.setOnPreparedListener(m -> { m.setLooping(true); player.start(); });
    FrameLayout holder = new FrameLayout(this); holder.addView(player, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
    root.addView(holder, new LinearLayout.LayoutParams(-1, 0, 1));
    from = slider(root, "Start", 0); to = slider(root, "End", 1000);
    LinearLayout row = Ui.scrollRow(this, root);
    Ui.button(this, row, "Speed " + label(), v -> { speed = (speed + 1) % SPEEDS.length; ((Button) v).setText("Speed " + label()); });
    Ui.button(this, row, "Natural", v -> { look = (look + 1) % LOOKS.length; ((Button) v).setText(LOOKS[look]); });
    Ui.button(this, row, "Sound on", v -> { mute = !mute; ((Button) v).setText(mute ? "Sound off" : "Sound on"); });
    Ui.button(this, row, "Blur off", v -> {
      blur = !blur; ((Button) v).setText(blur ? "Blur on" : "Blur off");
      if (blur) status.setText("Background blur keeps people sharp. Saving takes a while, so trim first.");
    });
    status = new TextView(this); status.setGravity(Gravity.CENTER); status.setPadding(16, 8, 16, 8); root.addView(status);
    Button save = Ui.button(this, root, "Save video", v -> export((Button) v));
    save.setBackground(Ui.pill(Ui.ACCENT)); save.setTextColor(Color.BLACK);
    setContentView(root);
  }

  private String label() { float s = SPEEDS[speed]; return (s < 1 ? String.valueOf(s) : String.valueOf((int) s)) + "×"; }

  private SeekBar slider(LinearLayout root, String name, int at) {
    LinearLayout row = new LinearLayout(this);
    TextView t = new TextView(this); t.setText("  " + name); t.setWidth(Ui.dp(root, 70));
    SeekBar s = new SeekBar(this); s.setMax(1000); s.setProgress(at); s.setContentDescription(name);
    s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) player.seekTo((int) (length * p / 1000)); }
      public void onStartTrackingTouch(SeekBar b) {}
      public void onStopTrackingTouch(SeekBar b) {}
    });
    row.addView(t); row.addView(s, new LinearLayout.LayoutParams(0, Ui.dp(root, 36), 1)); root.addView(row); return s;
  }

  private void export(Button save) {
    long start = length * from.getProgress() / 1000, end = length * to.getProgress() / 1000;
    if (end - start < 300) { status.setText("Move End further past Start."); return; }
    File out = new File(getCacheDir(), "edit.mp4"); out.delete();
    List<Effect> video = new ArrayList<>(); List<AudioProcessor> audio = new ArrayList<>();
    video.add(Presentation.createForHeight(blur ? 720 : 1080));
    if (look == 1) video.add(new RgbAdjustment.Builder().setRedScale(1.12f).setBlueScale(.88f).build());
    if (look == 2) video.add(new RgbAdjustment.Builder().setRedScale(.9f).setBlueScale(1.12f).build());
    if (look == 3) video.add(RgbFilter.createGrayscaleFilter());
    if (look == 4) video.add(new Contrast(.2f));
    Blur blurred = blur ? new Blur(start) : null;
    if (blurred != null) video.add(new OverlayEffect(ImmutableList.of(blurred)));
    float s = SPEEDS[speed];
    if (s != 1) {
      video.add(new SpeedChangeEffect(s));
      SonicAudioProcessor sonic = new SonicAudioProcessor(); sonic.setSpeed(s); audio.add(sonic);
    }
    EditedMediaItem item = new EditedMediaItem.Builder(new MediaItem.Builder().setUri(source)
        .setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start).setEndPositionMs(end).build()).build())
        .setRemoveAudio(mute || s > 2).setEffects(new Effects(audio, video)).build();
    transformer = new Transformer.Builder(this).addListener(new Transformer.Listener() {
      @Override public void onCompleted(Composition c, ExportResult result) {
        if (blurred != null) blurred.close();
        save.setEnabled(true); status.setText(publish(out) ? "Saved to Movies/Thirdline" : "Couldn't save to your gallery");
      }
      @Override public void onError(Composition c, ExportResult result, ExportException e) {
        if (blurred != null) blurred.close();
        save.setEnabled(true); status.setText("This phone couldn't export that video.");
      }
    }).build();
    save.setEnabled(false); status.setText("Saving… keep this screen open.");
    player.pause(); transformer.start(item, out.getPath());
  }

  private boolean publish(File file) {
    ContentValues v = new ContentValues();
    v.put(MediaStore.Video.Media.DISPLAY_NAME, "Thirdline_" + System.currentTimeMillis() + ".mp4");
    v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
    if (android.os.Build.VERSION.SDK_INT >= 29) v.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Thirdline");
    Uri u = null;
    try {
      u = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
      try (OutputStream o = getContentResolver().openOutputStream(u)) { java.nio.file.Files.copy(file.toPath(), o); }
      return true;
    } catch (Exception e) { if (u != null) getContentResolver().delete(u, null, null); return false; }
  }

  @Override protected void onDestroy() { super.onDestroy(); if (transformer != null) transformer.cancel(); }

  /** Lays a blurred copy of each frame on top, with the person cut out. */
  private final class Blur extends BitmapOverlay {
    private final long startMs; private int w = 720, h = 1280;
    private final MediaMetadataRetriever frames = new MediaMetadataRetriever();
    private final Segmenter segmenter = Segmentation.getClient(new SelfieSegmenterOptions.Builder()
        .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE).build());
    Blur(long startMs) { this.startMs = startMs; frames.setDataSource(VideoActivity.this, source); }
    @Override public void configure(Size size) { super.configure(size); w = size.getWidth(); h = size.getHeight(); }
    @Override public Bitmap getBitmap(long timeUs) {
      Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
      try {
        Bitmap frame = frames.getScaledFrameAtTime(startMs * 1000 + timeUs, MediaMetadataRetriever.OPTION_CLOSEST, w, h);
        if (frame == null) return out;
        Bitmap small = Bitmap.createScaledBitmap(frame, Math.max(1, w / 3), Math.max(1, h / 3), true);
        SegmentationMask m = Tasks.await(segmenter.process(InputImage.fromBitmap(small, 0)));
        java.nio.FloatBuffer b = m.getBuffer().asFloatBuffer();
        int[] hole = new int[m.getWidth() * m.getHeight()];
        for (int i = 0; i < hole.length; i++) hole[i] = Math.round((1 - b.get(i)) * 255) << 24;
        Canvas c = new Canvas(out); Rect all = new Rect(0, 0, w, h);
        c.drawBitmap(Bitmap.createScaledBitmap(frame, Math.max(1, w / 16), Math.max(1, h / 16), true), null, all, new Paint(Paint.FILTER_BITMAP_FLAG));
        Paint cut = new Paint(Paint.FILTER_BITMAP_FLAG); cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        c.drawBitmap(Bitmap.createBitmap(hole, m.getWidth(), m.getHeight(), Bitmap.Config.ARGB_8888), null, all, cut);
      } catch (Exception ignored) {}
      return out;
    }
    void close() { segmenter.close(); try { frames.release(); } catch (Exception ignored) {} }
  }
}
