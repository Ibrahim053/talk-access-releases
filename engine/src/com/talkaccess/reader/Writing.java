/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The handwriting of the iPhone: one finger draws letters, and they are written into the text box.
 * On the home screen they look for an app, on the lock screen they press the keys of the number.
 * Runs on the main thread.
 */
final class Writing {

  /** The letter ends when no line follows for so long. */
  private static final long LETTER_MS = 750;

  private static final int[] KINDS = {
    R.string.ink_small, R.string.ink_large, R.string.ink_digits, R.string.ink_marks,
    R.string.ink_arabic
  };

  private final ReaderService service;
  private final Speaker speaker;
  private final Engine engine;
  private final Apps apps;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable know = this::know;
  private final List<List<float[]>> drawn = new ArrayList<>();

  private volatile boolean on;
  private int kind;

  /** What the last letter can be, and which of them is written now. */
  private List<String> guesses = new ArrayList<>();

  private int guess;

  /** The letters for the name of an app, and the apps that begin with them. */
  private String wanted = "";

  private final List<ResolveInfo> found = new ArrayList<>();
  private int chosen;

  Writing(ReaderService service, Speaker speaker, Engine engine, Apps apps) {
    this.service = service;
    this.speaker = speaker;
    this.engine = engine;
    this.apps = apps;
  }

  boolean isOn() {
    return on;
  }

  void toggle() {
    if (on) {
      end();
      return;
    }
    if (!service.canPass()) {
      speaker.say(service.getString(R.string.pass_old), true);
      return;
    }
    on = true;
    reset();
    kind = isLocked() ? Ink.DIGITS
        : Locale.getDefault().getLanguage().equals("ar") ? Ink.ARABIC : Ink.SMALL;
    speaker.play(Sounds.ON);
    speaker.say(
        service.getString(R.string.ink_on, service.getString(KINDS[kind])), true);
  }

  void end() {
    if (on) {
      on = false;
      reset();
      speaker.play(Sounds.OFF);
      speaker.say(service.getString(R.string.ink_off), true);
    }
  }

  private void reset() {
    main.removeCallbacks(know);
    drawn.clear();
    guesses = new ArrayList<>();
    wanted = "";
    found.clear();
  }

  private boolean isLocked() {
    KeyguardManager lock = (KeyguardManager) service.getSystemService(Context.KEYGUARD_SERVICE);
    return lock != null && lock.isKeyguardLocked();
  }

  /** The finger is on the screen again. */
  void onFinger() {
    main.removeCallbacks(know);
  }

  /** One line of a letter. */
  void onLine(List<float[]> line) {
    drawn.add(line);
    main.postDelayed(know, LETTER_MS);
  }

  private void know() {
    if (drawn.isEmpty() || !on) {
      return;
    }
    List<List<float[]>> letter = new ArrayList<>(drawn);
    drawn.clear();
    guesses = Ink.find(letter, kind, false);
    guess = 0;
    if (guesses.isEmpty()) {
      speaker.play(Sounds.ERROR);
      return;
    }
    write(guesses.get(0), false);
  }

  /** @param instead whether it takes the place of the letter before */
  private void write(String letter, boolean instead) {
    if (isLocked()) {
      // Nobody around shall hear the number.
      speaker.play(Sounds.KEY);
      if (instead) {
        press(null);
      }
      press(letter);
      return;
    }
    if (apps.isHome(engine.front())) {
      wanted = (instead && !wanted.isEmpty()
          ? wanted.substring(0, wanted.length() - 1) : wanted) + letter;
      findApps(letter);
      return;
    }
    type(letter, instead);
  }

  /** Presses the key with this name, or the one that deletes. */
  private void press(String name) {
    engine.onGesture(
        () -> {
          AccessibilityNodeInfo key = Look.key(service, name);
          if (key == null || !key.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            speaker.play(Sounds.ERROR);
          }
        });
  }

