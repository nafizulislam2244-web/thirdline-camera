package com.nabil.thirdline;

import android.graphics.*;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.*;
import com.google.mlkit.vision.objects.*;
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions;
import java.util.*;
import java.util.function.Consumer;

/** On-device scene reading: faces, objects and light, turned into a frame and advice. */
final class Coach {
  static final class Plan {
    RectF subject, frame; int faces; final List<String> tips = new ArrayList<>();
  }

  private final FaceDetector faces = FaceDetection.getClient(new FaceDetectorOptions.Builder()
      .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).setMinFaceSize(.08f).build());
  private final ObjectDetector objects = ObjectDetection.getClient(new ObjectDetectorOptions.Builder()
      .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE).enableMultipleObjects().build());

  void scan(Bitmap frame, float ratio, Consumer<Plan> done) {
    InputImage image = InputImage.fromBitmap(frame, 0);
    Task<List<Face>> f = faces.process(image);
    Task<List<DetectedObject>> o = objects.process(image);
    Tasks.whenAllComplete(f, o).addOnCompleteListener(x -> done.accept(plan(frame, ratio,
        f.isSuccessful() ? f.getResult() : Collections.emptyList(),
        o.isSuccessful() ? o.getResult() : Collections.emptyList())));
  }

  void close() { faces.close(); objects.close(); }

  private static RectF norm(Rect r, Bitmap b) {
    return new RectF(Math.max(0f, (float) r.left / b.getWidth()), Math.max(0f, (float) r.top / b.getHeight()),
        Math.min(1f, (float) r.right / b.getWidth()), Math.min(1f, (float) r.bottom / b.getHeight()));
  }

  private static float luma(Bitmap b, RectF area) {
    float sum = 0;
    for (int j = 0; j < 20; j++) for (int i = 0; i < 20; i++) {
      int p = b.getPixel(Math.min(b.getWidth() - 1, (int) ((area.left + area.width() * (i + .5f) / 20) * b.getWidth())),
          Math.min(b.getHeight() - 1, (int) ((area.top + area.height() * (j + .5f) / 20) * b.getHeight())));
      sum += .299f * Color.red(p) + .587f * Color.green(p) + .114f * Color.blue(p);
    }
    return sum / 400;
  }

  private Plan plan(Bitmap b, float ratio, List<Face> found, List<DetectedObject> things) {
    Plan p = new Plan(); p.faces = found.size();
    float imageRatio = (float) b.getWidth() / b.getHeight();
    float all = luma(b, new RectF(0, 0, 1, 1));
    if (!found.isEmpty()) {
      RectF group = null; Face main = found.get(0);
      for (Face face : found) {
        RectF r = norm(face.getBoundingBox(), b);
        if (group == null) group = r; else group.union(r);
        if (face.getBoundingBox().width() > main.getBoundingBox().width()) main = face;
      }
      p.subject = norm(main.getBoundingBox(), b);
      float height = Math.min(.95f, Math.max(.45f, group.height() * (found.size() > 1 ? 2.6f : 3.2f)));
      float width = Math.max(height * ratio / imageRatio, Math.min(1, group.width() * 1.4f));
      p.frame = place(group.centerX(), group.top + group.height() * .4f, width, width * imageRatio / ratio, .5f, 1f / 3);
      if (found.size() > 1) p.tips.add(found.size() + " people: keep faces level and close together.");
      else {
        if (p.subject.height() < .12f) p.tips.add("Step closer so the face reads clearly.");
        if (p.subject.top < .05f) p.tips.add("Leave a little space above the head.");
        Float smile = main.getSmilingProbability();
        if (Math.abs(main.getHeadEulerAngleY()) < 8) p.tips.add("Try turning the face slightly to one side.");
        else if (smile == null) p.tips.add("Let them look into the space in the frame.");
      }
      float face = luma(b, p.subject);
      if (face < all * .7f) p.tips.add("Backlit: turn them toward the light or use flash.");
    } else {
      DetectedObject best = null; float bestScore = 0;
      for (DetectedObject thing : things) {
        RectF r = norm(thing.getBoundingBox(), b);
        float area = r.width() * r.height(), off = Math.abs(r.centerX() - .5f) + Math.abs(r.centerY() - .5f);
        float score = area * (1.2f - off);
        if (area < .9f && score > bestScore) { best = thing; bestScore = score; }
      }
      if (best != null) {
        RectF r = p.subject = norm(best.getBoundingBox(), b);
        float height = Math.min(.95f, Math.max(.4f, r.height() * 1.7f));
        float width = Math.max(height * ratio / imageRatio, Math.min(1, r.width() * 1.3f));
        p.frame = place(r.centerX(), r.centerY(), width, width * imageRatio / ratio,
            r.centerX() < .45f ? 1f / 3 : r.centerX() > .55f ? 2f / 3 : .5f,
            r.centerY() < .45f ? 1f / 3 : r.centerY() > .55f ? 2f / 3 : .5f);
        if (r.width() * r.height() < .06f) p.tips.add("Small subject: move closer or zoom.");
      } else {
        p.frame = Composer.suggest(b, ratio);
        p.subject = new RectF(p.frame.centerX() - .12f, p.frame.centerY() - .08f, p.frame.centerX() + .12f, p.frame.centerY() + .08f);
        p.tips.add("No clear subject: tap one, or find a strong line or shape.");
      }
    }
    if (all < 60) p.tips.add("Low light: brace the phone or find a brighter spot.");
    else if (all > 200) p.tips.add("Very bright: lower Light to keep the highlights.");
    return p;
  }

  private static RectF place(float x, float y, float w, float h, float px, float py) {
    float k = Math.min(1, Math.min(.96f / w, .96f / h)); w *= k; h *= k;
    float left = Math.max(0, Math.min(1 - w, x - px * w)), top = Math.max(0, Math.min(1 - h, y - py * h));
    return new RectF(left, top, left + w, top + h);
  }
}
