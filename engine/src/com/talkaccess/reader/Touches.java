/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Our own understanding of the fingers, like on an iPhone: taps, swipes, holding, and turning two
 * fingers like a dial. It knows nothing of Android, only places in centimeters and times.
 */
final class Touches {

  /** What Android has no number for. */
  static final int TURN_RIGHT = 9101;

  static final int TURN_LEFT = 9102;
  static final int SCRUB = 9103;
  static final int FROM_BOTTOM = 9104;
  static final int FROM_BOTTOM_LONG = 9105;
  static final int FROM_TOP = 9106;
  static final int FROM_TOP_LONG = 9107;
  static final int TWO_FINGERS_FOUR_TAPS = 9108;
  static final int FOUR_FINGERS_TAP_TOP = 9109;
  static final int FOUR_FINGERS_TAP_BOTTOM = 9110;

  static final int THREE_FINGERS_FOUR_TAPS = 9111;
  static final int ONE_FINGER_THREE_TAPS = 9112;

  interface Listener {
    void onGesture(int gesture, float startX);

    /** One tap, after no second one has come. */
    void onTap(float x, float y);

    /** Whether a tap here counts at once, like on the keys of a keyboard. */
    boolean isInstant(float x, float y);

    /** The finger looks around on the screen. Android goes on with it. */
    void onExplore();

    /** Whether a third tap means something here. Everywhere else two taps count at once. */
    boolean wantsThird();

    /** Two fingers move apart or together. Returns false when the app shall feel them. */
    boolean onPinch(boolean apart);

    /** Two fingers move the screen itself. */
    void onDrag(int pointer);

    /** The app gets the fingers as they are, for example to make a picture larger. */
    void onPassOn();

    /** Calls {@link #check} after this time. */
    void later(long delay);

    void buzz();

    /** Whether one finger draws letters now. */
    boolean isWriting();

    /** What one finger has drawn, in centimeters. */
    void onLine(List<float[]> line);
  }

  private static final long EXPLORE_MS = 170;
  private static final long SLOW_START_MS = 215;
  private static final long STALL_MS = 350;
  private static final long TAP_MS = 280;
  /** Slower fingers can have more time. */
  private static final long[] BETWEEN_TAPS_MS = {260, 400, 600};

  /** Shorter, because opening an item waits for it. */
  private static final long THIRD_TAP_MS = 220;
  private static final long HOLD_MS = 600;

  /** After a tap of one finger, a finger that stays holds the item. */
  private static final long HOLD_ONE_MS = 400;
  private static final long FAST_MS = 300;
  private static final long LONGEST_SWIPE_MS = 600;

  /** A hand that wants to hold the second tap often comes back later than for two quick taps. */
  private static final long LATE_HOLD_MS = 480;

  /** A first tap may be so long that the reader looks around already. */
  private static final long LONG_TAP_MS = 340;

  /** The second tap of one finger comes near the first one. */
  private static final float NEAR = 2;

  private static final float START = 0.75f;

  /** A tapping hand slips a little. */
  private static final float SEVERAL_START = 1.1f;
  private static final float REST = 0.3f;
  private static final float SAMPLE = 0.2f;
  private static final float LEG = 0.7f;
  private static final long FLICK_MS = 450;
  private static final float EDGE = 0.32f;
  private static final float EDGE_SHORT = 1.5f;
  private static final float EDGE_LONG = 4.5f;
  private static final double FIRST_TURN = Math.toRadians(24);
  /** A wide turn of the hand is one step more, not three. */
  private static final double NEXT_TURN = Math.toRadians(50);

  /** Each step is heard before the next one comes, however fast the hand turns. */
  private static final long TURN_MS = 300;

  private enum Mode { NOTHING, WAITING, STROKE, EDGE, TURNING, OVER }

  private static final int RIGHT = 0;
  private static final int LEFT = 1;
  private static final int UP = 2;
  private static final int DOWN = 3;

