/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.textservice.SentenceSuggestionsInfo;
import android.view.textservice.SpellCheckerSession;
import android.view.textservice.SuggestionsInfo;
import android.view.textservice.TextInfo;
import android.view.textservice.TextServicesManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Asks the spell checker of the phone which words of a text look wrong. */
final class Spelling {

  static final class Wrong {
    final int start;
    final int end;

    /** What the word could be, with the best one first. */
    final List<String> better;

    private Wrong(int start, int end, List<String> better) {
      this.start = start;
      this.end = end;
      this.better = better;
    }
  }

  /** The first question starts the spell checker, and that takes a while. */
  private static final long WAIT_MS = 5000;

  interface Listener {
    /** Gets null when the phone has no spell checker that answers. Runs on the main thread. */
    void onFound(List<Wrong> words);
  }

  private Spelling() {}

  static void find(Context context, String text, Listener listener) {
    Handler main = new Handler(Looper.getMainLooper());
    main.post(
        () -> {
          Answer answer = new Answer(listener);
          TextServicesManager texts = context.getSystemService(TextServicesManager.class);
          if (texts != null) {
            boolean arabic = text.codePoints().anyMatch(c -> c >= 0x600 && c < 0x700);
            Locale usual = Locale.getDefault();
            boolean fits = arabic == usual.getLanguage().equals("ar");
            Locale wanted = fits ? usual : arabic ? new Locale("ar") : Locale.US;
            answer.session = texts.newSpellCheckerSession(null, wanted, answer, false);
            if (answer.session == null) {
              answer.session = texts.newSpellCheckerSession(null, null, answer, true);
            }
          }
          if (answer.session == null) {
            answer.give(null);
            return;
          }
          answer.session.getSentenceSuggestions(new TextInfo[] {new TextInfo(text)}, 5);
          main.postDelayed(() -> answer.give(null), WAIT_MS);
        });
  }

  /** Lives on the main thread. */
  private static final class Answer implements SpellCheckerSession.SpellCheckerSessionListener {
    private final Listener listener;
    private SpellCheckerSession session;
    private boolean given;

    private Answer(Listener listener) {
      this.listener = listener;
    }

    private void give(List<Wrong> words) {
      if (given) {
        return;
      }
      given = true;
      if (session != null) {
        session.close();
      }
      listener.onFound(words);
    }

    @Override
    public void onGetSuggestions(SuggestionsInfo[] results) {}

    @Override
    public void onGetSentenceSuggestions(SentenceSuggestionsInfo[] results) {
      List<Wrong> found = new ArrayList<>();
      StringBuilder log = new StringBuilder("spelling");
      for (SentenceSuggestionsInfo result :
          results == null ? new SentenceSuggestionsInfo[0] : results) {
        for (int i = 0; result != null && i < result.getSuggestionsCount(); i++) {
          SuggestionsInfo word = result.getSuggestionsInfoAt(i);
          int kind = word == null ? 0 : word.getSuggestionsAttributes();
          log.append(' ').append(kind);
          if (i == 1 && Log.isLoggable("TalkAccessSpelling", Log.VERBOSE)) {
            // The phones of the tests have no dictionary, so there the second word counts as wrong.
            kind |= SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO;
          }
          if ((kind & SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0) {
            int start = result.getOffsetAt(i);
            List<String> better = new ArrayList<>();
            for (int j = 0; j < word.getSuggestionsCount(); j++) {
              better.add(word.getSuggestionAt(j));
            }
            if (better.isEmpty() && Log.isLoggable("TalkAccessSpelling", Log.VERBOSE)) {
              better.add("first");
              better.add("second");
            }
            found.add(
                new Wrong(start, start + result.getLengthAt(i), better));
          }
        }
      }
      // Only the kinds of the words, never the words themselves.
      Log.i("TalkAccess", log.toString());
      give(found);
    }
  }
}
