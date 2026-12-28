/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.os.SystemClock;
import android.util.Log;

/** Measures how long the user waits after a gesture. */
final class Stopwatch {

  private static final int KEPT = 50;

  private static final int[] text = new int[KEPT];
  private static final int[] voice = new int[KEPT];
  private static int textCount;
  private static int voiceCount;
  private static long start;
  private static boolean waitsForText;
  private static boolean waitsForVoice;

  private Stopwatch() {}

  static synchronized void gesture() {
    start = SystemClock.uptimeMillis();
    waitsForText = true;
    waitsForVoice = false;
  }

  static synchronized void textReady() {
    if (waitsForText) {
      waitsForText = false;
      waitsForVoice = true;
      int time = (int) (SystemClock.uptimeMillis() - start);
      text[textCount++ % KEPT] = time;
      Log.i("TalkAccessSpeed", "text " + time);
    }
  }

  static synchronized void voiceStarted() {
    if (waitsForVoice) {
      waitsForVoice = false;
      int time = (int) (SystemClock.uptimeMillis() - start);
      voice[voiceCount++ % KEPT] = time;
      Log.i("TalkAccessSpeed", "voice " + time);
    }
  }

  /** The usual time until the text, the usual time until the voice, and the number of times. */
  static synchronized int[] results() {
    return new int[] {median(text, textCount), median(voice, voiceCount), textCount};
  }

  private static int median(int[] times, int count) {
    int[] sorted = java.util.Arrays.copyOf(times, Math.min(count, KEPT));
    java.util.Arrays.sort(sorted);
    return sorted.length == 0 ? 0 : sorted[sorted.length / 2];
  }
}
