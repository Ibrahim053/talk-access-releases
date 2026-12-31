/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import com.talkaccess.ext.ExtensionManager;
import com.talkaccess.ext.ExtensionStore;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Listens to one sentence and does what it says. Used on the main thread only. */
final class Assistant {

  private static final long LIMIT_MS = 15_000;

  /** The reader must be quiet before the phone listens, or it hears the reader. */
  private static final long DICTATION_MS = 90_000;
  private static final long ANSWER_MS = 6000;
  private static final long QUIET_MS = 250;

  /** What to do as if it had been said. Only somebody with adb can write this setting. */
  private static final String TEST = "talk_access_test_say";

  // Written in the simple form that Menu.simple makes.
  private static final String[] OPEN = {"افتح ", "شغل ", "open ", "launch "};
  private static final String[] SEARCH = {"ابحث عن ", "بحث عن ", "search for ", "search "};
  private static final String[] TYPE = {"اكتب ", "type ", "write "};
  private static final String[] PRESS = {"اضغط علي ", "اضغط ", "press ", "tap ", "click "};
  private static final String[] FIND = {"روح علي ", "روح ل", "وين ", "find ", "go to "};
  private static final String[] TIME = {"الساعه", "الوقت", "البطاريه", "time", "battery"};

  private final ReaderService service;
  private final Speaker speaker;
  private final SecondVoice second;
  private final Engine engine;
  private final Handler main = new Handler(Looper.getMainLooper());
  private SpeechRecognizer recognizer;
  private boolean dictating;

  Assistant(ReaderService service, Speaker speaker, SecondVoice second, Engine engine) {
    this.service = service;
    this.speaker = speaker;
    this.second = second;
    this.engine = engine;
  }

  /** Writes what the user says into the text box, like the iPhone while a text is edited. */
  void dictate() {
    if (recognizer != null) {
      // The second time ends the sentence.
      recognizer.stopListening();
      return;
    }
    dictating = true;
    listenSoon();
  }

  void start() {
    dictating = false;
    listenSoon();
  }

  private void listenSoon() {
    if (recognizer != null) {
      close();
      return;
    }
    String test =
        android.provider.Settings.Global.getString(service.getContentResolver(), TEST);
    if (test != null && !test.isEmpty()) {
      obey(Collections.singletonList(test));
      return;
    }
    if (!isAllowed(service)) {
      say(service.getString(R.string.assistant_allow));
      return;
    }
    if (!SpeechRecognizer.isRecognitionAvailable(service)) {
      say(service.getString(R.string.assistant_missing));
      return;
    }
    speaker.stop();
    second.stop();
    main.removeCallbacks(listen);
    main.postDelayed(listen, QUIET_MS);
  }

  static boolean isAllowed(android.content.Context context) {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.M
        || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED;
  }

  void close() {
    main.removeCallbacksAndMessages(null);
    if (recognizer != null) {
      recognizer.destroy();
      recognizer = null;
    }
  }

  private final Runnable listen = this::listen;

  /** What was said until now still counts. */
  private void endListening() {
    if (recognizer != null) {
      recognizer.stopListening();
      main.postDelayed(
          () -> {
            close();
            say(service.getString(R.string.assistant_nothing));
          },
          ANSWER_MS);
    }
  }

