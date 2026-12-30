/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A picture that fills the screen. Each thing in it says its name where the finger touches it. */
public final class ExploreActivity extends Activity {

  private static final class Thing {
    final RectF place;
    final String name;

    Thing(RectF place, String name) {
      this.place = place;
      this.name = name;
    }

    float size() {
      return place.width() * place.height();
    }
  }

  private static byte[] picture;
  private static List<Thing> things = new ArrayList<>();

  /** Returns false when the answer names no thing with its place. */
  static boolean show(Context context, byte[] picture, String answer) {
    List<Thing> found = read(answer);
    if (found.isEmpty()) {
      return false;
    }
    ExploreActivity.picture = picture;
    things = found;
    context.startActivity(
        new Intent(context, ExploreActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
    return true;
  }

  private static List<Thing> read(String answer) {
    List<Thing> found = new ArrayList<>();
    int start = answer.indexOf('[');
    int end = answer.lastIndexOf(']');
    if (start < 0 || end < start) {
      return found;
    }
    try {
      JSONArray all = new JSONArray(answer.substring(start, end + 1));
      for (int i = 0; i < all.length() && found.size() < 40; i++) {
        JSONObject one = all.optJSONObject(i);
        JSONArray box = one == null ? null : one.optJSONArray("box_2d");
        String name = one == null ? "" : one.optString("label").trim();
        if (box == null || box.length() != 4 || name.isEmpty()) {
          continue;
        }
        RectF place =
            new RectF(part(box, 1), part(box, 0), part(box, 3), part(box, 2));
        if (place.right > place.left && place.bottom > place.top) {
          found.add(new Thing(place, name));
        }
      }
    } catch (JSONException e) {
      found.clear();
    }
    // Small things lie on top of the large ones behind them.
    found.sort((one, other) -> Float.compare(other.size(), one.size()));
    return found;
  }

  private static float part(JSONArray box, int index) {
    return (float) Math.max(0, Math.min(1, box.optDouble(index, 0) / 1000));
  }

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    byte[] shown = picture;
    if (shown == null) {
      finish();
      return;
    }
    setTitle(R.string.act_explore);
    Bitmap bitmap = BitmapFactory.decodeByteArray(shown, 0, shown.length);
    Board board = new Board(this, bitmap);
    board.setFitsSystemWindows(true);
    setContentView(board);
  }

  @Override
  protected void onDestroy() {
    if (isFinishing()) {
      picture = null;
      things = new ArrayList<>();
    }
    super.onDestroy();
  }

  private static final class Board extends ViewGroup {

    private final float shape;
    private final List<Thing> list = things;

    Board(Context context, Bitmap bitmap) {
      super(context);
      setBackgroundColor(Color.BLACK);
      shape = bitmap == null ? 1 : bitmap.getWidth() / (float) bitmap.getHeight();
      ImageView image = new ImageView(context);
      image.setImageBitmap(bitmap);
      image.setScaleType(ImageView.ScaleType.FIT_XY);
      image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      addView(image);
      for (Thing thing : list) {
        View view = new View(context);
        view.setContentDescription(thing.name);
        view.setFocusable(true);
        addView(view);
      }
    }

    @Override
    protected void onMeasure(int width, int height) {
      setMeasuredDimension(MeasureSpec.getSize(width), MeasureSpec.getSize(height));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
      int width = getWidth() - getPaddingLeft() - getPaddingRight();
      int height = getHeight() - getPaddingTop() - getPaddingBottom();
      float wide = Math.min(width, height * shape);
      float high = wide / shape;
      float x = getPaddingLeft() + (width - wide) / 2;
      float y = getPaddingTop() + (height - high) / 2;
      float least = 32 * getResources().getDisplayMetrics().density;
      put(getChildAt(0), new RectF(x, y, x + wide, y + high));
      for (int i = 0; i < list.size(); i++) {
        RectF part = list.get(i).place;
        RectF place =
            new RectF(
                x + part.left * wide, y + part.top * high,
                x + part.right * wide, y + part.bottom * high);
        // A finger must be able to find it.
        place.inset(
            Math.min(0, (place.width() - least) / 2), Math.min(0, (place.height() - least) / 2));
        put(getChildAt(i + 1), place);
      }
    }

    private static void put(View view, RectF place) {
      view.measure(
          MeasureSpec.makeMeasureSpec(Math.round(place.width()), MeasureSpec.EXACTLY),
          MeasureSpec.makeMeasureSpec(Math.round(place.height()), MeasureSpec.EXACTLY));
      view.layout(
          Math.round(place.left), Math.round(place.top),
          Math.round(place.left) + view.getMeasuredWidth(),
          Math.round(place.top) + view.getMeasuredHeight());
    }
  }
}
