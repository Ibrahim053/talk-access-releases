/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.graphics.Rect;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The posts of Instagram and X. Each of them builds a post from many rows or boxes of its own, so
 * the usual rules for lists do not find what the user came for.
 */
final class Posts {

  private static final String INSTAGRAM = "com.instagram.android";
  private static final String X = "com.twitter.android";
  private static final int MOST = 40;

  /** Words in the names of the boxes of Instagram. */
  private static final String[] MEDIA = {
    "photo_imageview", "media_group", "carousel", "zoomable", "video", "media_image", "clips_"
  };
  private static final String[] CAPTION = {"caption", "comment_textview", "text_post"};
  private static final String[] SMALL = {
    "button", "profile", "like", "save", "share", "tag", "indicator", "more", "menu", "option",
    "follow", "header", "context", "facepile", "audio", "count", "cta"
  };

  /** What Instagram calls a picture of a post, and the rows that only lead somewhere else. */
  private static final Pattern PICTURE =
      Pattern.compile("^(photo|video|carousel|reel|image|\u0635\u0648\u0631\u0629|\u0641\u064a\u062f\u064a\u0648)\\b.*",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL);
  private static final Pattern BY_SOMEBODY =
      Pattern.compile("^(photo|video|carousel|reel) .*by .*",
          Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern LEADS =
      Pattern.compile("^(view all|view \\d|view tagged|liked by|add a comment|add to saved|actions for"
              + "|more actions|suggested|follow|see translation|\u0639\u0631\u0636 |\u0623\u0639\u062c\u0628|"
              + "\u0625\u0636\u0627\u0641\u0629 ).*",
          Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  private Posts() {}

  /** Whether the item belongs to a post of one of these apps. */
  static boolean isFeed(AccessibilityNodeInfo node, AccessibilityNodeInfo row) {
    String app = app(node);
    if (app.equals(X)) {
      return !row.equals(node) && !node.isEditable();
    }
    if (!app.equals(INSTAGRAM) || node.isEditable()) {
      return false;
    }
    AccessibilityNodeInfo list = row.getParent();
    return list != null && Order.edge(list, true, Posts::isSign) != null;
  }

  private static boolean isSign(AccessibilityNodeInfo node) {
    return id(node).startsWith("row_feed") || id(node).contains("media_group")
        || BY_SOMEBODY.matcher(Nodes.ownText(node)).matches();
  }

  private static String app(AccessibilityNodeInfo node) {
    String app = String.valueOf(node.getPackageName());
    // The phones of the tests have no Instagram, so a screen of the reader looks like it there.
    return app.startsWith("com.talkaccess") && Log.isLoggable("TalkAccessFeed", Log.VERBOSE)
        ? INSTAGRAM : app;
  }

  private static String id(AccessibilityNodeInfo node) {
    String id = node.getViewIdResourceName();
    return id == null ? "" : id.substring(id.indexOf('/') + 1);
  }

  private static boolean has(String id, String[] words) {
    for (String word : words) {
      if (id.contains(word)) {
        return true;
      }
    }
    return false;
  }

  static boolean isMain(AccessibilityNodeInfo node, AccessibilityNodeInfo row) {
    if (app(node).equals(X)) {
      // The row tells the whole post. Otherwise its first large part does.
      if (Nodes.isStop(row) && !Nodes.ownText(row).isEmpty()) {
        return false;
      }
      return node.equals(
          Order.edge(row, true, other -> Nodes.isStop(other) && !isButton(other, row)));
    }
    String id = id(node);
    String name = Nodes.name(node);
    if (name.isEmpty() || LEADS.matcher(name).matches()) {
      return false;
    }
    Rect place = new Rect();
    Rect around = new Rect();
    node.getBoundsInScreen(place);
    AccessibilityNodeInfo list = row.getParent();
    // Android leaves out boxes that only arrange things. Then the item is its own row.
    (list == null ? row : list).getBoundsInScreen(around);
    boolean wide = place.width() * 10 >= around.width() * 7;
    boolean small = has(id, SMALL);
    if (wide && !small && (has(id, MEDIA) || PICTURE.matcher(name).matches())) {
      return true;
    }
    if (has(id, CAPTION)) {
      return !small || !isButton(node, row);
    }
    if (small || isButton(node, row)) {
      return false;
    }
    // A large picture or video without a known name, or a text that says something.
    return wide && place.height() * 2 >= place.width() || name.length() > 60
        || !Nodes.isActionable(node) && name.length() > 25;
  }

  private static boolean isButton(AccessibilityNodeInfo node, AccessibilityNodeInfo row) {
    int kind = Sounds.of(node);
    if (kind == Sounds.BUTTON || kind == Sounds.TOGGLE || kind == Sounds.CHECKBOX) {
      return true;
    }
    Rect place = new Rect();
    Rect around = new Rect();
    node.getBoundsInScreen(place);
    AccessibilityNodeInfo list = row.getParent();
    // Android leaves out boxes that only arrange things. Then the item is its own row.
    (list == null ? row : list).getBoundsInScreen(around);
    return Nodes.isActionable(node) && place.width() * 20 < around.width() * 9
        && Nodes.name(node).length() <= 60;
  }

  /** A picture or a video that an app shows beside a text. */
  static boolean isPicture(AccessibilityNodeInfo node) {
    String type = String.valueOf(node.getClassName());
    return type.contains("Image") || type.contains("Video") || Sounds.of(node) == Sounds.IMAGE;
  }

  /** The buttons and the other small things of the same post, in their order. */
  static List<AccessibilityNodeInfo> parts(AccessibilityNodeInfo item, Loose loose) {
    List<AccessibilityNodeInfo> found = new ArrayList<>();
    boolean instagram = app(item).equals(INSTAGRAM);
    AccessibilityNodeInfo node = item;
    boolean begun = instagram && isHeader(item);
    for (int i = 0; i < MOST && !begun; i++) {
      node = Order.next(node, false, Nodes::isStop);
      if (node == null || !instagram && !loose.isSide(node)) {
        break;
      }
      if (loose.isSide(node)) {
        found.add(0, node);
        begun = instagram && isHeader(node);
      } else if (found.size() > 0 && hasHeader(found)) {
        break;
      }
    }
    if (!instagram) {
      // They belong to the post before.
      found.clear();
    }
    node = item;
    for (int i = 0; i < MOST; i++) {
      node = Order.next(node, true, Nodes::isStop);
      if (node == null || !loose.isSide(node) && !instagram || instagram && isHeader(node)) {
        break;
      }
      if (loose.isSide(node)) {
        found.add(node);
      }
    }
    return found;
  }

  private static boolean hasHeader(List<AccessibilityNodeInfo> nodes) {
    for (AccessibilityNodeInfo node : nodes) {
      if (isHeader(node)) {
        return true;
      }
    }
    return false;
  }

  /** The picture of the writer is the first thing of a post. */
  private static boolean isHeader(AccessibilityNodeInfo node) {
    String id = id(node);
    return id.contains("profile_imageview") || id.contains("profile_header")
        || id.contains("profile_picture")
        || Nodes.ownText(node).toLowerCase(java.util.Locale.ROOT).startsWith("profile picture");
  }
}