  /** The swipes of one finger: first the way it begins, then the way it ends. */
  private static final int[][] ONE = {
    {
      AccessibilityService.GESTURE_SWIPE_RIGHT, AccessibilityService.GESTURE_SWIPE_RIGHT_AND_LEFT,
      AccessibilityService.GESTURE_SWIPE_RIGHT_AND_UP, AccessibilityService.GESTURE_SWIPE_RIGHT_AND_DOWN
    },
    {
      AccessibilityService.GESTURE_SWIPE_LEFT_AND_RIGHT, AccessibilityService.GESTURE_SWIPE_LEFT,
      AccessibilityService.GESTURE_SWIPE_LEFT_AND_UP, AccessibilityService.GESTURE_SWIPE_LEFT_AND_DOWN
    },
    {
      AccessibilityService.GESTURE_SWIPE_UP_AND_RIGHT, AccessibilityService.GESTURE_SWIPE_UP_AND_LEFT,
      AccessibilityService.GESTURE_SWIPE_UP, AccessibilityService.GESTURE_SWIPE_UP_AND_DOWN
    },
    {
      AccessibilityService.GESTURE_SWIPE_DOWN_AND_RIGHT, AccessibilityService.GESTURE_SWIPE_DOWN_AND_LEFT,
      AccessibilityService.GESTURE_SWIPE_DOWN_AND_UP, AccessibilityService.GESTURE_SWIPE_DOWN
    }
  };

  private static final int[][] SEVERAL = {
    {
      AccessibilityService.GESTURE_2_FINGER_SWIPE_RIGHT, AccessibilityService.GESTURE_2_FINGER_SWIPE_LEFT,
      AccessibilityService.GESTURE_2_FINGER_SWIPE_UP, AccessibilityService.GESTURE_2_FINGER_SWIPE_DOWN
    },
    {
      AccessibilityService.GESTURE_3_FINGER_SWIPE_RIGHT, AccessibilityService.GESTURE_3_FINGER_SWIPE_LEFT,
      AccessibilityService.GESTURE_3_FINGER_SWIPE_UP, AccessibilityService.GESTURE_3_FINGER_SWIPE_DOWN
    },
    {
      AccessibilityService.GESTURE_4_FINGER_SWIPE_RIGHT, AccessibilityService.GESTURE_4_FINGER_SWIPE_LEFT,
      AccessibilityService.GESTURE_4_FINGER_SWIPE_UP, AccessibilityService.GESTURE_4_FINGER_SWIPE_DOWN
    }
  };

  /** For two, three and four fingers: one, two and three taps. */
  private static final int[][] TAPS = {
    {
      AccessibilityService.GESTURE_2_FINGER_SINGLE_TAP, AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP,
      AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP, TWO_FINGERS_FOUR_TAPS
    },
    {
      AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP, AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP,
      AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP, THREE_FINGERS_FOUR_TAPS
    },
    {
      AccessibilityService.GESTURE_4_FINGER_SINGLE_TAP, AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP,
      AccessibilityService.GESTURE_4_FINGER_TRIPLE_TAP
    }
  };

  private static final int[][] HOLDS = {
    {
      0, AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP_AND_HOLD,
      AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP_AND_HOLD, 0
    },
    {
      AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP_AND_HOLD,
      AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP_AND_HOLD,
      AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP_AND_HOLD
    },
    {0, AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP_AND_HOLD, 0}
  };

  private final Listener listener;
  private float width = 7;
  private float height = 15;

  /** Where each finger began, and where it is: x, y, x, y. */
  private final Map<Integer, float[]> fingers = new LinkedHashMap<>();

  private Mode mode = Mode.NOTHING;
  private int most;
  private boolean lifting;
  private long began;
  private float firstX;
  private float firstY;
  private final List<float[]> path = new ArrayList<>();
  private long lastProgress;
  private double turned;
  private double lastAngle;
  private boolean turnBegan;
  private long turnedAt;
  private int buzzed;

  /** One finger draws a letter. Its way is kept as it is. */
  private boolean writing;

  private final List<float[]> line = new ArrayList<>();

  private int taps;
  private int slow;
  private int tapFingers;
  private long tapped;
  private float tapX;
  private float tapY;

