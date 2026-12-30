/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The apps in the order in which they were used, to go from one to the next with four fingers like
 * on the iPhone. Used on the main thread, except for the status bar.
 */
final class Apps {

  /** While the user goes from app to app, the order stays as it is. */
  private static final long WALK_MS = 6000;

  private static final int MOST = 12;

  private final Context context;

  /** The last one is the first. */
  private final List<String> used = new ArrayList<>();

  private int place = -1;
  private long walkedAt = -WALK_MS;

  Apps(Context context) {
    this.context = context;
  }

  /** An app is in front now. */
  void onFront(String name) {
    if (place >= 0 && place < used.size() && used.get(place).equals(name)
        || !isHome(name) && context.getPackageManager().getLaunchIntentForPackage(name) == null) {
      return;
    }
    if (SystemClock.uptimeMillis() - walkedAt < WALK_MS && used.contains(name)) {
      return;
    }
    if (place > 0) {
      // The walk has ended here, so this app was the last one.
      used.add(0, used.remove(place));
    }
    if (isHome(name)) {
      place = -1;
      return;
    }
    used.remove(name);
    used.add(0, name);
    place = 0;
    if (used.size() > MOST) {
      used.remove(MOST);
    }
  }

  boolean isHome(String name) {
    ResolveInfo home =
        context.getPackageManager()
            .resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY);
    return home != null && home.activityInfo.packageName.equals(name);
  }

  /** The names of the apps in small letters, to know them on the home screen. */
  private volatile Map<String, String> names;

  private volatile long namedAt;

  /** The app of this icon, or null. An icon can also say how many messages are new. */
  String ofIcon(AccessibilityNodeInfo item) {
    if (!item.isClickable() || !isHome(String.valueOf(item.getPackageName()))) {
      return null;
    }
    Map<String, String> known = names;
    if (known == null || SystemClock.uptimeMillis() - namedAt > 120_000) {
      known = new HashMap<>();
      PackageManager all = context.getPackageManager();
      for (ResolveInfo app : all.queryIntentActivities(
          new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
        known.put(
            String.valueOf(app.loadLabel(all)).trim().toLowerCase(Locale.ROOT),
            app.activityInfo.packageName);
      }
      names = known;
      namedAt = SystemClock.uptimeMillis();
    }
    String said = Nodes.name(item).trim().toLowerCase(Locale.ROOT);
    String best = "";
    for (String name : known.keySet()) {
      boolean fits = said.startsWith(name)
          && (said.length() == name.length()
              || !Character.isLetterOrDigit(said.charAt(name.length())));
      if (fits && name.length() > best.length()) {
        best = name;
      }
    }
    return best.isEmpty() ? null : known.get(best);
  }

  /** The app before or after this one, or null at the end. */
  String step(boolean before) {
    int next = before ? place + 1 : place - 1;
    if (next < 0 || next >= used.size()) {
      return null;
    }
    place = next;
    Log.i("TalkAccessWindow", "apps " + used + " " + next);
    walkedAt = SystemClock.uptimeMillis();
    return used.get(next);
  }

  /** Whether the item is in the small bar with the time and the battery. */
  static boolean isStatusBar(AccessibilityNodeInfo item) {
    AccessibilityWindowInfo window = item == null ? null : item.getWindow();
    if (window == null || window.getType() != AccessibilityWindowInfo.TYPE_SYSTEM
        || !"com.android.systemui".contentEquals(String.valueOf(item.getPackageName()))) {
      return false;
    }
    Rect place = new Rect();
    window.getBoundsInScreen(place);
    return place.top <= 0 && place.height() * 4 < place.width();
  }
}
