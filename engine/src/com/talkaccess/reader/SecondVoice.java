/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.util.Log;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Locale;
import java.util.Set;

/**
 * Another voice, for what does not come from the finger of the user, such as notifications. It
 * waits until the reader is quiet, so that two voices do not talk together. It is loaded only while
 * it is needed. It has a thread of its own, because a voice can take seconds to answer.
 */
final class SecondVoice {

  static final String FOR_NOTIFICATIONS = "voice2_notifications";
  static final String FOR_STATUS = "voice2_status";
  static final String FOR_ASSISTANT = "voice2_assistant";
  static final String ENGINE = "voice2_engine";
  static final String VOICE = "voice2_voice";
  static final String RATE = "voice2_rate";
  static final String PITCH = "voice2_pitch";
  static final String VOLUME = "voice2_volume";
  static final int NORMAL = 100;

  private static final long WAIT_MS = 200;
  private static final long LONGEST_WAIT_MS = 20_000;
  private static final long CLOSE_AFTER_MS = 5 * 60_000;
  private static final int MOST_WAITING = 10;

  private final Context context;
  private final SharedPreferences stored;
  private final Speaker first;
  private final HandlerThread thread = new HandlerThread("voice2");
  private final Handler hands;
  private final Deque<String> waiting = new ArrayDeque<>();
  private final Runnable next = this::next;
  private final Runnable close = this::closeNow;

  private TextToSpeech voice;
  private String usedEngine;
  private boolean ready;
  private long waited;

  SecondVoice(Context context, Speaker first) {
    this.context = context;
    this.first = first;
    stored = Settings.get(context).stored;
    thread.start();
    hands = new Handler(thread.getLooper());
  }

  /** Speaks with this voice when the user wants it for this use, and else with the first one. */
  void say(String use, String text, boolean now) {
    if (text == null || text.isEmpty()) {
      return;
    }
    if (!stored.getBoolean(use, false)) {
      first.say(text, now);
      return;
    }
    if (first.isSilent()) {
      return;
    }
    String spoken = Words.get(context).apply(text);
    hands.post(() -> add(spoken, now));
  }

  /** The user goes on, so what is spoken now is over. What has not begun yet still comes. */
  void stop() {
    hands.post(
        () -> {
          if (voice != null && ready) {
            voice.stop();
          }
        });
  }

  void close() {
    hands.removeCallbacksAndMessages(null);
    hands.post(close);
    thread.quitSafely();
  }

  private void closeNow() {
    waiting.clear();
    hands.removeCallbacks(next);
    hands.removeCallbacks(close);
    if (voice != null) {
      Speaker.shut(voice);
      voice = null;
      ready = false;
    }
  }

  private void add(String text, boolean now) {
    hands.removeCallbacks(close);
    if (now) {
      waiting.clear();
      first.stop();
    }
    waiting.addLast(text);
    if (waiting.size() > MOST_WAITING) {
      waiting.removeFirst();
    }
    waited = 0;
    open();
    schedule(0);
  }

  private void schedule(long delay) {
    hands.removeCallbacks(next);
    hands.postDelayed(next, delay);
  }

  private void open() {
    String engine = stored.getString(ENGINE, "");
    if (voice != null && engine.equals(usedEngine)) {
      return;
    }
    if (voice != null) {
      Speaker.shut(voice);
    }
    ready = false;
    usedEngine = engine;
    TextToSpeech[] created = new TextToSpeech[1];
    created[0] = connect(context, engine, status -> hands.post(() -> onOpened(created[0], status)));
    voice = created[0];
  }

  static TextToSpeech connect(
      Context context, String engine, TextToSpeech.OnInitListener listener) {
    return engine.isEmpty()
        ? new TextToSpeech(context, listener)
        : new TextToSpeech(context, listener, engine);
  }

  private void onOpened(TextToSpeech opened, int status) {
    if (opened == null || opened != voice) {
      return;
    }
    if (status != TextToSpeech.SUCCESS) {
      Speaker.shut(voice);
      voice = null;
      // Better the wrong voice than none.
      for (String text : waiting) {
        first.say(text, false);
      }
      waiting.clear();
      return;
    }
    ready = true;
    schedule(0);
  }

  private void next() {
    if (waiting.isEmpty() || !ready) {
      return;
    }
    if (first.isSpeaking() && waited < LONGEST_WAIT_MS) {
      waited += WAIT_MS;
      schedule(WAIT_MS);
      return;
    }
    apply(voice, stored);
    while (!waiting.isEmpty()) {
      String text = waiting.removeFirst();
      // Only for tests, like in the first voice.
      if (Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
        Log.v("TalkAccessSpeech", "second voice: " + text);
      }
      if (!speak(voice, stored, text, TextToSpeech.QUEUE_ADD)) {
        first.say(text, false);
      }
    }
    hands.removeCallbacks(close);
    hands.postDelayed(close, CLOSE_AFTER_MS);
  }

  // ---------------------------------------------------------------- also used by the settings

  /** Gives the engine the voice, the speed and the pitch that the user chose. */
  static void apply(TextToSpeech speech, SharedPreferences stored) {
    speech.setAudioAttributes(Speaker.AUDIO);
    String name = stored.getString(VOICE, "");
    boolean found = false;
    if (!name.isEmpty()) {
      for (Voice voice : voices(speech)) {
        if (voice.getName().equals(name)) {
          found = speech.setVoice(voice) == TextToSpeech.SUCCESS;
        }
      }
    }
    if (!found) {
      speech.setLanguage(Locale.getDefault());
    }
    speech.setSpeechRate(stored.getInt(RATE, NORMAL) / 100f);
    speech.setPitch(stored.getInt(PITCH, NORMAL) / 100f);
  }

  /** Some engines answer null or throw here. */
  static Set<Voice> voices(TextToSpeech speech) {
    try {
      Set<Voice> voices = speech.getVoices();
      return voices == null ? Collections.<Voice>emptySet() : voices;
    } catch (RuntimeException e) {
      return Collections.emptySet();
    }
  }

  static boolean speak(TextToSpeech speech, SharedPreferences stored, String text, int queue) {
    Bundle options = new Bundle();
    options.putFloat(
        TextToSpeech.Engine.KEY_PARAM_VOLUME, stored.getInt(VOLUME, NORMAL) / 100f);
    int longest = TextToSpeech.getMaxSpeechInputLength() - 1;
    return speech.speak(
            text.length() > longest ? text.substring(0, longest) : text, queue, options, "second")
        == TextToSpeech.SUCCESS;
  }
}
