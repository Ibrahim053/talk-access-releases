/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.textservice.SentenceSuggestionsInfo;
import android.view.textservice.SpellCheckerSession;
import android.view.textservice.SuggestionsInfo;
import android.view.textservice.TextInfo;
import android.view.textservice.TextServicesManager;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Asks the spell checker of the phone which words of a text look wrong. */
final class Spelling {

  static final class Wrong {
    final int start;
    final int end;

    /** What the word could be, or an empty text. */
    final String better;

    private Wrong(int start, int end, String better) {
      this.start = start;
      this.end = end;
      this.better = better;
    }
  }

  private static final long WAIT_MS = 1500;

  private Spelling() {}

  /** Returns null when the phone has no spell checker. Not for the main thread. */
  static List<Wrong> find(Context context, String text) {
    CountDownLatch done = new CountDownLatch(1);
    List<Wrong> found = new ArrayList<>();
    SpellCheckerSession[] session = new SpellCheckerSession[1];
    Handler main = new Handler(Looper.getMainLooper());
    main.post(
        () -> {
          TextServicesManager texts = context.getSystemService(TextServicesManager.class);
          session[0] =
              texts == null ? null : texts.newSpellCheckerSession(null, null, new Answer(found, done), true);
          if (session[0] == null) {
            done.countDown();
          } else {
            session[0].getSentenceSuggestions(new TextInfo[] {new TextInfo(text)}, 3);
          }
        });
    try {
      boolean came = done.await(WAIT_MS, TimeUnit.MILLISECONDS);
      if (session[0] == null || !came) {
        return null;
      }
      synchronized (found) {
        return new ArrayList<>(found);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } finally {
      main.post(
          () -> {
            if (session[0] != null) {
              session[0].close();
            }
          });
    }
  }

  private static final class Answer implements SpellCheckerSession.SpellCheckerSessionListener {
    private final List<Wrong> found;
    private final CountDownLatch done;

    private Answer(List<Wrong> found, CountDownLatch done) {
      this.found = found;
      this.done = done;
    }

    @Override
    public void onGetSuggestions(SuggestionsInfo[] results) {}

    @Override
    public void onGetSentenceSuggestions(SentenceSuggestionsInfo[] results) {
      synchronized (found) {
        for (SentenceSuggestionsInfo result : results == null ? new SentenceSuggestionsInfo[0] : results) {
          for (int i = 0; result != null && i < result.getSuggestionsCount(); i++) {
            SuggestionsInfo word = result.getSuggestionsInfoAt(i);
            if (word != null && (word.getSuggestionsAttributes()
                & SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0) {
              int start = result.getOffsetAt(i);
              found.add(
                  new Wrong(
                      start,
                      start + result.getLengthAt(i),
                      word.getSuggestionsCount() > 0 ? word.getSuggestionAt(0) : ""));
            }
          }
        }
      }
      done.countDown();
    }
  }
}
