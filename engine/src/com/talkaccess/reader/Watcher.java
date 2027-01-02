/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

/**
 * Says what one item says now, each time when it changes, while the user is somewhere else: a price,
 * a counter or that somebody is typing. It looks only while the screen is on.
 */
final class Watcher {

  private static final long EVERY_MS = 1000;

  /** A counter that changes each second must not talk all the time. */
  private static final long REST_MS = 3000;

  /** An item can be away for a moment, for example while a page loads. */
  private static final long GONE_MS = 30_000;

  private final ReaderService service;
  private final Speaker speaker;
  private final Engine engine;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable look = this::look;

  // Used on the thread of the engine only.
  private AccessibilityNodeInfo item;
  private String app = "";
  private String view = "";
  private String said = "";
  private long saidAt;
  private long goneAt;

  Watcher(ReaderService service, Speaker speaker, Engine engine) {
    this.service = service;
    this.speaker = speaker;
    this.engine = engine;
  }

  void close() {
    main.removeCallbacks(look);
  }

  /** Begins with the item of the reader, or ends when something is watched already. */
  void turn() {
    turn(8);
  }

  /** After the menu has closed, Android needs a moment to give the item back. */
  private void turn(int tries) {
    if (item == null && tries > 0 && engine.here() == null) {
      main.postDelayed(() -> engine.post(() -> turn(tries - 1)), 250);
      return;
    }
    if (item != null) {
      end(R.string.watch_off);
      return;
    }
    AccessibilityNodeInfo here = engine.here();
    String text = here == null || here.isPassword() ? "" : Nodes.name(here);
    if (here == null || here.isPassword()) {
      speaker.play(Sounds.EDGE);
      speaker.say(service.getString(R.string.no_text), true);
      return;
    }
    item = here;
    app = String.valueOf(here.getPackageName());
    view = here.getViewIdResourceName() == null ? "" : here.getViewIdResourceName();
    said = text;
    goneAt = 0;
    speaker.play(Sounds.ON);
    speaker.say(service.getString(R.string.watch_on, text), true);
    main.postDelayed(look, EVERY_MS);
  }

  private void end(int text) {
    item = null;
    main.removeCallbacks(look);
    speaker.play(Sounds.OFF);
    speaker.say(service.getString(text), false);
  }

  private void look() {
    if (service.getSystemService(PowerManager.class).isInteractive()) {
      engine.post(this::compare);
    }
    main.removeCallbacks(look);
    main.postDelayed(look, EVERY_MS);
  }

  private void compare() {
    if (item == null) {
      main.removeCallbacks(look);
      return;
    }
    long now = SystemClock.uptimeMillis();
    if (!item.refresh() && !findAgain()) {
      if (!app.equals(engine.front())) {
        // The user has gone to another app and can come back.
        goneAt = 0;
      } else if (goneAt == 0) {
        goneAt = now;
      } else if (now - goneAt > GONE_MS) {
        end(R.string.watch_gone);
      }
      return;
    }
    goneAt = 0;
    String text = Nodes.name(item);
    if (text.equals(said) || now - saidAt < REST_MS || speaker.isSpeaking()) {
      return;
    }
    said = text;
    saidAt = now;
    AccessibilityNodeInfo here = engine.here();
    // The reader says by itself what changes under it.
    if (!text.isEmpty() && !item.equals(here)) {
      speaker.say(text, false);
    }
  }

  /** The app has drawn its screen again, and the item has the same name there. */
  private boolean findAgain() {
    AccessibilityNodeInfo root = view.isEmpty() ? null : engine.root();
    if (root == null || !app.contentEquals(String.valueOf(root.getPackageName()))) {
      return false;
    }
    List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByViewId(view);
    // In a list many rows have the same name.
    if (found == null || found.size() != 1) {
      return false;
    }
    item = found.get(0);
    return true;
  }
}
