/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

/** What the camera sees without any help from the internet: a color, and how bright it is. */
final class Sight {

  /** The places in the array color_names. */
  static final int BLACK = 0;
  static final int WHITE = 4;
  static final int RED = 5;
  static final int ORANGE = 6;
  static final int YELLOW = 7;
  static final int GREEN = 8;
  static final int TURQUOISE = 9;
  static final int BLUE = 10;
  static final int PURPLE = 11;
  static final int PINK = 12;
  static final int BROWN = 13;
  static final int BEIGE = 14;

  /** From here on a color has a light or a deep shade. */
  static final int LIGHT = 100;

  static final int DEEP = 200;

  private Sight() {}

  /** The mean of the middle part of the picture, as 0xRRGGBB. */
  static int middle(int[] pixels, int width, int height) {
    long red = 0;
    long green = 0;
    long blue = 0;
    int count = 0;
    for (int y = height * 3 / 8; y < height * 5 / 8; y++) {
      for (int x = width * 3 / 8; x < width * 5 / 8; x++) {
        int pixel = pixels[y * width + x];
        red += pixel >> 16 & 255;
        green += pixel >> 8 & 255;
        blue += pixel & 255;
        count++;
      }
    }
    return count == 0 ? 0
        : (int) (red / count) << 16 | (int) (green / count) << 8 | (int) (blue / count);
  }

  /** How bright the whole picture is, from 0 to 1. */
  static double brightness(int[] pixels) {
    double sum = 0;
    for (int pixel : pixels) {
      sum += 0.299 * (pixel >> 16 & 255) + 0.587 * (pixel >> 8 & 255) + 0.114 * (pixel & 255);
    }
    return pixels.length == 0 ? 0 : sum / pixels.length / 255;
  }

  /** The number of the color, with LIGHT or DEEP added for its shade. */
  static int color(int rgb) {
    double red = (rgb >> 16 & 255) / 255.0;
    double green = (rgb >> 8 & 255) / 255.0;
    double blue = (rgb & 255) / 255.0;
    double most = Math.max(red, Math.max(green, blue));
    double least = Math.min(red, Math.min(green, blue));
    double range = most - least;
    double strength = most == 0 ? 0 : range / most;
    if (most < 0.16) {
      return BLACK;
    }
    if (strength < 0.14 || strength < 0.2 && most > 0.85) {
      return most < 0.35 ? 1 : most < 0.6 ? 2 : most < 0.82 ? 3 : WHITE;
    }
    double hue =
        most == red ? 60 * ((green - blue) / range)
            : most == green ? 60 * (2 + (blue - red) / range) : 60 * (4 + (red - green) / range);
    hue = hue < 0 ? hue + 360 : hue;
    boolean pale = strength < 0.5 && most > 0.6;
    boolean deep = most < 0.45;
    int kind;
    if (hue < 14 || hue >= 345) {
      kind = pale ? PINK : RED;
    } else if (hue < 55 && strength < 0.42 && most > 0.6) {
      return BEIGE;
    } else if (hue < 42 && strength < 0.6 && most < 0.85) {
      kind = BROWN;
    } else if (hue < 42) {
      // Brown is a dark orange, and the eye gives it its own name.
      kind = most < 0.68 ? BROWN : ORANGE;
    } else if (hue < 68) {
      kind = YELLOW;
    } else if (hue < 160) {
      kind = GREEN;
    } else if (hue < 190) {
      kind = TURQUOISE;
    } else if (hue < 255) {
      kind = BLUE;
    } else if (hue < 295) {
      kind = PURPLE;
    } else {
      kind = PINK;
    }
    if (kind == PINK && pale && (hue < 14 || hue >= 345)) {
      return PINK;
    }
    return kind + (deep ? DEEP : pale ? LIGHT : 0);
  }

  /**
   * How much light there is, as photographers count it: each step is twice as much. The camera makes
   * dark places brighter by itself, so the picture alone does not tell it.
   */
  static double light(double brightness, long exposureNs, int sensitivity, float aperture) {
    if (exposureNs <= 0 || sensitivity <= 0) {
      // This camera does not tell how it looks.
      return -2 + 14 * brightness;
    }
    double opening = aperture <= 0 ? 1.8 : aperture;
    double base = log2(opening * opening / (exposureNs / 1e9)) - log2(sensitivity / 100.0);
    // Pictures are stored with a curve. The middle gray of a right picture is about 0.46.
    return base + 2.2 * log2(Math.max(0.01, brightness) / 0.46);
  }

  private static double log2(double value) {
    return Math.log(value) / Math.log(2);
  }

  /** The place in the array light_names. */
  static int level(double light) {
    return light < 0.5 ? 0 : light < 4 ? 1 : light < 8 ? 2 : light < 11.5 ? 3 : 4;
  }

  /** A short tone. More light is a higher tone. */
  static short[] tone(double light, int rate) {
    double pitch = 180 * Math.pow(2, Math.max(0, Math.min(14, light + 1)) / 3.5);
    short[] wave = new short[rate / 11];
    for (int i = 0; i < wave.length; i++) {
      // Soft at both ends, so that it does not click.
      double soft = Math.min(1, Math.min(i, wave.length - 1 - i) / (rate / 200.0));
      wave[i] = (short) (9000 * soft * Math.sin(2 * Math.PI * pitch * i / rate));
    }
    return wave;
  }
}