  /** When one finger has tapped once, also after the time for a second tap is over. */
  private long singleAt;

  /** This finger came late after a tap, and can only hold the item or look around. */
  private boolean late;

  /** The item under the long tap was spoken already. */
  private boolean heard;

  Touches(Listener listener) {
    this.listener = listener;
  }

  /** How much longer a finger must stay before an item is chosen, against touches by mistake. */
  private long wait;

  void setWait(long wait) {
    this.wait = wait;
  }

  /** 0 is the usual time between two taps, and 2 the longest one. */
  void setSlow(int slow) {
    this.slow = slow;
  }

  void setScreen(float width, float height) {
    this.width = width;
    this.height = height;
  }

  /** Forgets the fingers, for example when Android has taken them over. */
  void reset() {
    fingers.clear();
    path.clear();
    mode = Mode.NOTHING;
    most = 0;
  }

  // ---------------------------------------------------------------- the fingers

  void down(int id, float x, float y, long time) {
    if (fingers.isEmpty()) {
      if (taps > 0 && (time - tapped > pause() || heard && !isNear(x, y))) {
        endTaps();
      }
      late = taps == 0 && singleAt > 0 && time - singleAt <= LATE_HOLD_MS && isNear(x, y);
      singleAt = 0;
      mode = Mode.WAITING;
      writing = listener.isWriting();
      line.clear();
      line.add(new float[] {x, y});
      most = 0;
      lifting = false;
      began = time;
      firstX = x;
      firstY = y;
      path.clear();
      turned = 0;
      turnBegan = false;
      buzzed = 0;
      if (y > height - EDGE || y < EDGE) {
        mode = Mode.EDGE;
      }
      listener.later(EXPLORE_MS + wait);
      listener.later(HOLD_ONE_MS);
      listener.later(HOLD_MS);
    } else if (mode == Mode.STROKE || mode == Mode.EDGE) {
      // The fingers of one hand do not land together.
      mode = Mode.WAITING;
      path.clear();
    }
    fingers.put(id, new float[] {x, y, x, y});
    most = Math.max(most, fingers.size());
    for (float[] finger : fingers.values()) {
      finger[0] = finger[2];
      finger[1] = finger[3];
    }
    if (fingers.size() == 2) {
      lastAngle = angle();
      turned = 0;
      listener.later(FAST_MS);
    }
    lastProgress = time;
    add(time);
  }

  private boolean isNear(float x, float y) {
    return Math.hypot(x - tapX, y - tapY) <= NEAR;
  }

  /**
   * A finger that began to look around was lifted soon after it, so it was a slow tap. Android has
   * said the item under it already.
   */
  void lookedShortly(long from, long time, float x, float y) {
    if (!fingers.isEmpty() || time - from > LONG_TAP_MS) {
      return;
    }
    taps = 1;
    tapFingers = 1;
    most = 1;
    tapped = time;
    tapX = x;
    tapY = y;
    heard = true;
    listener.later(pause());
  }

  long began() {
    return began;
  }

  void move(int id, float x, float y) {
    float[] finger = fingers.get(id);
    if (finger != null) {
      finger[2] = x;
      finger[3] = y;
    }
  }

  /** After all fingers of an event have moved. */
  void moved(long time) {
    if (mode == Mode.NOTHING || mode == Mode.OVER || lifting) {
      return;
    }
    if (fingers.size() == 2 && most == 2) {
      follow();
    }
    if (writing && most == 1 && mode == Mode.WAITING) {
      float[] at = center();
      float[] last = line.get(line.size() - 1);
      if (Math.hypot(at[0] - last[0], at[1] - last[1]) > 0.04) {
        line.add(at);
      }
      return;
    }
    add(time);
    if (mode == Mode.STROKE && most == 2 && time - began > LONGEST_SWIPE_MS && ways().size() < 2) {
      drag();
      return;
    }
    if (mode == Mode.EDGE) {
      moveFromEdge(time);
    } else if (mode == Mode.TURNING) {
      turn(time);
    } else if (mode == Mode.WAITING) {
      if (most == 1) {
        beginStroke(time);
      } else if (most == 2) {
        beginTwo(time);
      } else if (distance() > SEVERAL_START) {
        mode = Mode.STROKE;
      }
    }
  }