  private void listen() {
    if (recognizer != null) {
      return;
    }
    recognizer = SpeechRecognizer.createSpeechRecognizer(service);
    recognizer.setRecognitionListener(new Listener());
    recognizer.startListening(
        new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, service.getPackageName()));
    main.postDelayed(this::endListening, dictating ? DICTATION_MS : LIMIT_MS);
  }

  private void say(String text) {
    second.say(SecondVoice.FOR_ASSISTANT, text, true);
  }

  private final class Listener implements RecognitionListener {
    @Override
    public void onReadyForSpeech(Bundle params) {}

    @Override
    public void onBeginningOfSpeech() {}

    @Override
    public void onRmsChanged(float level) {}

    @Override
    public void onBufferReceived(byte[] buffer) {}

    @Override
    public void onEndOfSpeech() {}

    @Override
    public void onPartialResults(Bundle results) {}

    @Override
    public void onEvent(int type, Bundle params) {}

    @Override
    public void onError(int error) {
      close();
      boolean quiet =
          error == SpeechRecognizer.ERROR_NO_MATCH
              || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
      say(
          quiet
              ? service.getString(R.string.assistant_nothing)
              : service.getString(R.string.assistant_error, error));
    }

    @Override
    public void onResults(Bundle results) {
      close();
      List<String> texts = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
      if (texts == null || texts.isEmpty()) {
        say(service.getString(R.string.assistant_nothing));
        return;
      }
      obey(texts);
    }
  }

  // ---------------------------------------------------------------- understanding

  /** The phone gives several sentences, the most likely one first. */
  private void obey(List<String> sentences) {
    if (dictating) {
      engine.type(sentences.get(0));
      return;
    }
    ExtensionManager extensions = ExtensionManager.get();
    // Commands of the user for whole sentences get only what was most likely said.
    if (extensions != null && extensions.runVoice(sentences.get(0), extensions.host().focus())) {
      return;
    }
    for (String sentence : sentences) {
      if (handle(sentence)) {
        return;
      }
    }
    say(service.getString(R.string.assistant_unknown, sentences.get(0)));
  }

  /** Does what the sentence says, without listening. Used by extensions. */
  boolean obey(String sentence) {
    return handle(sentence);
  }

  /** Returns false when nothing fits the sentence. */
  private boolean handle(String sentence) {
    String text = Menu.simple(sentence);
    ExtensionManager extensions = ExtensionManager.get();
    if (extensions != null && runExtension(extensions, text)) {
      return true;
    }
    String rest = after(text, OPEN);
    if (rest != null && openApp(rest)) {
      return true;
    }
    rest = after(text, SEARCH);
    if (rest != null) {
      Uri page = Uri.parse("https://www.google.com/search?q=" + Uri.encode(rest));
      return service.open(new Intent(Intent.ACTION_VIEW, page));
    }
    if (after(text, TYPE) != null) {
      // The words as they were heard, not the simple ones.
      String words = sentence.trim();
      engine.type(words.substring(words.indexOf(' ') + 1));
      return true;
    }
    rest = after(text, PRESS);
    if (rest != null) {
      find(rest, true);
      return true;
    }
    Gesture action = action(text);
    if (action != null) {
      return service.perform(action);
    }
    rest = after(text, FIND);
    if (rest != null) {
      find(rest, false);
      return true;
    }
    return openApp(text);
  }

  /** The names that the user gave come first. */
  private static boolean runExtension(ExtensionManager extensions, String text) {
    for (ExtensionStore.Kind kind :
        new ExtensionStore.Kind[] {
          ExtensionStore.Kind.COMMAND, ExtensionStore.Kind.PLUGIN, ExtensionStore.Kind.TOOL
        }) {
      for (String name : extensions.names(kind)) {
        if (Menu.simple(name).equals(text)) {
          return extensions.run(kind, name, extensions.host().focus());
        }
      }
    }
    return false;
  }

  private static String after(String text, String[] starts) {
    for (String start : starts) {
      if (text.startsWith(start) && text.length() > start.length()) {
        return text.substring(start.length()).trim();
      }
    }
    return null;
  }

  /** The action with this name, or with a name that has all of its words. */
  private Gesture action(String text) {
    Gesture[] all = Gesture.values();
    String[] names = service.getResources().getStringArray(R.array.action_names);
    Gesture close = null;
    for (int i = 0; i < all.length; i++) {
      if (!all[i].isSupported() || all[i] == Gesture.NOTHING || all[i] == Gesture.ASSISTANT) {
        continue;
      }
      String name = Menu.simple(names[i]);
      if (name.equals(text)) {
        return all[i];
      }
      if (close == null && text.indexOf(' ') > 0 && hasWords(name, text)) {
        close = all[i];
      }
    }
    for (String word : TIME) {
      if (close == null && text.contains(word)) {
        return Gesture.TIME;
      }
    }
    return close;
  }

  private static boolean hasWords(String name, String text) {
    for (String word : text.split("\\s+")) {
      if (!name.contains(word)) {
        return false;
      }
    }
    return true;
  }

  private boolean openApp(String wanted) {
    PackageManager manager = service.getPackageManager();
    ResolveInfo partial = null;
    for (ResolveInfo info :
        manager.queryIntentActivities(
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
      String label = Menu.simple(String.valueOf(info.loadLabel(manager)));
      if (label.equals(wanted)) {
        open(info);
        return true;
      }
      if (partial == null && wanted.length() > 2 && label.contains(wanted)) {
        partial = info;
      }
    }
    if (partial == null) {
      return false;
    }
    open(partial);
    return true;
  }

  /** The name comes first, because an app that is open already says nothing. */
  private void open(ResolveInfo app) {
    say(String.valueOf(app.loadLabel(service.getPackageManager())));
    service.openApp(app.activityInfo.packageName);
  }

  private void find(String wanted, boolean press) {
    engine.search(
        wanted,
        press,
        () -> main.post(() -> say(service.getString(R.string.assistant_not_here, wanted))));
  }
}
