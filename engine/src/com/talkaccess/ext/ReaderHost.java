/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

/** What extensions and commands can ask the reader to do. */
public interface ReaderHost {

  /** Gets the text of the screen, or null when it was not possible. */
  interface TextListener {
    void onText(String text);
  }

  AccessibilityService service();

  void speak(String text, boolean interrupt);

  void stopSpeech();

  boolean isSpeaking();

  /** The item with accessibility focus, or null. */
  AccessibilityNodeInfo focus();

  String textOf(AccessibilityNodeInfo node);

  /** The items of the screen in reading order. */
  List<AccessibilityNodeInfo> items();

  /** Does what a sentence says, as the voice assistant does. */
  boolean obey(String sentence, AccessibilityNodeInfo focus);

  /** Runs an action of the reader. The value is a shortcut_value string. */
  void perform(String action);

  boolean copy(String text);

  boolean append(String text);

  List<String> clipboard();

  List<String> favorites();

  void addFavorite(String text);

  /** Reads text from the picture of the screen. The area may be null. */
  void recognize(Rect area, TextListener listener);
}
