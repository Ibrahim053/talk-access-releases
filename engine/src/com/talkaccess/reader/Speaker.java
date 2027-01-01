/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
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
import java.util.ArrayDeque;
import java.util.HashMap;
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
            int size = format == AudioFormat.ENCODING_PCM_8BIT ? 1
                : format == AudioFormat.ENCODING_PCM_FLOAT ? 4 : 2;
            onSound(id, 0, rate * size * Math.max(1, channels));
          }

          @Override
          public void onAudioAvailable(String id, byte[] audio) {
            onSound(id, audio.length, 0);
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
              : speakPart(part, mode, last ? id : id + "/" + from);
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

  private boolean speakPart(String part, int mode, String id) {
    synchronized (this) {
      if (mode == TextToSpeech.QUEUE_FLUSH) {
        parts.clear();
      }
      parts.put(id, new long[] {part.length(), 0, 0});
    }
    return voice.speak(part, mode, options, id) == TextToSpeech.SUCCESS;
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
      if (!speakPart(text.substring(start, i), first, last ? id : id + "/" + (from + start))) {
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
    spokenPart = id;
    places.add(new long[] {heardTo, SystemClock.uptimeMillis()});
    if (places.size() > 12) {
      places.removeFirst();
    }
    tellsPlace |= told;
    startedAt = SystemClock.uptimeMillis();
  }

  /** For each part of a text: its letters, its bytes of sound, and the bytes of a second. */
  private final Map<String, long[]> parts = new HashMap<>();

  private String spokenPart = "";

  /** The places that the voice has told, and when. The sound comes a moment later. */
  private final ArrayDeque<long[]> places = new ArrayDeque<>();

  private static final long SOUND_LAG_MS = 150;

  private synchronized void onSound(String id, int bytes, int rate) {
    if (id == null || tellsPlace) {
      return;
    }
    long[] part = parts.get(id);
    if (part != null) {
      part[1] += bytes;
      part[2] = rate > 0 ? rate : part[2];
    }
  }

  /** Where the voice is in the text, as far as the user has heard it. */
  private int heard() {
    long now = SystemClock.uptimeMillis();
    if (tellsPlace) {
      int place = heardTo;
      for (long[] told : places) {
        if (told[1] <= now - SOUND_LAG_MS) {
          place = (int) told[0];
        } else {
          // What was told only now was not heard yet.
          place = places.peekFirst() == told ? (int) told[0] : place;
          break;
        }
      }
      return place;
    }
    if (startedAt == 0) {
      return heardTo;
    }
    long spoken = Math.max(0, now - startedAt - SOUND_LAG_MS);
    long[] part = parts.get(spokenPart);
    if (part != null && part[2] > 0 && part[1] > 0) {
      // The voice makes the sound much faster than it is heard, so its length is known.
      long all = Math.max(1, part[1] * 1000 / part[2]);
      if (all > spoken) {
        return heardTo + (int) (part[0] * spoken / all);
      }
    }
    return heardTo + Math.round(spoken / 1000f * pace * settings.rate / 100f);
  }

  /** Keeps what the user has not heard yet. */
  private void keepRest() {
    StringBuilder all = new StringBuilder();
    boolean first = true;
    for (String text : open.values()) {
      int from = 0;
      if (first) {
        from = Math.max(0, Math.min(heard(), text.length()));
        // Some voices count the space to the word after it.
        while (from > 0 && from < text.length() && Character.isWhitespace(text.charAt(from))) {
          from++;
        }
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
      parts.remove(id);
      String text = id == null ? null : open.remove(id);
      if (text != null) {
        long time = SystemClock.uptimeMillis() - startedAt;
        if (!tellsPlace && heardTo == 0 && text.length() > 20 && time > 500) {
          pace = Math.max(6, Math.min(40, text.length() * 100000f / time / settings.rate));
        }
        heardTo = 0;
        startedAt = 0;
        places.clear();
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
      places.clear();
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
    VibrationEffect effect;
    if (vibrator.areAllPrimitivesSupported(tick)) {
      VibrationEffect.Composition light =
          VibrationEffect.startComposition().addPrimitive(tick, strong ? 1f : 0.6f);
      if (sound == Sounds.EDGE) {
        light.addPrimitive(tick, 1f, 60);
      }
      effect = light.compose();
    } else if (vibrator.hasAmplitudeControl()) {
      effect = VibrationEffect.createOneShot(strong ? 20 : 12, strong ? 160 : 90);
    } else {
      effect = VibrationEffect.createOneShot(strong ? 30 : 18, VibrationEffect.DEFAULT_AMPLITUDE);
    }
    // Since Android 12 the vibration of an app without a window counts only for accessibility.
    vibrator.vibrate(effect, AUDIO);
    if (Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
      Log.v("TalkAccessVibration", Sounds.NAMES[sound]);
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
