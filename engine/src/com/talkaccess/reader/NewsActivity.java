/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** What is new in this version, or in the one that can be installed. Each point is an item. */
public final class NewsActivity extends Activity {

  private static final String TEXT = "text";
  private static final String NAME = "name";
  private static final String SEEN = "news_seen";

  /** Between the Arabic and the English text of a release. */
  private static final String ENGLISH = "<!-- en -->";

  /** Here the results of the tests begin. They are not for the users of the phone. */
  private static final String TESTS = "### ";

  /** A text of null shows the news of the version that is installed. */
  static Intent open(Context context, String name, String text) {
    return new Intent(context, NewsActivity.class).putExtra(NAME, name).putExtra(TEXT, text);
  }

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    String text = getIntent().getStringExtra(TEXT);
    String name = getIntent().getStringExtra(NAME);
    setTitle(getString(R.string.news_of, text == null ? Errors.name(this) : name));
    LinearLayout all = new LinearLayout(this);
    all.setOrientation(LinearLayout.VERTICAL);
    int space = Math.round(16 * getResources().getDisplayMetrics().density);
    all.setPadding(space, space, space, space);
    for (String line : (text == null ? own(this) : text).split("\n")) {
      String clean = line.replaceFirst("^(#+|-)\\s*", "").trim();
      if (clean.isEmpty()) {
        continue;
      }
      TextView item = new TextView(this);
      item.setText(clean);
      item.setTextSize(line.startsWith("#") ? 22 : 18);
      item.setPadding(0, space / 2, 0, space / 2);
      item.setAccessibilityHeading(line.startsWith("#"));
      all.addView(item);
    }
    ScrollView page = new ScrollView(this);
    page.setFitsSystemWindows(true);
    page.addView(all);
    setContentView(page);
  }

  private static boolean isArabic() {
    return Locale.getDefault().getLanguage().equals("ar");
  }

  private static String own(Context context) {
    String file = isArabic() ? "news-ar.txt" : "news-en.txt";
    try (InputStream in = context.getAssets().open(file)) {
      ByteArrayOutputStream all = new ByteArrayOutputStream();
      byte[] part = new byte[4096];
      for (int n = in.read(part); n >= 0; n = in.read(part)) {
        all.write(part, 0, n);
      }
      return new String(all.toByteArray(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      return "";
    }
  }

  /** The part of a release's text that is for the user, in his language when there is one. */
  static String of(String release) {
    String text = release.replace("\r", "");
    int english = text.indexOf(ENGLISH);
    int tests = text.indexOf(TESTS, Math.max(0, english));
    if (tests >= 0) {
      text = text.substring(0, tests);
    }
    if (english < 0) {
      return text.trim();
    }
    return (isArabic() ? text.substring(0, english) : text.substring(english + ENGLISH.length()))
        .trim();
  }

  // ---------------------------------------------------------------- after an update

  /** Returns what to say once after an update, or null. Keeps a notification that opens the news. */
  static String afterUpdate(Context context) {
    SharedPreferences stored = Store.settings(context, "update");
    int now = Errors.version(context);
    int before = stored.getInt(SEEN, 0);
    if (before == now) {
      return null;
    }
    stored.edit().putInt(SEEN, now).apply();
    if (before == 0 && !wasUpdated(context)) {
      return null;
    }
    notifyUser(context);
    return context.getString(R.string.news_said, Errors.name(context));
  }

  private static boolean wasUpdated(Context context) {
    try {
      PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
      return info.lastUpdateTime > info.firstInstallTime;
    } catch (PackageManager.NameNotFoundException e) {
      return false;
    }
  }

  private static void notifyUser(Context context) {
    NotificationManager notices =
        (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
    if (!notices.areNotificationsEnabled()) {
      return;
    }
    notices.createNotificationChannel(
        new NotificationChannel(
            "updates", context.getString(R.string.group_updates),
            NotificationManager.IMPORTANCE_LOW));
    notices.cancel(7);
    notices.notify(
        8,
        new Notification.Builder(context, "updates")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.news_of, Errors.name(context)))
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 8,
                    open(context, null, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
            .build());
  }
}
