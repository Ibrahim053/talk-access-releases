/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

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
  private final Sounds effects;

  /** What the last text cost: when it was given to the voice. */
  private volatile long given;

  private TextToSpeech voice;
  private String voiceName;
  private boolean ready;
  private volatile boolean closed;
  private boolean silent;
  private int usedRate;
  private int usedPitch = 100;
  private String waiting;
  private String waitingId;
  private int number;

  /** The number of the last text while it is spoken, or null. */
  private volatile String speaking;

  /** Shows what is spoken, or null. */
  volatile Captions captions;

  private String last = "";

  /** The texts that the voice has got and not ended yet, and how far it has come in the first. */
  private final Map<String, String> open = new LinkedHashMap<>();

  private int heardTo;
  private int lastPart;
  private long startedAt;

  /** Letters in a second at the usual speed, for voices that do not tell where they are. */
  private float pace = 14;

  private boolean tellsPlace;

  /** What was not spoken any more when the speech was stopped, or an empty text. */
  private String rest = "";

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
    effects = new Sounds(context);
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
    usedScript = 0;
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
            onSpoken(id, 0, false);
            measure("starts", id);
          }

          @Override
          public void onBeginSynthesis(String id, int rate, int format, int channels) {
            measure("answers", id);
          }

          @Override
          public void onRangeStart(String id, int start, int end, int frame) {
            onSpoken(id, start, true);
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
    usedPitch = 100;
    usedScript = 0;
    ready = true;
    if (waiting != null) {
      String text = waiting;
      waiting = null;
      speakNow(text, true, waitingId);
    }
  }

  /** Only for tests: which part of the waiting is the voice itself. */
  private void measure(String what, String id) {
    if (id != null && id.equals(speaking) && Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
      Log.i("TalkAccessSpeed", "tts " + what + " " + (SystemClock.uptimeMillis() - given));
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
    // Without the choice of languages, the voice gets its own language back.
    boolean ownLanguage = usedScript != 0 && !settings.byScript;
    if (ownLanguage || !voiceName.equals(settings.voice)) {
      waiting = text;
      waitingId = id;
      connectNow();
      return;
    }
    if (usedRate != settings.rate) {
      usedRate = settings.rate;
      voice.setSpeechRate(usedRate / 100f);
    }
    if (usedPitch != settings.pitch) {
      usedPitch = settings.pitch;
      voice.setPitch(usedPitch / 100f);
    }
    given = SystemClock.uptimeMillis();
    int mode = now ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
    lastPart = 0;
    boolean done = true;
    for (int from = 0; done && from < text.length(); mode = TextToSpeech.QUEUE_ADD) {
      // Android refuses a very long text, so it is given in parts.
      int to = endOfPart(text, from);
      String part = text.substring(from, to);
      boolean last = to == text.length();
      if (last) {
        lastPart = from;
      }
      done =
          settings.byScript
              ? speakByScript(part, from, mode, id, last)
              : voice.speak(part, mode, options, last ? id : id + "/" + from)
                  == TextToSpeech.SUCCESS;
      from = to;
    }
    if (done) {
      return;
    }
    if (id.equals(refused)) {
      // A voice that has just been connected refuses this text too. The next one may work.
      finished(id);
      return;
    }
    refused = id;
    waiting = text;
    waitingId = id;
    connectNow();
  }

  /** The last text that the voice has not taken. */
  private String refused;

  private static int endOfPart(String text, int from) {
    int longest = from + TextToSpeech.getMaxSpeechInputLength() - 1;
    if (longest >= text.length()) {
      return text.length();
    }
    for (int i = longest; i > from + 1000; i--) {
      if (Character.isWhitespace(text.charAt(i - 1))) {
        return i;
      }
    }
    return Character.isLowSurrogate(text.charAt(longest)) ? longest - 1 : longest;
  }

  /** Arabic and Latin letters each get their language, if the voice has it. */
  private boolean speakByScript(
      String text, int from, int mode, String id, boolean isLast) {
    int start = 0;
    int now = 0;
    int first = mode;
    for (int i = 0; i <= text.length(); i++) {
      int script = i == text.length() ? 0 : script(text.charAt(i));
      if (i < text.length() && (script == 0 || script == now || now == 0)) {
        now = script == 0 ? now : script;
        continue;
      }
      boolean last = isLast && i == text.length();
      if (last) {
        lastPart = from + start;
      }
      // A space or a mark before the other script belongs to the part that ends.
      if (now != 0 && now != usedScript) {
        usedScript = now;
        voice.setLanguage(new Locale(now == ARABIC ? "ar" : "en"));
      }
      if (voice.speak(text.substring(start, i), first, options, last ? id : id + "/" + (from + start))
          != TextToSpeech.SUCCESS) {
        return false;
      }
      first = TextToSpeech.QUEUE_ADD;
      start = i;
      now = script;
    }
    return true;
  }

  private static final int ARABIC = 1;
  private static final int LATIN = 2;

  private int usedScript;

  /** 0 for what is in all languages, like digits. */
  private static int script(char c) {
    if (c >= '\u0600' && c <= '\u06FF' || c >= '\u0750' && c <= '\u077F'
        || c >= '\uFB50' && c <= '\uFEFC') {
      return ARABIC;
    }
    return Character.isLetter(c) && c < '\u0250' ? LATIN : 0;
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

  /** The voice has come to this place of a text. Long texts have several parts. */
  private synchronized void onSpoken(String id, int place, boolean told) {
    if (id == null) {
      return;
    }
    int mark = id.indexOf('/');
    String text = mark < 0 ? id : id.substring(0, mark);
    if (!open.containsKey(text)) {
      return;
    }
    heardTo = place + (mark < 0 ? lastPart : Integer.parseInt(id.substring(mark + 1)));
    tellsPlace |= told;
    startedAt = SystemClock.uptimeMillis();
  }

  /** Keeps what the user has not heard yet. */
  private void keepRest() {
    StringBuilder all = new StringBuilder();
    boolean first = true;
    for (String text : open.values()) {
      int from = 0;
      if (first) {
        from = heardTo;
        if (!tellsPlace && startedAt > 0) {
          float seconds = (SystemClock.uptimeMillis() - startedAt) / 1000f;
          from += Math.round(seconds * pace * settings.rate / 100f);
        }
        from = Math.max(0, Math.min(from, text.length()));
        // The word that was cut comes again as a whole.
        while (from > 0 && from < text.length() && !Character.isWhitespace(text.charAt(from - 1))) {
          from--;
        }
        first = false;
      }
      all.append(all.length() > 0 ? " " : "").append(text.substring(from).trim());
    }
    rest = all.toString().trim();
    open.clear();
  }

  /** Goes on where the speech was stopped. Returns false when there is nothing left. */
  synchronized boolean goOn(Runnable after) {
    if (rest.isEmpty() || closed) {
      return false;
    }
    speak(rest, true, after);
    return true;
  }

  private void finished(String id) {
    Runnable task = null;
    synchronized (this) {
      String text = id == null ? null : open.remove(id);
      if (text != null) {
        long time = SystemClock.uptimeMillis() - startedAt;
        if (!tellsPlace && heardTo == 0 && text.length() > 20 && time > 500) {
          pace = Math.max(6, Math.min(40, text.length() * 100000f / time / settings.rate));
        }
        heardTo = 0;
        startedAt = 0;
      }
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
    if (text == null || text.isEmpty() || closed || off) {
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
    Captions shown = captions;
    if (shown != null) {
      shown.show(text);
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
    rest = "";
    if (now) {
      open.clear();
      heardTo = 0;
      startedAt = 0;
    }
    open.put(id, text);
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
      keepRest();
      hands.removeCallbacksAndMessages(SPEECH);
      hands.post(this::stopNow);
    }
    restoreLater();
  }

  /** The whole reader rests: no speech and no sounds, whatever happens. */
  private volatile boolean off;

  void setOff(boolean off) {
    this.off = off;
    if (off) {
      stop();
    }
  }

  /** Turns the speech off or on again. Returns true when it is on. */
  synchronized boolean toggleSilent() {
    silent = !silent;
    return !silent;
  }

  synchronized boolean isSilent() {
    return silent || off;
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
    if (off) {
      return;
    }
    if (Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
      Log.v("TalkAccessSound", Sounds.NAMES[sound]);
    }
    if (settings.sounds) {
      effects.play(sound);
    }
    if (settings.vibrate) {
      hands.post(() -> shake(sound));
    }
  }

  /** Light ticks, like on the iPhone. */
  private void shake(int sound) {
    Vibrator vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    if (vibrator == null) {
      return;
    }
    boolean strong = sound == Sounds.EDGE || sound == Sounds.HOLD || sound == Sounds.ERROR;
    int tick = VibrationEffect.Composition.PRIMITIVE_TICK;
    if (vibrator.areAllPrimitivesSupported(tick)) {
      VibrationEffect.Composition light =
          VibrationEffect.startComposition().addPrimitive(tick, strong ? 0.6f : 0.3f);
      if (sound == Sounds.EDGE) {
        light.addPrimitive(tick, 0.6f, 60);
      }
      vibrator.vibrate(light.compose());
    } else if (vibrator.hasAmplitudeControl()) {
      vibrator.vibrate(VibrationEffect.createOneShot(strong ? 12 : 7, strong ? 90 : 45));
    } else {
      vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK));
    }
  }

  /** After the user has chosen other sounds. */
  void usePack() {
    hands.post(effects::usePack);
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
    effects.close();
  }
}
