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

  private void show() {
    List<File> items = Library.list(this);
    if (items.isEmpty()) {
      TextView t = new TextView(this); t.setText("Your photos will appear here."); t.setGravity(Gravity.CENTER);
      setContentView(t); return;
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
    grid.setOnItemClickListener((p, v, i, id) ->
        startActivity(new Intent(this, EditActivity.class).putExtra("item", items.get(i).getName())));
    grid.setOnItemLongClickListener((p, v, i, id) -> {
      new AlertDialog.Builder(this).setMessage("Delete this photo from the Thirdline library? Copies saved to your gallery stay.")
          .setPositiveButton("Delete", (d, w) -> { Library.delete(items.get(i)); show(); })
          .setNegativeButton("Cancel", null).show();
      return true;
    });
    setContentView(grid);
  }
}