  void up(int id, long time) {
    fingers.remove(id);
    lifting = true;
    if (!fingers.isEmpty()) {
      return;
    }
    Mode ended = mode;
    mode = Mode.NOTHING;
    if (writing && most == 1 && ended == Mode.WAITING) {
      listener.onLine(new ArrayList<>(line));
      return;
    }
    switch (ended) {
      case WAITING:
        if (time - began <= TAP_MS + 60L * (most - 1)) {
          tap(time);
        }
        break;
      case EDGE:
        if (buzzed > 0) {
          boolean top = firstY < height / 2;
          gesture(top ? buzzed == 1 ? FROM_TOP : FROM_TOP_LONG
              // A quick flick goes far without meaning it.
              : buzzed == 1 || time - began < FLICK_MS ? FROM_BOTTOM : FROM_BOTTOM_LONG);
        } else if (time - began <= TAP_MS) {
          tap(time);
        }
        break;
      case STROKE:
        endStroke();
        break;
      default:
        break;
    }
  }

  /** One finger is on the screen and has not moved yet. */
  boolean isResting() {
    return fingers.size() == 1 && most == 1 && mode == Mode.WAITING && taps == 0
        && distance() < REST;
  }

  /** The fingers have meant something already, and are still there. */
  boolean isOver() {
    return mode == Mode.OVER;
  }

  boolean isTouched() {
    return !fingers.isEmpty();
  }

  void cancel() {
    fingers.clear();
    mode = Mode.NOTHING;
  }

  /** A time is over. */
  void check(long time) {
    if (fingers.isEmpty()) {
      if (taps > 0 && time - tapped >= pause()) {
        endTaps();
      }
      return;
    }
    if (lifting) {
      return;
    }
    long held = time - began;
    if (mode == Mode.EDGE && buzzed == 0 && held >= SLOW_START_MS && distance() < SAMPLE) {
      explore();
    } else if (mode == Mode.WAITING && most == 1) {
      checkOne(held);
    } else if (mode == Mode.WAITING) {
      checkSeveral(held);
    } else if (mode == Mode.STROKE && most <= 2 && time - lastProgress >= STALL_MS) {
      if (most == 1) {
        explore();
      } else {
        drag();
      }
    }
  }

  private void checkOne(long held) {
    if (writing) {
      return;
    }
    float way = distance();
    if (late || taps == 1 && tapFingers == 1) {
      if (way > START) {
        explore();
      } else if (held >= HOLD_ONE_MS) {
        taps = 0;
        heard = false;
        mode = Mode.OVER;
        gesture(AccessibilityService.GESTURE_DOUBLE_TAP_AND_HOLD);
      }
      return;
    }
    if (held >= EXPLORE_MS + wait && way < REST || held >= SLOW_START_MS + wait) {
      explore();
    } else if (held >= EXPLORE_MS + wait) {
      listener.later(SLOW_START_MS + wait - held);
    }
  }

  private void checkSeveral(long held) {
    if (held >= HOLD_MS && distance() < REST && Math.abs(turned) < FIRST_TURN / 2) {
      int before = tapFingers == most ? taps : 0;
      int[] holds = most <= 4 ? HOLDS[most - 2] : new int[0];
      int gesture = before < holds.length ? holds[before] : 0;
      if (gesture != 0) {
        taps = 0;
        mode = Mode.OVER;
        gesture(gesture);
      }
    }
  }

  // ---------------------------------------------------------------- what they mean

  private void explore() {
    if (taps > 0) {
      endTaps();
    }
    mode = Mode.OVER;
    listener.onExplore();
  }

  private void drag() {
    mode = Mode.OVER;
    listener.onDrag(fingers.keySet().iterator().next());
  }

  private void gesture(int gesture) {
    listener.onGesture(gesture, firstX / width);
  }

