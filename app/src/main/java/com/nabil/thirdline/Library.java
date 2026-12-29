package com.nabil.thirdline;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.provider.MediaStore;
import android.os.Build;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Every photo keeps its untouched original, optional RAW, and edit settings. */
final class Library {
  static File root(Context c) { File f = new File(c.getFilesDir(), "library"); f.mkdirs(); return f; }
  static File create(Context c) {
    File f = new File(root(c), String.valueOf(System.currentTimeMillis())); f.mkdirs(); return f;
  }
  static File photo(File item) { return new File(item, "original.jpg"); }
  static File raw(File item) { return new File(item, "raw.dng"); }
  static File thumb(File item) { return new File(item, "thumb.jpg"); }

  static List<File> list(Context c) {
    List<File> out = new ArrayList<>();
    File[] all = root(c).listFiles();
    if (all != null) for (File f : all) if (photo(f).length() > 0 && !deleted(f).exists()) out.add(f);
    out.sort((a, b) -> b.getName().compareTo(a.getName()));
    return out;
  }

  static File deleted(File item) { return new File(item, "deleted"); }
  static File favourite(File item) { return new File(item, "favourite"); }
  static File live(File item) { return new File(item, "live.mp4"); }
  static void mark(File marker) { try { marker.createNewFile(); } catch (IOException ignored) {} }

  /** Recently deleted items; anything older than 30 days is removed for good. */
  static List<File> trash(Context c) {
    List<File> out = new ArrayList<>();
    File[] all = root(c).listFiles();
    if (all != null) for (File f : all) if (deleted(f).exists()) {
      if (System.currentTimeMillis() - deleted(f).lastModified() > 30L * 86400000) delete(f); else out.add(f);
    }
    out.sort((a, b) -> b.getName().compareTo(a.getName()));
    return out;
  }

  static void copy(Context c, Uri from, File to) throws IOException {
    try (InputStream in = c.getContentResolver().openInputStream(from)) { Files.copy(in, to.toPath()); }
  }

  static JSONObject read(File item) {
    try { return new JSONObject(new String(Files.readAllBytes(new File(item, "edit.json").toPath()), StandardCharsets.UTF_8)); }
    catch (Exception e) { return new JSONObject(); }
  }

  static void write(File item, JSONObject data) {
    try { Files.write(new File(item, "edit.json").toPath(), data.toString().getBytes(StandardCharsets.UTF_8)); }
    catch (IOException ignored) {}
  }

  static void delete(File item) {
    File[] all = item.listFiles();
    if (all != null) for (File f : all) f.delete();
    item.delete();
  }

  /** Copies a file into the public gallery under Pictures/Thirdline. */
  static boolean toGallery(Context c, File file, String name, String mime) {
    Uri u = null;
    try {
      ContentValues cv = new ContentValues();
      cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
      cv.put(MediaStore.Images.Media.MIME_TYPE, mime);
      if (Build.VERSION.SDK_INT >= 29) cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Thirdline");
      u = c.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
      try (OutputStream o = c.getContentResolver().openOutputStream(u)) { Files.copy(file.toPath(), o); }
      return true;
    } catch (Exception e) {
      if (u != null) c.getContentResolver().delete(u, null, null);
      return false;
    }
  }

  static File albumFile(File item) { return new File(item, "album"); }
  static String album(File item) {
    try { return new String(Files.readAllBytes(albumFile(item).toPath()), StandardCharsets.UTF_8); } catch (IOException e) { return ""; }
  }
  static void setAlbum(File item, String name) {
    if (name.isEmpty()) { albumFile(item).delete(); return; }
    try { Files.write(albumFile(item).toPath(), name.getBytes(StandardCharsets.UTF_8)); } catch (IOException ignored) {}
  }
  static Set<String> albums(Context c) {
    Set<String> out = new TreeSet<>();
    for (File f : list(c)) if (!album(f).isEmpty()) out.add(album(f));
    return out;
  }
}
