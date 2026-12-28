/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** The apps that can be opened. */
public final class Apps {

  /** An app with the name that the user sees. */
  public static final class App {
    public final String label;
    public final String packageName;

    App(String label, String packageName) {
      this.label = label;
      this.packageName = packageName;
    }
  }

  private static final long KEEP_MS = 10 * 60 * 1000;

  private final Context context;
  private List<App> apps;
  private long loadedAt;

  public Apps(Context context) {
    this.context = context;
  }

  /** The apps by name. The first call takes a while on phones with many apps. */
  public synchronized List<App> list() {
    long now = android.os.SystemClock.elapsedRealtime();
    if (apps == null || now - loadedAt > KEEP_MS) {
      PackageManager packages = context.getPackageManager();
      Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
      List<App> found = new ArrayList<>();
      for (ResolveInfo info : packages.queryIntentActivities(intent, 0)) {
        found.add(
            new App(
                String.valueOf(info.loadLabel(packages)).trim(), info.activityInfo.packageName));
      }
      Collator order = Collator.getInstance();
      Collections.sort(found, (a, b) -> order.compare(a.label, b.label));
      apps = found;
      loadedAt = now;
    }
    return apps;
  }

  public String label(String packageName) {
    PackageManager packages = context.getPackageManager();
    try {
      ApplicationInfo info = packages.getApplicationInfo(packageName, 0);
      return String.valueOf(packages.getApplicationLabel(info)).trim();
    } catch (PackageManager.NameNotFoundException e) {
      return "";
    }
  }

  /** Opens an app by its package or its name. */
  public boolean open(String name) {
    String key = name.trim();
    if (key.isEmpty()) {
      return false;
    }
    PackageManager packages = context.getPackageManager();
    Intent intent = key.indexOf('.') > 0 ? packages.getLaunchIntentForPackage(key) : null;
    if (intent == null) {
      App app = find(key);
      intent = app == null ? null : packages.getLaunchIntentForPackage(app.packageName);
    }
    if (intent == null) {
      return false;
    }
    try {
      context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  /** The app with exactly this name, or else the first one whose name contains it. */
  public App find(String name) {
    String key = normalize(name);
    App partial = null;
    for (App app : list()) {
      String label = normalize(app.label);
      if (label.equals(key)) {
        return app;
      }
      if (partial == null && key.length() > 1 && label.contains(key)) {
        partial = app;
      }
    }
    return partial;
  }

  /** Makes Arabic spellings of the same word equal. */
  public static String normalize(String text) {
    return text.toLowerCase(Locale.ROOT)
        .replaceAll("[\\u064B-\\u0652\\u0640]", "")
        .replaceAll("[أإآ]", "ا")
        .replace('ة', 'ه')
        .replace('ى', 'ي')
        .replaceAll("[\\p{Punct}،؟]", " ")
        .replaceAll("\\s+", " ")
        .trim();
  }
}