  private float[] center() {
    float x = 0;
    float y = 0;
    for (float[] finger : fingers.values()) {
      x += finger[2] / fingers.size();
      y += finger[3] / fingers.size();
    }
    return new float[] {x, y};
  }

  /** How far the middle of the fingers is from where they began. */
  private float distance() {
    float x = 0;
    float y = 0;
    for (float[] finger : fingers.values()) {
      x += (finger[2] - finger[0]) / fingers.size();
      y += (finger[3] - finger[1]) / fingers.size();
    }
    return (float) Math.hypot(x, y);
  }

  private void add(long time) {
    float[] now = center();
    float[] last = path.isEmpty() ? null : path.get(path.size() - 1);
    if (last == null || Math.hypot(now[0] - last[0], now[1] - last[1]) >= SAMPLE) {
      path.add(now);
      lastProgress = time;
      if (most <= 2) {
        listener.later(STALL_MS);
      }
    }
  }

  private void beginStroke(long time) {
    if (distance() < START) {
      return;
    }
    if (time - began <= SLOW_START_MS) {
      if (taps > 0) {
        endTaps();
      }
      mode = Mode.STROKE;
    } else {
      explore();
    }
  }

  private void moveFromEdge(long time) {
    float[] now = center();
    float up = firstY < height / 2 ? now[1] - firstY : firstY - now[1];
    if (Math.abs(now[0] - firstX) > Math.max(START, up)) {
      mode = Mode.STROKE;
      return;
    }
    if (up > EDGE_SHORT && buzzed == 0 || up > EDGE_LONG && buzzed == 1) {
      buzzed++;
      listener.buzz();
    }
    if (buzzed == 0 && time - began > 1200) {
      explore();
    }
  }

  // ---------------------------------------------------------------- two fingers

  private double angle() {
    float[][] two = fingers.values().toArray(new float[0][]);
    return Math.atan2(two[1][3] - two[0][3], two[1][2] - two[0][2]);
  }

  private float[] spaces() {
    float[][] two = fingers.values().toArray(new float[0][]);
    return new float[] {
      (float) Math.hypot(two[1][0] - two[0][0], two[1][1] - two[0][1]),
      (float) Math.hypot(two[1][2] - two[0][2], two[1][3] - two[0][3])
    };
  }

  private void follow() {
    double now = angle();
    double step = now - lastAngle;
    if (step > Math.PI) {
      step -= 2 * Math.PI;
    } else if (step < -Math.PI) {
      step += 2 * Math.PI;
    }
    turned += step;
    lastAngle = now;
  }

  private void beginTwo(long time) {
    float way = distance();
    float[] spaces = spaces();
    // How far one finger has moved around the other one, and how far away from it.
    double around = Math.abs(turned) * spaces[1];
    double apart = Math.abs(spaces[1] - spaces[0]);
    if (around > 1.2 * way && around > apart) {
      if (Math.abs(turned) >= FIRST_TURN) {
        mode = Mode.TURNING;
        turn(time);
      }
      return;
    }
    if (apart > 1.2 * way && apart > around) {
      if (apart > 1.5) {
        mode = Mode.OVER;
        if (!listener.onPinch(spaces[1] > spaces[0])) {
          listener.onPassOn();
        }
      }
      return;
    }
    if (way > START) {
      if (time - began <= FAST_MS) {
        mode = Mode.STROKE;
      } else {
        drag();
      }
    }
  }

  private void turn(long time) {
    if (turnBegan && time - turnedAt < TURN_MS) {
      // What the hand turns while a step is spoken does not count for the next ones.
      double most = NEXT_TURN / 2;
      turned = Math.max(-most, Math.min(most, turned));
      return;
    }
    if (Math.abs(turned) >= (turnBegan ? NEXT_TURN : FIRST_TURN)) {
      boolean right = turned > 0;
      turned = 0;
      turnBegan = true;
      turnedAt = time;
      gesture(right ? TURN_RIGHT : TURN_LEFT);
    }
  }

  // ---------------------------------------------------------------- swipes

