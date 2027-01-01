/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.accessibility.AccessibilityEvent;
import java.util.Date;

/** Speaks the notifications. Used on the thread of the engine. */
final class Notices {

  private final AccessibilityService service;
  private final Speaker speaker;
  private final SecondVoice second;
  private final History history;
  private final Sleep sleep;
  private String last = "";
  private long lastAt;

  /** The notification of the alarm that rang last. */
  private volatile Notification alarm;

  Notices(
      AccessibilityService service, Speaker speaker, SecondVoice second, History history,
      Sleep sleep) {
    this.service = service;
    this.speaker = speaker;
    this.second = second;
    this.history = history;
    this.sleep = sleep;
  }

  Notification alarm() {
    return alarm;
  }

  void onEvent(AccessibilityEvent event, String text) {
    if (!(event.getParcelableData() instanceof Notification)) {
      speaker.say(text, false);
      return;
    }
    Notification notification = (Notification) event.getParcelableData();
    if (service.getPackageName().contentEquals(String.valueOf(event.getPackageName()))) {
      // The reader has said it itself.
      return;
    }
    if (Notification.CATEGORY_ALARM.equals(notification.category)) {
      alarm = notification;
    }
    if (text.isEmpty()) {
      text = textOf(notification);
    }
    long now = SystemClock.uptimeMillis();
    if (text.isEmpty() || text.equals(last) && now - lastAt < 3000) {
      // Apps send a group and its message together.
      return;
    }
    last = text;
    lastAt = now;
    String app = appName(event.getPackageName());
    String time = DateFormat.getTimeFormat(service).format(new Date());
    history.add(app + ": " + text + ", " + time);
    if (!Settings.get(service).notifications) {
      return;
    }
    if (sleep.isLocked()) {
      text = service.getString(R.string.locked_notification, app);
    } else {
      text = app + ": " + text;
    }
    if (Settings.get(service).noticeSound) {
      speaker.play(Sounds.ALERT);
    }
    second.say(SecondVoice.FOR_NOTIFICATIONS, text, false);
  }

  /** Newer apps give no text for the event, so it comes from the notification itself. */
  private static String textOf(Notification notification) {
    Bundle extras = notification.extras;
    String title = extras == null ? "" : Nodes.clean(extras.getCharSequence(Notification.EXTRA_TITLE));
    String text = extras == null ? "" : Nodes.clean(extras.getCharSequence(Notification.EXTRA_TEXT));
    return title.isEmpty() || text.isEmpty() ? title + text : title + ", " + text;
  }

  String appName(CharSequence name) {
    if (name == null) {
      return "";
    }
    PackageManager apps = service.getPackageManager();
    try {
      return String.valueOf(apps.getApplicationLabel(apps.getApplicationInfo(name.toString(), 0)));
    } catch (PackageManager.NameNotFoundException e) {
      return "";
    }
  }
}
