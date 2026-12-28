/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import com.talkaccess.ext.ReaderHost;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** What the reader does for extensions and commands. */
public final class Extensions implements ReaderHost {

  private static final long LONGEST_WAIT_MS = 1500;

  private final ReaderService service;
  private final Speaker speaker;
  private final Engine engine;
  private final Clips clips;
  private final TextReader textReader;

  Extensions(
      ReaderService service, Speaker speaker, Engine engine, TextReader textReader) {
    this.textReader = textReader;
    this.service = service;
    this.speaker = speaker;
    this.engine = engine;
    clips = Clips.get(service);
  }

  /** An extension got another name, or null when it was deleted. */
  public static void renamed(Context context, String value, String newValue) {
    Schemes.get(context)
        .replace(Schemes.RUN + value, newValue == null ? null : Schemes.RUN + newValue);
  }

  @Override
  public AccessibilityService service() {
    return service;
  }

  @Override
  public void speak(String text, boolean interrupt) {
    speaker.say(text, interrupt);
  }

  @Override
  public void stopSpeech() {
    speaker.stop();
  }

  @Override
  public boolean isSpeaking() {
    return speaker.isSpeaking();
  }

  @Override
  public AccessibilityNodeInfo focus() {
    return service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
  }

  @Override
  public String textOf(AccessibilityNodeInfo node) {
    return node.isPassword() ? "" : Nodes.name(node);
  }

  /** The engine works on its own thread, so a script waits for it a moment. */
  @Override
  public List<AccessibilityNodeInfo> items() {
    List<AccessibilityNodeInfo> found = new ArrayList<>();
    CountDownLatch ready = new CountDownLatch(1);
    engine.collect(
        (nodes, texts) -> {
          synchronized (found) {
            found.addAll(nodes);
          }
          ready.countDown();
        });
    try {
      ready.await(LONGEST_WAIT_MS, TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    synchronized (found) {
      return new ArrayList<>(found);
    }
  }

  @Override
  public boolean obey(String sentence, AccessibilityNodeInfo focus) {
    return service.obey(sentence);
  }

  /** The value is the name of a gesture's action, or empty when the reader has no such action. */
  @Override
  public void perform(String action) {
    Gesture known = Gesture.named(action);
    if (known == null) {
      speaker.say(service.getString(R.string.ext_no_action), true);
    } else {
      service.perform(known);
    }
  }

  @Override
  public boolean copy(String text) {
    return clips.copy(text);
  }

  @Override
  public boolean append(String text) {
    return clips.append(text);
  }

  @Override
  public List<String> clipboard() {
    return clips.list(Clips.RECENT);
  }

  @Override
  public List<String> favorites() {
    return clips.list(Clips.FAVORITES);
  }

  @Override
  public void addFavorite(String text) {
    clips.add(Clips.FAVORITES, text);
  }

  @Override
  public void recognize(Rect area, TextListener listener) {
    if (!textReader.isSupported() || !textReader.isReady()) {
      listener.onText(null);
      return;
    }
    textReader.read(
        area,
        (lines, error) -> {
          StringBuilder text = new StringBuilder();
          for (int i = 0; lines != null && i < lines.size(); i++) {
            text.append(i == 0 ? "" : "\n").append(lines.get(i).text);
          }
          listener.onText(lines == null ? null : text.toString());
        });
  }
}
