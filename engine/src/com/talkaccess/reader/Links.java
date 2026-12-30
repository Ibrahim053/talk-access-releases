/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** The links inside a text, for example "more" at the end of a long caption. */
final class Links {

  interface Finger {
    boolean touch(Rect place, boolean isLong);
  }

  static final class Link {
    final String text;
    private final ClickableSpan span;

    private Link(String text, ClickableSpan span) {
      this.text = text;
      this.span = span;
    }

    void open() {
      // The span of an item knows its app, so it needs no view.
      span.onClick(null);
    }
  }

  /** What apps write where a long text is cut. */
  private static final Pattern MORE =
      Pattern.compile(
          "(?:\u2026|\\.\\.\\.)?\\s*(?:see more|read more|show more|more|"
              + "\u0639\u0631\u0636 \u0627\u0644\u0645\u0632\u064a\u062f|"
              + "\u0642\u0631\u0627\u0621\u0629 \u0627\u0644\u0645\u0632\u064a\u062f|"
              + "\u0627\u0644\u0645\u0632\u064a\u062f|\u0623\u0643\u062b\u0631)",
          Pattern.CASE_INSENSITIVE);

  private Links() {}

  static List<Link> of(AccessibilityNodeInfo item) {
    List<Link> links = new ArrayList<>();
    CharSequence text = item.getText();
    if (text instanceof Spanned) {
      Spanned all = (Spanned) text;
      for (ClickableSpan span : all.getSpans(0, all.length(), ClickableSpan.class)) {
        String name =
            Nodes.clean(all.subSequence(all.getSpanStart(span), all.getSpanEnd(span)));
        if (!name.isEmpty()) {
          links.add(new Link(name, span));
        }
      }
    }
    return links;
  }

  /** Opens what a double tap on the text means. Returns false when the item itself is meant. */
  static boolean open(AccessibilityService service, AccessibilityNodeInfo item, Finger finger) {
    if (item == null || item.isEditable()) {
      return false;
    }
    List<Link> links = of(item);
    for (int i = links.size() - 1; i >= 0; i--) {
      if (MORE.matcher(links.get(i).text).matches()) {
        links.get(i).open();
        return true;
      }
    }
    if (endsWithMore(item)) {
      // The app draws the word itself and waits for a finger there.
      Rect place = lastLetters(item);
      return place != null && finger.touch(place, false);
    }
    if (links.size() == 1 && !item.isClickable()) {
      links.get(0).open();
      return true;
    }
    return false;
  }

  private static boolean endsWithMore(AccessibilityNodeInfo item) {
    String text = Nodes.clean(item.getText());
    int cut = Math.max(text.lastIndexOf('\u2026'), text.lastIndexOf("..."));
    return cut > 0 && text.length() - cut < 25 && MORE.matcher(text.substring(cut)).matches();
  }

  /** Where the last word is on the screen. */
  private static Rect lastLetters(AccessibilityNodeInfo item) {
    int length = item.getText().length();
    Rect all = new Rect();
    item.getBoundsInScreen(all);
    if (item.getAvailableExtraData()
        .contains(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY)) {
      Bundle wanted = new Bundle();
      wanted.putInt(
          AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, length - 2);
      wanted.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, 1);
      if (item.refreshWithExtraData(
          AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY, wanted)) {
        Parcelable[] places =
            item.getExtras()
                .getParcelableArray(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY);
        if (places != null && places.length > 0 && places[0] instanceof RectF) {
          Rect letter = new Rect();
          ((RectF) places[0]).round(letter);
          if (!letter.isEmpty() && Rect.intersects(all, letter)) {
            return letter;
          }
        }
      }
    }
    if (all.isEmpty()) {
      return null;
    }
    // The end of the last line: on the left for Arabic, and on the right for the others.
    boolean arabic = item.getText().chars().anyMatch(c -> c >= 0x600 && c < 0x700);
    int high = Math.min(40, all.height());
    int wide = Math.min(60, all.width());
    int left = arabic ? all.left : all.right - wide;
    return new Rect(left, all.bottom - high, left + wide, all.bottom);
  }
}
