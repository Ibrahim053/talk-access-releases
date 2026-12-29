/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.PendingIntent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

/** Stops an alarm or a timer that rings now, wherever the user is on the phone. */
final class Alarm {

  // Written in the simple form that Menu.simple makes. Putting an alarm off is not stopping it.
  private static final String[] STOP = {
    "dismiss", "stop", "turn off", "ايقاف", "اوقف", "رفض", "تجاهل", "انهاء", "الغاء", "صرف", "اغلاق"
  };
  private static final String[] LATER = {"snooze", "غفوه", "تاجيل", "ايقاف مؤقت", "لاحقا"};

  private Alarm() {}

  static boolean isRinging(AccessibilityService service) {
    AudioManager audio = (AudioManager) service.getSystemService(AccessibilityService.AUDIO_SERVICE);
    for (AudioPlaybackConfiguration sound : audio.getActivePlaybackConfigurations()) {
      if (sound.getAudioAttributes().getUsage() == AudioAttributes.USAGE_ALARM) {
        return true;
      }
    }
    return false;
  }

  /** Runs on the thread of the engine. Returns whether something was pressed. */
  static boolean stop(AccessibilityService service, Notification notice) {
    if (notice != null && notice.actions != null) {
      for (Notification.Action action : notice.actions) {
        if (action.actionIntent != null && isStop(String.valueOf(action.title))) {
          try {
            action.actionIntent.send();
            Log.i("TalkAccessGesture", "alarm: notification");
            return true;
          } catch (PendingIntent.CanceledException e) {
            // It belongs to an older alarm.
            break;
          }
        }
      }
    }
    for (AccessibilityWindowInfo window : service.getWindows()) {
      AccessibilityNodeInfo root = window.getRoot();
      if (root == null || service.getPackageName().contentEquals(
          String.valueOf(root.getPackageName()))) {
        continue;
      }
      String app = String.valueOf(root.getPackageName());
      if (!app.contains("clock") && !app.contains("alarm") && !app.contains("systemui")) {
        // A button with this word in another app does something else.
        continue;
      }
      AccessibilityNodeInfo node = Order.edge(root, true, Nodes::isStop);
      for (int i = 0; node != null && i < 80; i++) {
        if (isStop(Nodes.name(node)) && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
          Log.i("TalkAccessGesture", "alarm: button");
          return true;
        }
        node = Order.next(node, true, Nodes::isStop);
      }
    }
    return false;
  }

  private static boolean isStop(String name) {
    String text = Menu.simple(name);
    return has(text, STOP) && !has(text, LATER);
  }

  private static boolean has(String text, String[] words) {
    for (String word : words) {
      if (text.contains(word)) {
        return true;
      }
    }
    return false;
  }
}
