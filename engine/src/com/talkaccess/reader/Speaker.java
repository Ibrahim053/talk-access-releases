/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

/** The voice and the short sounds. */
final class Speaker {

  static final AudioAttributes AUDIO =
      new AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
          .build();
  private static final long RETRY_MS = 2000;

  /** Music gets its volume back only after a pause, not between two items. */
  private static final long QUIET_MS = 900;

  private final Context context;
  private final Settings settings;
  private final Words words;
  private final Handler main = new Handler(Looper.getMainLooper());

  /** Marks the texts that wait for the thread of the voice. */
  private static final Object SPEECH = new Object();

  private final HandlerThread thread =
      new HandlerThread("voice", Process.THREAD_PRIORITY_URGENT_AUDIO);
  private final Handler hands;
  private final Bundle options = new Bundle();
  private final SoundPool pool;
  final int focusSound;
  final int clickSound;
  final int edgeSound;
  final int scrollSound;
  final int windowSound;

  private TextToSpeech voice;
  private String voiceName;
  private boolean ready;
  private volatile boolean closed;
  private boolean silent;
  private int usedRate;
  private String waiting;
  private String waitingId;
  private int number;

  /** The number of the last text while it is spoken, or null. */
  private String speaking;
  private String last = "";

  /** Runs after the text that asked for it was spoken to its end. */
  private Runnable afterLast;

  private String afterId;

  private final AudioManager audio;
  private final AudioManager.OnAudioFocusChangeListener nothing = change -> {};
  private final Runnable lower = this::lowerOthers;
  private final Runnable restore = this::restoreOthers;
  private volatile boolean lowered;

