package com.nabil.thirdline;

import android.graphics.Bitmap;
import android.graphics.PointF;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.pose.*;
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions;
import java.util.function.BiConsumer;

/** Compares the person in the viewfinder with the chosen outline, limb by limb. */
final class PoseMatch {
  private final PoseDetector detector = PoseDetection.getClient(new PoseDetectorOptions.Builder()
      .setDetectorMode(PoseDetectorOptions.STREAM_MODE).build());
  private boolean busy;

  void check(Bitmap frame, int pose, BiConsumer<Integer, String> done) {
    if (busy) return;
    busy = true;
    detector.process(InputImage.fromBitmap(frame, 0))
        .addOnSuccessListener(found -> compare(found, pose, done))
        .addOnCompleteListener(t -> busy = false);
  }

  private static PointF at(Pose p, int id) {
    PoseLandmark l = p.getPoseLandmark(id);
    return l == null || l.getInFrameLikelihood() < .6f ? null : l.getPosition();
  }

  private void compare(Pose p, int pose, BiConsumer<Integer, String> done) {
    int L = PoseLandmark.LEFT_SHOULDER, R = PoseLandmark.RIGHT_SHOULDER;
    PointF a = at(p, L), b = at(p, R);
    if (a == null || b == null) { done.accept(0, "Step into the frame so your shoulders show."); return; }
    boolean swap = a.x > b.x;     // order by screen side, not by the body's own left and right
    int[][] chains = {
        {PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE},
        {PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE}};
    int[][] target = {{2, 4, 6, 8, 10, 12}, {3, 5, 7, 9, 11, 13}};
    int[][] segments = {{0, 1}, {1, 2}, {3, 4}, {4, 5}};
    String[] parts = {"upper arm", "forearm", "thigh", "lower leg"};
    float[][] j = Poses.joints(pose);
    float total = 0, worst = 0; int seen = 0; String tip = "";
    for (int side = 0; side < 2; side++) {
      int[] chain = chains[swap ? 1 - side : side];
      for (int s = 0; s < 4; s++) {
        PointF from = at(p, chain[segments[s][0]]), to = at(p, chain[segments[s][1]]);
        if (from == null || to == null) continue;
        float[] f = j[target[side][segments[s][0]]], t = j[target[side][segments[s][1]]];
        double have = Math.atan2(to.y - from.y, to.x - from.x), want = Math.atan2(t[1] - f[1], t[0] - f[0]);
        float off = (float) Math.abs(Math.toDegrees(Math.atan2(Math.sin(want - have), Math.cos(want - have))));
        total += Math.max(0, 1 - off / 90); seen++;
        if (off > worst && off > 25) {
          worst = off;
          String move = Math.sin(want) < Math.sin(have) - .2 ? "Raise" : Math.sin(want) > Math.sin(have) + .2 ? "Lower" : "Move";
          tip = move + " the " + parts[s] + " on the " + (side == 0 ? "left" : "right") + " of the screen.";
        }
      }
    }
    if (seen < 2) { done.accept(0, "Show more of your body."); return; }
    int score = Math.round(100 * total / seen);
    done.accept(score, tip.isEmpty() ? "Great, hold it." : tip);
  }

  void close() { detector.close(); }
}