  private void type(String letter, boolean instead) {
    engine.onGesture(
        () -> {
          AccessibilityNodeInfo box = engine.editor();
          if (box == null) {
            // No text is written here, so the letter looks for an item.
            String wanted = Menu.simple(letter);
            if (!wanted.isEmpty()) {
              engine.moveTo(
                  node -> engine.isItem(node)
                      && Menu.simple(Nodes.name(node)).startsWith(wanted),
                  true);
            }
          } else if (box.isPassword()) {
            main.post(
                () -> {
                  if (instead) {
                    press(null);
                  }
                  if (!letter.isEmpty()) {
                    press(letter);
                  }
                });
          } else {
            engine.typing().draw(box, letter, instead);
          }
        });
  }

  // ---------------------------------------------------------------- the apps

  private void findApps(String letter) {
    found.clear();
    chosen = 0;
    String start = Menu.simple(wanted);
    if (!start.isEmpty()) {
      List<ResolveInfo> later = new ArrayList<>();
      for (ResolveInfo app : service.getPackageManager().queryIntentActivities(
          new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
        String name = Menu.simple(nameOf(app));
        if (name.startsWith(start)) {
          found.add(app);
        } else if (name.contains(" " + start)) {
          later.add(app);
        }
      }
      found.addAll(later);
    }
    if (found.isEmpty()) {
      speaker.play(Sounds.EDGE);
      speaker.say(letter + ". " + service.getString(R.string.ink_no_app, wanted), true);
    } else {
      speaker.say(
          letter + ". "
              + service.getString(R.string.ink_apps, found.size(), nameOf(found.get(0))),
          true);
    }
  }

  private String nameOf(ResolveInfo app) {
    return String.valueOf(app.loadLabel(service.getPackageManager()));
  }

  // ---------------------------------------------------------------- the other gestures

  /** Returns false when the gesture means what it always does. */
  boolean onGesture(int gesture) {
    boolean home = !isLocked() && apps.isHome(engine.front());
    switch (gesture) {
      case ReaderService.GESTURE_2_FINGER_SWIPE_RIGHT:
        if (home && !found.isEmpty()) {
          ResolveInfo app = found.get(chosen);
          reset();
          on = false;
          service.openApp(app.activityInfo.packageName);
        } else if (!home) {
          guesses = new ArrayList<>();
          type(" ", false);
        }
        return true;
      case ReaderService.GESTURE_2_FINGER_SWIPE_LEFT:
        guesses = new ArrayList<>();
        if (isLocked()) {
          press(null);
        } else if (home) {
          wanted = wanted.isEmpty() ? "" : wanted.substring(0, wanted.length() - 1);
          speaker.play(Sounds.DELETE);
          findApps(wanted);
        } else {
          type("", true);
        }
        return true;
      case ReaderService.GESTURE_2_FINGER_SWIPE_UP:
      case ReaderService.GESTURE_2_FINGER_SWIPE_DOWN:
        boolean down = gesture == ReaderService.GESTURE_2_FINGER_SWIPE_DOWN;
        if (home && found.size() > 1) {
          chosen = (chosen + (down ? 1 : found.size() - 1)) % found.size();
          speaker.say(nameOf(found.get(chosen)), true);
        } else if (guesses.size() > 1) {
          guess = (guess + (down ? 1 : guesses.size() - 1)) % guesses.size();
          write(guesses.get(guess), true);
        } else {
          speaker.play(Sounds.EDGE);
        }
        return true;
      case ReaderService.GESTURE_3_FINGER_SWIPE_RIGHT:
        guesses = new ArrayList<>();
        type("\n", false);
        return true;
      case ReaderService.GESTURE_3_FINGER_SWIPE_UP:
      case ReaderService.GESTURE_3_FINGER_SWIPE_DOWN:
        boolean next = gesture == ReaderService.GESTURE_3_FINGER_SWIPE_DOWN;
        kind = (kind + (next ? 1 : KINDS.length - 1)) % KINDS.length;
        guesses = new ArrayList<>();
        speaker.say(service.getString(KINDS[kind]), true);
        return true;
      case ReaderService.GESTURE_3_FINGER_SINGLE_TAP:
        speaker.say(service.getString(KINDS[kind]), true);
        return true;
      case Touches.SCRUB:
        end();
        return true;
      case Touches.TURN_RIGHT:
      case Touches.TURN_LEFT:
        // Another setting of the rotor ends it too.
        end();
        return false;
      default:
        return false;
    }
  }
}