  Speaker(Context context) {
    this.context = context;
    settings = Settings.get(context);
    words = Words.get(context);
    audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    thread.start();
    hands = new Handler(thread.getLooper());
    pool = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AUDIO).build();
    focusSound = pool.load(context, R.raw.focus, 1);
    clickSound = pool.load(context, R.raw.click, 1);
    edgeSound = pool.load(context, R.raw.edge, 1);
    scrollSound = pool.load(context, R.raw.scroll, 1);
    windowSound = pool.load(context, R.raw.window, 1);
    connect();
  }

  /** Also used after the first unlock, because most voices cannot speak before it. */
  void connect() {
    hands.post(this::connectNow);
  }

  // ---------------------------------------------------------------- on the thread of the voice

  // A voice can take seconds to answer while it loads. Then only this thread waits.

  private void connectNow() {
    if (closed) {
      return;
    }
    if (voice != null) {
      shut(voice);
    }
    ready = false;
    voiceName = settings.voice;
    TextToSpeech[] created = new TextToSpeech[1];
    TextToSpeech.OnInitListener listener =
        status -> hands.post(() -> onVoiceReady(created[0], status));
    created[0] =
        voiceName.isEmpty()
            ? new TextToSpeech(context, listener)
            : new TextToSpeech(context, listener, voiceName);
    voice = created[0];
  }

  private void onVoiceReady(TextToSpeech connected, int status) {
    if (closed || connected != voice) {
      return;
    }
    if (status != TextToSpeech.SUCCESS) {
      hands.postDelayed(this::connectNow, RETRY_MS);
      return;
    }
    voice.setAudioAttributes(AUDIO);
    voice.setOnUtteranceProgressListener(
        new UtteranceProgressListener() {
          @Override
          public void onStart(String id) {
            Stopwatch.voiceStarted();
          }

          @Override
          public void onDone(String id) {
            finished(id);
          }

          @Override
          @SuppressWarnings("deprecation")
          public void onError(String id) {
            finished(id);
          }
        });
    usedRate = 0;
    ready = true;
    if (waiting != null) {
      String text = waiting;
      waiting = null;
      speakNow(text, true, waitingId);
    }
  }

  private void speakNow(String text, boolean now, String id) {
    if (closed) {
      return;
    }
    if (!ready) {
      waiting = waiting == null || now ? text : waiting + ". " + text;
      waitingId = id;
      return;
    }
    if (!voiceName.equals(settings.voice)) {
      waiting = text;
      waitingId = id;
      connectNow();
      return;
    }
    if (usedRate != settings.rate) {
      usedRate = settings.rate;
      voice.setSpeechRate(usedRate / 100f);
    }
    int longest = TextToSpeech.getMaxSpeechInputLength() - 1;
    String part = text.length() > longest ? text.substring(0, longest) : text;
    int mode = now ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
    if (voice.speak(part, mode, options, id) != TextToSpeech.SUCCESS) {
      // The voice was updated or closed by Android.
      waiting = part;
      waitingId = id;
      connectNow();
    }
  }

  private void stopNow() {
    waiting = null;
    if (ready) {
      voice.stop();
    }
  }

  // ---------------------------------------------------------------- the music of other apps

  // Both run on the main thread, so that the speech does not wait for them.

  @SuppressWarnings("deprecation")
  private void lowerOthers() {
    if (!lowered && settings.lowerOthers && audio.isMusicActive()) {
      lowered =
          audio.requestAudioFocus(
                  nothing,
                  AudioManager.STREAM_MUSIC,
                  AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
              == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }
  }

  @SuppressWarnings("deprecation")
  private void restoreOthers() {
    if (lowered) {
      lowered = false;
      audio.abandonAudioFocus(nothing);
    }
  }

  private void restoreLater() {
    if (lowered) {
      main.removeCallbacks(restore);
      main.postDelayed(restore, QUIET_MS);
    }
  }

  private void finished(String id) {
    Runnable task = null;
    synchronized (this) {
      if (id != null && id.equals(speaking)) {
        speaking = null;
        restoreLater();
      }
      if (id != null && id.equals(afterId)) {
        task = afterLast;
        afterLast = null;
        afterId = null;
      }
    }
    if (task != null) {
      task.run();
    }
  }

  void say(String text, boolean now) {
    say(text, now, null);
  }

  /**
   * Speaks the text.
   *
   * @param now stops what is spoken. Otherwise the text waits for its turn.
   */
  synchronized void say(String text, boolean now, Runnable after) {
    if (text == null || text.isEmpty() || closed) {
      return;
    }
    if (now) {
      Stopwatch.textReady();
      afterLast = null;
      afterId = null;
    }
    last = text;
    speak(words.apply(text), now, after);
  }

  /** Only gives the text to the thread of the voice, so nobody waits here. */
  private void speak(String text, boolean now, Runnable after) {
    // Only for tests: what the user hears does not belong in the log of the phone.
    if (Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
      Log.v("TalkAccessSpeech", text);
    }
    if (text.isEmpty()) {
      // The dictionary makes this word silent. Reading on must not end here.
      if (now) {
        speaking = null;
        hands.removeCallbacksAndMessages(SPEECH);
        hands.post(this::stopNow);
      }
      if (after != null) {
        main.post(after);
      }
      return;
    }
    if (silent) {
      return;
    }
    String id = String.valueOf(++number);
    speaking = id;
    if (settings.lowerOthers) {
      main.removeCallbacks(restore);
      main.post(lower);
    }
    if (after != null) {
      afterLast = after;
      afterId = id;
    }
    if (now) {
      // What has not reached the voice yet is old already.
      hands.removeCallbacksAndMessages(SPEECH);
    }
    hands.postAtTime(() -> speakNow(text, now, id), SPEECH, SystemClock.uptimeMillis());
  }

  synchronized void stop() {
    afterLast = null;
    afterId = null;
    if (speaking != null) {
      speaking = null;
      hands.removeCallbacksAndMessages(SPEECH);
      hands.post(this::stopNow);
    }
    restoreLater();
  }

  /** Turns the speech off or on again. Returns true when it is on. */
  synchronized boolean toggleSilent() {
    silent = !silent;
    return !silent;
  }

  synchronized boolean isSilent() {
    return silent;
  }

  synchronized boolean isSpeaking() {
    return speaking != null;
  }

  /** Speaks also while the speech is off. */
  synchronized void sayAlways(String text) {
    boolean before = silent;
    silent = false;
    say(text, true);
    silent = before;
  }

  synchronized String last() {
    return last;
  }

  void play(int sound) {
    if (settings.sounds) {
      pool.play(sound, 0.7f, 0.7f, 1, 0, 1);
    }
  }

  /** Android 11 throws when the voice has lost its connection already. */
  static void shut(TextToSpeech voice) {
    if (voice == null) {
      return;
    }
    try {
      voice.shutdown();
    } catch (IllegalArgumentException e) {
      // It is closed, and that is what was wanted.
    }
  }

  synchronized void close() {
    closed = true;
    main.removeCallbacksAndMessages(null);
    restoreOthers();
    hands.removeCallbacksAndMessages(null);
    hands.post(() -> shut(voice));
    thread.quitSafely();
    // The last sound may still play.
    pool.release();
  }
}
