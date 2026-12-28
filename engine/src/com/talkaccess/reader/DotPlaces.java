/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import java.util.Arrays;

/**
 * Finds which dots the fingers mean. The user lays six fingers on the screen once, and from then on
 * each finger belongs to the nearest of these places.
 */
final class DotPlaces {

  /** The places of the dots 1 to 6. */
  private final float[] x = new float[6];

  private final float[] y = new float[6];

  /** The direction that is the right side for the user, and the one that is up. */
  private float rightX = 1;

  private float rightY;
  private float upX;
  private float upY = -1;
  private boolean ready;
  private boolean away;

  boolean isReady() {
    return ready;
  }

  /** Whether the screen looks away from the user, with three fingers at each end. */
  boolean isAway() {
    return away;
  }

  void clear() {
    ready = false;
  }

  /**
   * @param turn how the phone is held against the picture on it: 0 like the picture, 1 when the
   *     right side of the picture is up, and -1 when its left side is up
   */
  boolean learn(float[] px, float[] py, int turn) {
    if (px.length != 6 || py.length != 6) {
      return false;
    }
    float[] sortedX = px.clone();
    float[] sortedY = py.clone();
    Arrays.sort(sortedX);
    Arrays.sort(sortedY);
    boolean acrossY = sortedY[3] - sortedY[2] > sortedX[3] - sortedX[2];
    // The two hands are the two groups. When they are above each other, the picture did not turn
    // with the phone.
    int side = !acrossY ? 0 : turn == 0 ? 1 : turn;
    float rx = side == 0 ? 1 : 0;
    float ry = side;
    float dx = -side;
    float dy = side == 0 ? 1 : 0;
    Integer[] order = {0, 1, 2, 3, 4, 5};
    Arrays.sort(order, (a, b) -> Float.compare(px[a] * rx + py[a] * ry, px[b] * rx + py[b] * ry));
    float alongFirst = spread(order, 0, px, py, rx, ry) + spread(order, 3, px, py, rx, ry);
    float acrossFirst = spread(order, 0, px, py, dx, dy) + spread(order, 3, px, py, dx, dy);
    away = acrossFirst > alongFirst;
    int[] finger = new int[6];
    if (away) {
      // The left hand of the user is at the right side of the screen.
      sortDown(order, 0, px, py, dx, dy);
      sortDown(order, 3, px, py, dx, dy);
      for (int i = 0; i < 3; i++) {
        finger[i] = order[3 + i];
        finger[3 + i] = order[i];
      }
    } else {
      int[] row = {2, 1, 0, 3, 4, 5};
      for (int i = 0; i < 6; i++) {
        finger[row[i]] = order[i];
      }
    }
    for (int i = 0; i < 6; i++) {
      x[i] = px[finger[i]];
      y[i] = py[finger[i]];
    }
    rightX = away ? -rx : rx;
    rightY = away ? -ry : ry;
    upX = -dx;
    upY = -dy;
    ready = true;
    return true;
  }

  private static float spread(
      Integer[] order, int from, float[] px, float[] py, float dx, float dy) {
    float least = Float.MAX_VALUE;
    float most = -Float.MAX_VALUE;
    for (int i = from; i < from + 3; i++) {
      float place = px[order[i]] * dx + py[order[i]] * dy;
      least = Math.min(least, place);
      most = Math.max(most, place);
    }
    return most - least;
  }

  private static void sortDown(
      Integer[] order, int from, float[] px, float[] py, float dx, float dy) {
    Arrays.sort(
        order, from, from + 3,
        (a, b) -> Float.compare(px[a] * dx + py[a] * dy, px[b] * dx + py[b] * dy));
  }

  /**
   * The cell of the fingers. Two fingers never mean the same dot: the one that is further away gets
   * the next free dot of its hand.
   */
  int cell(float[] px, float[] py) {
    boolean[] fingerDone = new boolean[px.length];
    int cell = 0;
    for (int round = 0; round < Math.min(6, px.length); round++) {
      float best = Float.MAX_VALUE;
      int bestFinger = -1;
      int bestDot = -1;
      for (int finger = 0; finger < px.length; finger++) {
        for (int dot = 0; dot < 6 && !fingerDone[finger]; dot++) {
          if ((cell & 1 << dot) != 0) {
            continue;
          }
          float ax = px[finger] - x[dot];
          float ay = py[finger] - y[dot];
          float distance = ax * ax + ay * ay;
          if (distance < best) {
            best = distance;
            bestFinger = finger;
            bestDot = dot;
          }
        }
      }
      fingerDone[bestFinger] = true;
      cell |= 1 << bestDot;
    }
    return cell;
  }

  /** 0 right, 1 left, 2 up, 3 down, as the user sees it. */
  int direction(float dx, float dy) {
    float right = dx * rightX + dy * rightY;
    float up = dx * upX + dy * upY;
    if (Math.abs(right) >= Math.abs(up)) {
      return right > 0 ? 0 : 1;
    }
    return up > 0 ? 2 : 3;
  }
}
