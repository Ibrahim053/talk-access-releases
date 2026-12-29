/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Measures how long each voice of the phone needs until it starts to speak. */
final class VoiceTest {

  interface Listener {
    /** @param times milliseconds for each voice, or -1 when it did not answer. */
    void onResults(int[] times);
  }

  private static final int ROUNDS = 5;
  private static final long CONNECT_MS = 8000;
  private static final long ROUND_MS = 4000;

  private final Context context;
  private final List<String> names;
  private final String text;
  private final Listener listener;
  private final Handler main = new Handler(Looper.getMainLooper());

  /** A voice can take seconds to answer, and the reader must not wait for it. */
  private final HandlerThread thread = new HandlerThread("voicetest");

  private final Handler hands;
  private final Bundle quiet = new Bundle();
  private final int[] times;
  private final int[] rounds = new int[ROUNDS];

  private volatile boolean cancelled;
  private TextToSpeech voice;
  private int index = -1;
  private int round;
  private long asked;

  /** Changes with each question, so that a late answer of an older one is ignored. */
  private int question;

  private final Runnable tooLate = () -> finish(-1);

  /** A voice that cannot speak this language does not count. Null for any. */
  private Locale language;

  void setLanguage(Locale language) {
    this.language = language;
  }

  VoiceTest(Context context, List<String> names, String text, Listener listener) {
    this.context = context.getApplicationContext();
    this.names = names;
    this.text = text;
    this.listener = listener;
    times = new int[names.size()];
    thread.start();
    hands = new Handler(thread.getLooper());
    // The reader speaks at the same time, so the test itself makes no sound.
    quiet.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0f);
  }

  void start() {
    hands.post(this::nextVoice);
  }

  void cancel() {
    cancelled = true;
    hands.post(
        () -> {
          stop();
          thread.quitSafely();
        });
  }

  private void stop() {
    question++;
    hands.removeCallbacksAndMessages(null);
    if (voice != null) {
      Speaker.shut(voice);
      voice = null;
    }
  }

  private void nextVoice() {
    index++;
    round = 0;
    if (index >= names.size()) {
      thread.quitSafely();
      main.post(
          () -> {
            if (!cancelled) {
              listener.onResults(times);
            }
          });
      return;
    }
    int now = ++question;
    hands.postDelayed(tooLate, CONNECT_MS);
    TextToSpeech.OnInitListener ready =
        status ->
            hands.post(
                () -> {
                  if (now == question) {
                    if (status == TextToSpeech.SUCCESS && speaks()) {
                      listen();
                      ask();
                    } else {
                      finish(-1);
                    }
                  }
                });
    String name = names.get(index);
    voice =
        name.isEmpty()
            ? new TextToSpeech(context, ready)
            : new TextToSpeech(context, ready, name);
  }

  private boolean speaks() {
    if (language == null) {
      return true;
    }
    try {
      return voice.isLanguageAvailable(language) >= TextToSpeech.LANG_AVAILABLE;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private void listen() {
    voice.setOnUtteranceProgressListener(
        new UtteranceProgressListener() {
          @Override
          public void onStart(String id) {
            long now = SystemClock.uptimeMillis();
            hands.post(() -> started(id, now));
          }

          @Override
          public void onDone(String id) {}

          @Override
          @SuppressWarnings("deprecation")
          public void onError(String id) {
            hands.post(
                () -> {
                  if (id != null && id.equals(String.valueOf(question))) {
                    finish(-1);
                  }
                });
          }
        });
  }

  private void ask() {
    int now = ++question;
    hands.removeCallbacks(tooLate);
    hands.postDelayed(tooLate, ROUND_MS);
    // Another beginning each time, because a voice may keep the last texts ready.
    asked = SystemClock.uptimeMillis();
    if (voice.speak(now + " " + text, TextToSpeech.QUEUE_FLUSH, quiet, String.valueOf(now))
        != TextToSpeech.SUCCESS) {
      finish(-1);
    }
  }

  private void started(String id, long when) {
    if (!String.valueOf(question).equals(id)) {
      return;
    }
    rounds[round++] = (int) (when - asked);
    if (round < ROUNDS) {
      question++;
      hands.removeCallbacks(tooLate);
      hands.postDelayed(this::ask, 150);
      return;
    }
    // The first one is slow because the voice loads, so the middle one counts.
    Arrays.sort(rounds);
    finish(rounds[ROUNDS / 2]);
  }

  private void finish(int time) {
    times[index] = time;
    stop();
    nextVoice();
  }
}
