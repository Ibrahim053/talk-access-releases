/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.media.SoundPool;

/** The short sounds. Their numbers are their places in {@link #FILES}. */
final class Sounds {

  static final int FOCUS = 0;
  static final int CONTROL = 1;
  static final int CLICK = 2;
  static final int HOLD = 3;
  static final int EDGE = 4;
  static final int SCROLL = 5;
  static final int WINDOW = 6;
  static final int ROTOR = 7;
  static final int DONE = 8;
  static final int BACK = 9;
  static final int ON = 10;
  static final int OFF = 11;

  private static final int[] FILES = {
    R.raw.focus, R.raw.control, R.raw.click, R.raw.hold, R.raw.edge, R.raw.scroll, R.raw.window,
    R.raw.rotor, R.raw.done, R.raw.back, R.raw.on, R.raw.off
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

  void play(int sound) {
    float level = LEVELS[settings.soundLevel];
    pool.play(loaded[sound], level, level, 1, 0, 1);
  }

  void close() {
    pool.release();
  }
}
