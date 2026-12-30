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

  private static final Pattern ADDRESS =
      Pattern.compile("(?:https?://|www\\.)\\S+|[\\w.-]+\\.[a-z]{2,}(?:/\\S*)?", Pattern.CASE_INSENSITIVE);

  /** Also the links in the texts that are spoken with the item, like in a message. */
  static List<Link> all(AccessibilityNodeInfo item) {
    List<Link> links = of(item);
    addParts(item, links, 0);
    return links;
  }

  private static void addParts(AccessibilityNodeInfo node, List<Link> links, int depth) {
    for (int i = 0; i < node.getChildCount() && depth < 12 && links.size() < 20; i++) {
      AccessibilityNodeInfo child = node.getChild(i);
      if (child != null && Nodes.isVisible(child) && !Nodes.isStop(child)) {
        links.addAll(of(child));
        addParts(child, links, depth + 1);
      }
    }
  }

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
    // A text with links often says that it can be pressed, but only its links do something.
    if (links.isEmpty() && !Nodes.isWeb(item)) {
      links = all(item);
      if (item.isClickable() && !(links.size() == 1
          && ADDRESS.matcher(links.get(0).text).matches() && item.isLongClickable())) {
        return false;
      }
    }
    if (links.size() == 1) {
      links.get(0).open();
      return true;
    }
    if (links.size() > 1 && service instanceof ReaderService) {
      ((ReaderService) service).chooseLink(links);
      return true;
    }
    return false;
  }

  private static boolean endsWithMore(AccessibilityNodeInfo item) {
    String text = Nodes.clean(item.getText());
    int cut = Math.max(text.lastIndexOf('\u2026'), text.lastIndexOf("..."));
    return cut > 0 && text.length() - cut < 25 && MORE.matcher(text.substring(cut)).matches();
  }

  /** Where the link of a text is, when there is only one and the app tells its place, or null. */
  static Rect placeOfOne(AccessibilityNodeInfo item) {
    CharSequence text = item.getText();
    if (!(text instanceof Spanned) || item.isEditable()) {
      return null;
    }
    Spanned all = (Spanned) text;
    ClickableSpan[] spans = all.getSpans(0, all.length(), ClickableSpan.class);
    if (spans.length != 1) {
      return null;
    }
    int middle = (all.getSpanStart(spans[0]) + all.getSpanEnd(spans[0])) / 2;
    return letter(item, Math.max(0, middle));
  }

  /** Where one letter of the text is on the screen, or null. */
  private static Rect letter(AccessibilityNodeInfo item, int place) {
    Rect all = new Rect();
    item.getBoundsInScreen(all);
    String key = AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY;
    if (!item.getAvailableExtraData().contains(key)) {
      return null;
    }
    Bundle wanted = new Bundle();
    wanted.putInt(
        AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, place);
    wanted.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, 1);
    if (!item.refreshWithExtraData(key, wanted)) {
      return null;
    }
    Parcelable[] places = item.getExtras().getParcelableArray(key);
    if (places == null || places.length == 0 || !(places[0] instanceof RectF)) {
      return null;
    }
    Rect letter = new Rect();
    ((RectF) places[0]).round(letter);
    return !letter.isEmpty() && Rect.intersects(all, letter) ? letter : null;
  }

  /** Where the last word is on the screen. */
  private static Rect lastLetters(AccessibilityNodeInfo item) {
    Rect found = letter(item, item.getText().length() - 2);
    if (found != null) {
      return found;
    }
    Rect all = new Rect();
    item.getBoundsInScreen(all);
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