  private void endStroke() {
    List<Integer> ways = ways();
    if (ways.isEmpty()) {
      return;
    }
    if (most == 1) {
      if (ways.size() <= 2) {
        gesture(ONE[ways.get(0)][ways.get(ways.size() - 1)]);
      }
      return;
    }
    if (most == 2 && ways.size() >= 3) {
      gesture(SCRUB);
      return;
    }
    if (most <= 4) {
      float[] first = path.get(0);
      float[] last = path.get(path.size() - 1);
      gesture(SEVERAL[most - 2][way(last[0] - first[0], last[1] - first[1])]);
    }
  }

  private static int way(float x, float y) {
    if (Math.abs(x) >= Math.abs(y)) {
      return x > 0 ? RIGHT : LEFT;
    }
    return y > 0 ? DOWN : UP;
  }

  /** The ways that the finger went, one after the other, without the small bends of a hand. */
  private List<Integer> ways() {
    List<Integer> ways = new ArrayList<>();
    List<Float> lengths = new ArrayList<>();
    for (int i = 1; i < path.size(); i++) {
      float x = path.get(i)[0] - path.get(i - 1)[0];
      float y = path.get(i)[1] - path.get(i - 1)[1];
      put(ways, lengths, way(x, y), (float) Math.hypot(x, y));
    }
    float longest = 0;
    for (float length : lengths) {
      longest = Math.max(longest, length);
    }
    List<Integer> clean = new ArrayList<>();
    List<Float> cleanLengths = new ArrayList<>();
    for (int i = 0; i < ways.size(); i++) {
      if (lengths.get(i) >= Math.max(LEG, longest / 4) || lengths.get(i) == longest) {
        put(clean, cleanLengths, ways.get(i), lengths.get(i));
      }
    }
    return clean;
  }

  private static void put(List<Integer> ways, List<Float> lengths, int way, float length) {
    int last = ways.size() - 1;
    if (last >= 0 && ways.get(last) == way) {
      lengths.set(last, lengths.get(last) + length);
    } else {
      ways.add(way);
      lengths.add(length);
    }
  }

  // ---------------------------------------------------------------- taps

  private void tap(long time) {
    if (most > 4) {
      return;
    }
    if (taps > 0 && tapFingers != most && (tapFingers == 1 || most == 1
        || Math.abs(tapFingers - most) > 1)) {
      endTaps();
    }
    // With several fingers one of them is easily missed.
    tapFingers = taps > 0 ? Math.max(tapFingers, most) : most;
    taps++;
    tapped = time;
    tapX = firstX;
    tapY = firstY;
    if (most == 1) {
      if (taps == 3 || taps == 2 && !listener.wantsThird()) {
        endTaps();
        return;
      }
      if (taps == 1 && listener.isInstant(tapX, tapY)) {
        endTaps();
        return;
      }
    } else if (taps == TAPS[most - 2].length) {
      endTaps();
      return;
    }
    listener.later(pause());
  }

  private long pause() {
    long usual = BETWEEN_TAPS_MS[slow];
    // A whole hand needs longer to land again than one finger, and longer still after some taps.
    // Otherwise four taps become two times two.
    return tapFingers == 1 && taps == 2 && slow == 0 ? THIRD_TAP_MS
        : tapFingers >= 3 ? usual + (taps >= 2 ? 260 : 170) : usual;
  }

  private void endTaps() {
    int count = taps;
    boolean known = heard;
    taps = 0;
    heard = false;
    if (tapFingers == 1) {
      if (count == 1) {
        singleAt = tapped;
        if (!known) {
          listener.onTap(tapX, tapY);
        }
      } else {
        gesture(count == 2 ? AccessibilityService.GESTURE_DOUBLE_TAP : ONE_FINGER_THREE_TAPS);
      }
      return;
    }
    if (tapFingers == 4 && count == 1) {
      gesture(tapY < height / 2 ? FOUR_FINGERS_TAP_TOP : FOUR_FINGERS_TAP_BOTTOM);
      return;
    }
    gesture(TAPS[tapFingers - 2][count - 1]);
  }
}
