/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.media.SoundPool;
import android.view.accessibility.AccessibilityNodeInfo;

/** The short sounds. Their numbers are their places in {@link #FILES}. */
final class Sounds {

  static final int TEXT = 0;
  static final int ROW = 1;
  static final int BUTTON = 2;
  static final int CHECKBOX = 3;
  static final int TOGGLE = 4;
  static final int RADIO = 5;
  static final int EDIT = 6;
  static final int SLIDER = 7;
  static final int DROPDOWN = 8;
  static final int TAB = 9;
  static final int LINK = 10;
  static final int IMAGE = 11;
  static final int HEADING = 12;
  static final int CLICK = 13;
  static final int HOLD = 14;
  static final int EDGE = 15;
  static final int SCROLL = 16;
  static final int WINDOW = 17;
  static final int DIALOG = 18;
  static final int POPUP = 19;
  static final int ROTOR = 20;
  static final int DONE = 21;
  static final int BACK = 22;
  static final int ON = 23;
  static final int OFF = 24;
  static final int CLOCK = 25;
  static final int PASSWORD = 26;
  static final int PROGRESS = 27;
  static final int ALERT = 28;
  static final int COPY = 29;
  static final int DELETE = 30;
  static final int ERROR = 31;
  static final int LOCK = 32;
  static final int UNLOCK = 33;

  private static final int[] FILES = {
    R.raw.text, R.raw.row, R.raw.button, R.raw.checkbox, R.raw.toggle, R.raw.radio, R.raw.edit,
    R.raw.slider, R.raw.dropdown, R.raw.tab, R.raw.link, R.raw.image, R.raw.heading, R.raw.click,
    R.raw.hold, R.raw.edge, R.raw.scroll, R.raw.window, R.raw.dialog, R.raw.popup, R.raw.rotor,
    R.raw.done, R.raw.back, R.raw.on, R.raw.off, R.raw.clock,
    R.raw.password, R.raw.progress, R.raw.alert, R.raw.copy, R.raw.delete, R.raw.error,
    R.raw.lock, R.raw.unlock
  };

  /** Medium, quiet and loud. */
  private static final float[] LEVELS = {0.6f, 0.25f, 1f};

  private final SoundPool pool =
      new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(Speaker.AUDIO).build();
  private final int[] loaded = new int[FILES.length];
  private final Settings settings;

  Sounds(Context context) {
    settings = Settings.get(context);
    for (int i = 0; i < FILES.length; i++) {
      loaded[i] = pool.load(context, FILES[i], 1);
    }
  }

  /** The sound of an item. */
  static int of(AccessibilityNodeInfo item) {
    if (item.isPassword()) {
      return PASSWORD;
    }
    boolean fixedBar = item.getRangeInfo() != null && !Actions.isSlider(item);
    return fixedBar ? PROGRESS : Nodes.sound(item);
  }

  void play(int sound) {
    float level = LEVELS[settings.soundLevel];
    pool.play(loaded[sound], level, level, 1, 0, 1);
  }

  void close() {
    pool.release();
  }
}
