package com.nabil.thirdline;

import android.app.*;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.List;

public class LibraryActivity extends Activity {
  @Override protected void onResume() { super.onResume(); show(); }

  private int tab;
  private String album;

  private void show() {
    List<File> items = tab == 2 ? Library.trash(this) : Library.list(this);
    if (tab == 3) items.removeIf(f -> album == null ? Library.album(f).isEmpty() : !Library.album(f).equals(album));
    if (tab == 1) items.removeIf(f -> !Library.favourite(f).exists());
    LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
    LinearLayout tabs = Ui.scrollRow(this, root);
    String[] names = {"All", "Favourites", "Recently deleted", "Albums", "Videos"};
    for (int i = 0; i < names.length; i++) {
      int index = i;
      Button b = Ui.button(this, tabs, names[i], v -> { tab = index; album = null; show(); });
      if (i == tab) b.setTextColor(Ui.ACCENT);
    }
    root.setFitsSystemWindows(true);
    setContentView(root);
    if (tab == 4) { videos(root); return; }
    if (tab == 3) {
      LinearLayout albums = Ui.scrollRow(this, root);
      for (String name : Library.albums(this)) {
        Button b = Ui.button(this, albums, name, v -> { album = name; show(); });
        if (name.equals(album)) b.setTextColor(Ui.ACCENT);
      }
    }
    if (items.isEmpty()) {
      TextView t = new TextView(this); t.setText("Nothing here yet."); t.setGravity(Gravity.CENTER);
      root.addView(t, -1, -1); return;
    }
    GridView grid = new GridView(this); grid.setNumColumns(3);
    int size = getResources().getDisplayMetrics().widthPixels / 3;
    grid.setAdapter(new BaseAdapter() {
      public int getCount() { return items.size(); }
      public Object getItem(int i) { return items.get(i); }
      public long getItemId(int i) { return i; }
      public View getView(int i, View old, ViewGroup parent) {
        ImageView v = old != null ? (ImageView) old : new ImageView(LibraryActivity.this);
        v.setLayoutParams(new AbsListView.LayoutParams(size, size));
        v.setScaleType(ImageView.ScaleType.CENTER_CROP); v.setPadding(2, 2, 2, 2);
        File thumb = Library.thumb(items.get(i));
        BitmapFactory.Options o = new BitmapFactory.Options();
        if (!thumb.exists()) o.inSampleSize = 8;
        v.setImageBitmap(BitmapFactory.decodeFile((thumb.exists() ? thumb : Library.photo(items.get(i))).getPath(), o));
        v.setContentDescription("Photo " + (i + 1));
        return v;
      }
    });
    grid.setOnItemClickListener((p, v, i, id) -> {
      File item = items.get(i);
      if (tab == 2) new AlertDialog.Builder(this).setMessage("Restore this photo?")
          .setPositiveButton("Restore", (d, w) -> { Library.deleted(item).delete(); show(); })
          .setNeutralButton("Delete forever", (d, w) -> { Library.delete(item); show(); }).show();
      else startActivity(new Intent(this, EditActivity.class).putExtra("item", item.getName()));
    });
    grid.setOnItemLongClickListener((p, v, i, id) -> {
      if (tab == 2) return false;
      new AlertDialog.Builder(this).setMessage("Move to Recently deleted?")
          .setPositiveButton("Delete", (d, w) -> { Library.mark(Library.deleted(items.get(i))); show(); })
          .setNegativeButton("Cancel", null).show();
      return true;
    });
    root.addView(grid, -1, -1);
  }

  /** Videos this app recorded or exported. */
  private void videos(LinearLayout root) {
    var base = android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
    java.util.List<android.net.Uri> uris = new java.util.ArrayList<>(); java.util.List<String> names = new java.util.ArrayList<>();
    try (var c = getContentResolver().query(base, new String[]{"_id", "_display_name"}, "_display_name LIKE ?", new String[]{"Thirdline_%"}, "date_added DESC")) {
      while (c != null && c.moveToNext()) {
        uris.add(android.content.ContentUris.withAppendedId(base, c.getLong(0)));
        names.add("▶  " + new java.text.SimpleDateFormat("d MMM, HH:mm:ss", java.util.Locale.US).format(new java.util.Date(
            Long.parseLong(c.getString(1).replaceAll("\\D", "")))));
      }
    } catch (Exception e) { names.clear(); uris.clear(); }
    if (uris.isEmpty()) { TextView t = new TextView(this); t.setText("No videos yet."); t.setGravity(Gravity.CENTER); root.addView(t, -1, -1); return; }
    ListView list = new ListView(this);
    list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names));
    list.setOnItemClickListener((p, v, i, id) -> startActivity(new Intent(this, VideoActivity.class).setData(uris.get(i))));
    list.setOnItemLongClickListener((p, v, i, id) -> {
      Intent send = new Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uris.get(i)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      startActivity(Intent.createChooser(send, "Share video")); return true;
    });
    root.addView(list, -1, -1);
  }
}
