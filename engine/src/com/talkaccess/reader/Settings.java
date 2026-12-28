/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.SharedPreferences;

/** The choices of the user, kept in memory so that reading one costs nothing. */
final class Settings implements SharedPreferences.OnSharedPreferenceChangeListener {

  static final String RATE = "rate";
  static final String VOICE = "voice";
  static final String MOVEMENT = "movement";
  static final String SOUNDS = "sounds";

  static final String ECHO = "echo";
  static final String NOTIFICATIONS = "notifications";

  static final String AUTO_UPDATE = "auto_update";

  static final int ECHO_LETTERS = 0;
  static final int ECHO_WORDS = 1;
  static final int ECHO_BOTH = 2;
  static final int ECHO_NOTHING = 3;

  static final int RIGHT_IS_NEXT = 0;
  static final int LEFT_IS_NEXT = 1;
  static final int DOWN_IS_NEXT = 2;

  private static Settings instance;

  final SharedPreferences stored;
  volatile int rate;
  volatile int movement;
  volatile int echo;
  volatile boolean notifications;
  volatile boolean autoUpdate;
  volatile boolean sounds;
  volatile String voice;

  private Settings(Context context) {
    stored = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    stored.registerOnSharedPreferenceChangeListener(this);
    onSharedPreferenceChanged(stored, null);
  }

  static synchronized Settings get(Context context) {
    if (instance == null) {
      instance = new Settings(context.getApplicationContext());
    }
    return instance;
  }

  @Override
  public void onSharedPreferenceChanged(SharedPreferences changed, String key) {
    rate = stored.getInt(RATE, 100);
    movement = stored.getInt(MOVEMENT, RIGHT_IS_NEXT);
    echo = stored.getInt(ECHO, ECHO_LETTERS);
    notifications = stored.getBoolean(NOTIFICATIONS, true);
    autoUpdate = stored.getBoolean(AUTO_UPDATE, true);
    sounds = stored.getBoolean(SOUNDS, true);
    voice = stored.getString(VOICE, "");
  }

  void setRate(int percent) {
    rate = Math.max(30, Math.min(600, percent));
    stored.edit().putInt(RATE, rate).apply();
  }
}
