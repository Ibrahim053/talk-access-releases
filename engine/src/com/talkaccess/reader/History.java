/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * The last notifications, to hear one again. They can be private, so they are never written to the
 * storage of the phone.
 */
final class History {

  private static final int MOST = 50;

  private final Deque<String> texts = new ArrayDeque<>();

  synchronized void add(String text) {
    texts.remove(text);
    texts.addFirst(text);
    if (texts.size() > MOST) {
      texts.removeLast();
    }
  }

  /** The newest one first. */
  synchronized List<String> all() {
    return new ArrayList<>(texts);
  }

  synchronized void clear() {
    texts.clear();
  }
}
