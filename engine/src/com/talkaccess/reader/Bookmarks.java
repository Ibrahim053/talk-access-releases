/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Places in long pages to which the user wants to come back. */
final class Bookmarks {

  /** One place. The address is known only for pages in a browser. */
  static final class Mark {
    final String app;
    final String title;
    final String text;
    final String address;

    Mark(String app, String title, String text, String address) {
      this.app = app;
      this.title = title;
      this.text = text;
      this.address = address;
    }
  }

  interface Listener {
    /** The place of the reader now, or null when there is no text. Comes on the main thread. */
    void onPlace(Mark here);
  }

  private static final int MOST = 200;
  private static final int LONGEST = 80;
  private static final int MOST_STEPS = 300;
  private static final int MOST_ROUNDS = 20;
  private static final long LOAD_MS = 2500;
  private static final int LOADS = 6;

  /** How browsers call the box with the address. */
  private static final String[] ADDRESS = {"url_bar", "location_bar_edit_text", "url_field",
    "mozac_browser_toolbar_url_view", "omnibarTextInput"};

  private final ReaderService service;
  private final Speaker speaker;
  private final Engine engine;
  private final Handler main = new Handler(Looper.getMainLooper());

  Bookmarks(ReaderService service, Speaker speaker, Engine engine) {
    this.service = service;
    this.speaker = speaker;
    this.engine = engine;
  }

  void close() {
    main.removeCallbacksAndMessages(null);
  }

  // ---------------------------------------------------------------- the store

  private static SharedPreferences stored(Context context) {
    return Store.settings(context, "marks");
  }

  /** The newest one first. */
  static List<Mark> all(Context context) {
    List<Mark> marks = new ArrayList<>();
    try {
      JSONArray all = new JSONArray(stored(context).getString("all", "[]"));
      for (int i = 0; i < all.length(); i++) {
        JSONObject one = all.getJSONObject(i);
        marks.add(
            new Mark(
                one.optString("app"), one.optString("title"), one.optString("text"),
                one.optString("address")));
      }
    } catch (JSONException e) {
      marks.clear();
    }
    return marks;
  }

  private static void save(Context context, List<Mark> marks) {
    try {
      JSONArray all = new JSONArray();
      for (Mark mark : marks.subList(0, Math.min(MOST, marks.size()))) {
        all.put(
            new JSONObject()
                .put("app", mark.app).put("title", mark.title)
                .put("text", mark.text).put("address", mark.address));
      }
      stored(context).edit().putString("all", all.toString()).apply();
    } catch (JSONException e) {
      // The old ones stay.
    }
  }

  static void add(Context context, Mark mark) {
    List<Mark> marks = all(context);
    marks.removeIf(old -> isSame(old, mark));
    marks.add(0, mark);
    save(context, marks);
  }

  static void delete(Context context, Mark mark) {
    List<Mark> marks = all(context);
    marks.removeIf(old -> isSame(old, mark));
    save(context, marks);
  }

  private static boolean isSame(Mark one, Mark two) {
    return one.app.equals(two.app) && one.text.equals(two.text)
        && one.address.equals(two.address) && one.title.equals(two.title);
  }

  // ---------------------------------------------------------------- where the reader is

  void ask(Listener listener) {
    ask(listener, 8);
  }

  /** After the menu has closed, Android needs a moment to give the item back. */
  private void ask(Listener listener, int tries) {
    engine.post(
        () -> {
          if (tries > 0 && engine.here() == null) {
            main.postDelayed(() -> ask(listener, tries - 1), 250);
            return;
          }
          String text = engine.itemText();
          AccessibilityNodeInfo root = engine.root();
          String app = root == null ? "" : String.valueOf(root.getPackageName());
          Mark here =
              text.isEmpty() || root == null ? null
                  : new Mark(
                      app, title(root),
                      text.length() > LONGEST ? text.substring(0, LONGEST) : text, address(root, app));
          main.post(() -> listener.onPlace(here));
        });
  }

  private static String title(AccessibilityNodeInfo root) {
    AccessibilityWindowInfo window = root.getWindow();
    return window == null || window.getTitle() == null ? "" : window.getTitle().toString();
  }

  private static String address(AccessibilityNodeInfo root, String app) {
    for (String name : ADDRESS) {
      for (AccessibilityNodeInfo box :
          root.findAccessibilityNodeInfosByViewId(app + ":id/" + name)) {
        String text = Nodes.ownText(box).trim();
        if (text.contains(".") && !text.contains(" ")) {
          return text.contains("://") ? text : "https://" + text;
        }
      }
    }
    return "";
  }

  // ---------------------------------------------------------------- going there

  /** Opens the page first when it is not the one that is shown. */
  void goTo(Mark mark) {
    int asked = service.gestureCount;
    engine.post(
        () -> {
          AccessibilityNodeInfo root = engine.root();
          String app = root == null ? "" : String.valueOf(root.getPackageName());
          boolean there =
              mark.app.equals(app)
                  && (mark.address.isEmpty() || mark.address.equals(address(root, app)));
          if (there) {
            search(mark, asked, () -> toTop(mark, asked, 0));
          } else if (!mark.address.isEmpty()) {
            main.post(
                () -> {
                  speaker.say(service.getString(R.string.mark_opens, mark.title), true);
                  service.open(
                      new Intent(Intent.ACTION_VIEW, Uri.parse(mark.address)).setPackage(mark.app));
                  waitForPage(mark, asked, LOADS);
                });
          } else {
            lost(mark);
          }
        });
  }

  /** A page needs some seconds, and how many depends on the network. */
  private void waitForPage(Mark mark, int asked, int tries) {
    main.postDelayed(
        () -> {
          if (service.gestureCount != asked) {
            return;
          }
          search(
              mark, asked,
              () -> {
                if (tries > 1) {
                  waitForPage(mark, asked, tries - 1);
                } else {
                  toTop(mark, asked, 0);
                }
              });
        },
        LOAD_MS);
  }

  private void search(Mark mark, int asked, Runnable notFound) {
    search(mark, asked, notFound, 0);
  }

  /** The engine looks at some pages at once. A long text has more. */
  private void search(Mark mark, int asked, Runnable notFound, int round) {
    engine.search(
        Menu.simple(mark.text), false,
        () -> {
          // The user has done something else, so he does not look for it any more.
          if (service.gestureCount != asked) {
            return;
          }
          if (round < MOST_ROUNDS && list(true) != null) {
            main.post(() -> search(mark, asked, notFound, round + 1));
          } else {
            notFound.run();
          }
        });
  }

  /** What can move on, or null at its end. */
  private AccessibilityNodeInfo list(boolean forward) {
    AccessibilityNodeInfo root = engine.root();
    return root == null ? null
        : Order.edge(root, true, node -> Nodes.isVisible(node)
            && node.equals(Nodes.scrollable(node, forward)));
  }

  /** It was not below, so it is looked for once more from the top. */
  private void toTop(Mark mark, int asked, int step) {
    engine.post(
        () -> {
          if (service.gestureCount != asked) {
            return;
          }
          AccessibilityNodeInfo list = list(false);
          if (step < MOST_STEPS && list != null
              && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            main.postDelayed(() -> toTop(mark, asked, step + 1), 120);
          } else if (step == 0) {
            lost(mark);
          } else {
            main.postDelayed(() -> search(mark, asked, () -> lost(mark)), 300);
          }
        });
  }

  private void lost(Mark mark) {
    speaker.play(Sounds.EDGE);
    speaker.say(service.getString(R.string.mark_lost, mark.title), true);
  }
}
