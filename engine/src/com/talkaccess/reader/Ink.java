/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Knows letters that a finger draws, all on the phone. Each letter is kept as a few lines. What was
 * drawn is made of the same number of points and compared with them, so the order and the direction
 * of the lines do not count. Dots are counted on their own, because Arabic letters live from them.
 */
final class Ink {

  static final int SMALL = 0;
  static final int LARGE = 1;
  static final int DIGITS = 2;
  static final int MARKS = 3;
  static final int ARABIC = 4;

  private static final int POINTS = 40;

  /** Lines in a square of 100. "a" goes on in a curve, and "|" lifts the finger. */
  private static final String[] SMALL_ONES = {
    "a:80,20 40,8 10,45 35,90 75,60 80,20 82,92 100,95", "a:75,30 40,15 12,55 40,92 75,70 75,25 80,95",
    "b:15,0 15,100 15,60 50,42 75,70 50,98 15,92", "b:15,0 15,95 50,98 72,70 48,45 15,62",
    "c:80,20 45,5 10,50 45,95 80,82", "d:75,60 45,42 12,72 45,98 75,85 75,0 75,100",
    "d:75,0 75,100 40,98 12,72 45,45 75,58", "e:12,52 82,50 70,15 40,5 10,50 40,96 82,82",
    "f:75,8 50,0 35,25 35,100|10,42 65,42", "f:75,8 50,2 38,25 38,100 38,42 10,42 65,42",
    "g:72,15 40,5 12,32 40,60 72,40 74,10 72,85 40,100 10,88",
    "h:15,0 15,100 15,65 45,45 68,62 70,100", "i:50,0 50,100", "j:60,0 60,80 40,100 15,90",
    "k:15,0 15,100|70,40 15,70 75,100", "k:15,0 15,100 15,70 65,40 25,66 75,100",
    "l:50,0 50,100 75,98", "l:20,60 60,25 45,0 30,30 32,85 60,100 80,85",
    "m:8,100 8,15 30,12 46,40 46,100 46,35 70,12 90,38 92,100",
    "n:15,100 15,12 15,45 48,12 76,38 78,100", "o:50,5 12,48 50,95 88,50 50,5",
    "p:15,100 15,5 50,5 72,30 48,55 15,48", "q:72,30 42,5 12,30 42,58 72,40 72,5 72,100",
    "r:25,100 25,15 25,50 50,20 80,18", "s:78,15 45,3 18,25 50,48 80,72 48,98 15,85",
    "t:45,0 45,80 62,98 82,90|15,32 80,32", "t:50,0 50,100|15,30 85,30",
    "u:12,5 15,75 42,95 75,72 78,5 80,98", "u:12,5 15,75 45,96 78,75 82,5",
    "v:10,3 50,97 90,3", "w:3,5 25,95 50,30 75,95 97,5", "x:12,5 88,95|88,5 12,95",
    "y:12,0 15,35 42,52 72,35 74,0 72,82 45,100 12,90", "y:12,0 48,52|88,0 25,100",
    "z:12,8 86,8 12,92 88,92"
  };

  private static final String[] LARGE_ONES = {
    "A:5,100 50,0 95,100|22,64 78,64", "A:5,100 50,0 95,100 78,64 22,64",
    "B:15,0 15,100|15,0 60,3 66,30 50,47 15,48 65,52 78,75 60,98 15,100",
    "B:15,100 15,0 62,4 62,42 15,48 75,58 70,95 15,100",
    "C:85,18 50,2 10,50 50,98 88,82", "D:15,0 15,100|15,0 65,8 85,50 65,92 15,100",
    "D:15,100 15,0 65,8 85,50 65,92 15,100",
    "E:80,2 15,2 15,98 82,98|15,50 70,50", "E:78,12 45,2 22,25 50,48 20,72 48,98 82,86",
    "F:80,2 15,2 15,100|15,48 66,48", "G:85,18 48,2 10,50 48,98 84,80 86,52 55,52",
    "H:12,0 12,100|88,0 88,100|12,50 88,50", "I:50,0 50,100", "I:20,0 80,0|50,0 50,100|20,100 80,100",
    "J:72,0 72,75 45,100 15,82", "K:15,0 15,100|82,0 15,55 85,100", "L:18,0 18,98 80,98",
    "M:5,100 10,0 50,65 90,0 95,100", "N:12,100 12,0 86,100 86,0", "O:50,2 8,50 50,98 92,50 50,2",
    "P:15,100 15,0 65,4 72,30 58,52 15,52", "Q:50,2 8,50 50,98 92,50 50,2|60,68 95,102",
    "R:15,100 15,0 65,4 70,28 55,48 15,50 82,100", "S:80,15 45,2 16,25 50,48 82,74 48,98 14,85",
    "T:8,2 92,2|50,2 50,100", "U:12,0 14,72 50,98 86,72 88,0", "V:8,0 50,100 92,0",
    "W:2,0 25,100 50,30 75,100 98,0", "X:10,0 90,100|90,0 10,100",
    "Y:8,0 50,50 92,0|50,50 50,100", "Z:10,2 90,2 10,98 92,98"
  };

  private static final String[] DIGIT_ONES = {
    "0:50,2 18,50 50,98 82,50 50,2", "1:50,0 50,100", "1:25,25 52,0 52,100",
    "2:15,25 45,2 78,25 60,55 12,96 86,96", "3:18,10 55,2 75,24 42,46 80,72 50,98 14,86",
    "3:15,3 80,3 42,42 80,72 50,98 14,86",
    "4:58,0 10,65 88,65|62,38 62,100", "4:15,0 15,50 80,50|75,0 75,100", "4:65,100 65,0 10,68 90,68",
    "5:80,2 22,2 18,42 55,38 82,68 55,98 14,86", "5:22,2 18,42 55,38 82,68 55,98 14,86|22,2 82,2",
    "6:70,3 30,35 18,72 48,98 76,74 50,50 22,66", "7:12,3 86,3 40,100", "7:12,3 86,3 40,100|30,50 75,50",
    "8:75,18 48,2 24,22 50,46 80,74 50,98 20,74 48,46 75,18",
    "9:74,28 48,2 22,26 46,50 74,32 74,10 66,100", "9:74,25 46,2 20,28 46,52 74,30 72,70 45,98 20,90"
  };

  /** The digits as they are written in Arabic. */
  private static final String[] ARABIC_DIGITS = {
    "1:45,0 55,100", "2:15,5 35,20 75,15 80,2|18,5 32,100", "2:80,2 70,18 20,10 30,100",
    "3:10,2 22,20 42,18 50,3 60,20 82,16 88,2|12,5 28,100", "3:88,2 78,18 52,4 40,18 14,6 26,100",
    "4:80,2 32,22 62,42 22,70 80,98", "5:50,5 14,55 50,96 86,55 50,5", "6:15,5 80,5 80,100",
    "6:15,3 50,8 80,3 80,100", "7:10,2 50,98 90,2", "8:10,98 50,2 90,98",
    "9:75,30 48,4 24,28 48,50 76,34 78,100"
  };

  private static final String[] MARK_ONES = {
    "?:18,25 48,2 80,25 50,50 50,75", "\u061f:82,25 52,2 20,25 50,50 50,75", "!:50,0 50,75",
    "/:85,0 15,100", "\\:15,0 85,100", "-:0,50 100,50", "+:50,5 50,95|5,50 95,50",
    "=:5,35 95,35|5,65 95,65", "(:65,0 32,50 65,100", "):35,0 68,50 35,100",
    ",:55,0 50,60 25,100", "@:65,40 40,38 38,65 66,60 68,36 85,62 92,30 50,2 6,50 48,98 90,85",
    "#:35,2 25,98|75,2 65,98|5,35 95,35|5,68 95,68", "*:50,0 50,100|8,25 92,75|92,25 8,75",
    "%:88,2 12,98|20,8 8,20 20,32 32,20 20,8|80,68 68,80 80,92 92,80 80,68",
    "&:85,95 25,25 45,2 62,20 15,72 40,98 85,62"
  };

  /** Without their dots. The names are only for the table below. */
  private static final String[] ARABIC_ONES = {
    "alef:50,0 50,100", "beh:95,25 92,62 50,75 8,62 5,25", "beh:95,30 85,68 15,68 5,30",
    "hah:15,18 45,5 85,14 40,40 22,68 45,95 88,92", "hah:12,10 85,12 35,42 25,72 50,96 90,90",
    "dal:35,5 78,50 70,80 15,82", "dal:45,0 80,60 15,75",
    "reh:75,5 72,55 45,85 8,98", "reh:70,0 78,40 50,80 10,95",
    "seen:98,20 95,45 82,45 80,22 78,45 64,46 62,20 58,72 30,88 5,68 6,42",
    "seen:98,20 90,48 80,22 72,48 62,20 60,70 32,90 6,70 5,42",
    "sad:62,45 80,18 98,30 92,48 62,48 56,28 54,72 30,90 5,70 6,45",
    "tah:25,72 50,40 88,50 82,74 8,76|35,0 34,74", "tah:35,0 35,74 60,40 90,55 80,75 8,76",
    "ain:78,18 50,4 30,20 48,36 78,34 28,55 25,85 55,98 88,90",
    "feh:75,38 92,18 78,4 62,20 76,38 92,34 88,68 45,76 8,66 5,42",
    "qaf:65,40 82,18 68,2 52,18 64,38 84,36 80,75 45,96 12,78 10,48",
    "kaf:90,0 90,68 50,78 10,70 8,45|62,28 42,34 58,44 38,54", "kaf:85,2 35,28 85,55 78,75 8,75",
    "lam:78,0 78,70 45,95 14,75 14,45", "meem:80,25 62,8 48,24 62,40 82,28 45,36 40,100",
    "meem:55,15 75,28 60,45 42,30 55,15 30,32 28,100", "noon:92,20 88,68 50,92 12,68 8,20",
    "heh:52,5 15,55 50,92 86,58 52,5", "heh:30,10 80,60 45,85 18,55 60,20",
    "waw:75,35 60,8 38,24 55,46 76,38 70,72 15,98", "yeh:88,18 58,10 50,36 82,52 70,82 30,88 8,62",
    "yeh:90,15 60,20 80,50 55,80 15,75 8,50",
    "hamza:75,20 45,10 30,32 70,42 15,62", "lamalef:85,0 45,78 15,72 30,50 60,85|20,0 65,70",
    "lamalef:15,0 60,75 85,0|60,75 25,88 40,60"
  };

  /** A body, its dots above and its dots below. */
  private static final String[] ARABIC_LETTERS = {
    "alef00:\u0627", "beh01:\u0628", "beh20:\u062a", "beh30:\u062b", "beh10:\u0646", "beh02:\u064a",
    "hah01:\u062c", "hah00:\u062d", "hah10:\u062e", "hah03:\u0686", "dal00:\u062f", "dal10:\u0630",
    "reh00:\u0631", "reh10:\u0632", "reh30:\u0698", "seen00:\u0633", "seen30:\u0634",
    "sad00:\u0635", "sad10:\u0636", "tah00:\u0637", "tah10:\u0638", "ain00:\u0639", "ain10:\u063a",
    "feh10:\u0641", "feh20:\u0642", "feh30:\u06a4", "qaf20:\u0642", "qaf10:\u0641", "kaf00:\u0643",
    "lam00:\u0644", "meem00:\u0645", "noon10:\u0646", "noon20:\u062a", "noon01:\u0628",
    "noon30:\u062b", "heh00:\u0647", "heh20:\u0629", "waw00:\u0648", "yeh02:\u064a", "yeh00:\u0649",
    "hamza00:\u0621", "lamalef00:\u0644\u0627"
  };

  private static final class Shape {
    final String name;
    final float[][] points;

    /** How wide it is for its height. */
    final float form;

    Shape(String name, float[][] points, float form) {
      this.name = name;
      this.points = points;
      this.form = form;
    }
  }

  private static final Map<Integer, List<Shape>> KNOWN = new HashMap<>();

  private Ink() {}

  private static synchronized List<Shape> shapes(int kind) {
    List<Shape> shapes = KNOWN.get(kind);
    if (shapes == null) {
      shapes = new ArrayList<>();
      if (kind == ARABIC) {
        read(ARABIC_ONES, shapes);
      } else if (kind == MARKS) {
        read(MARK_ONES, shapes);
      } else if (kind == DIGITS) {
        read(DIGIT_ONES, shapes);
      } else if (kind == DIGITS + 10) {
        read(ARABIC_DIGITS, shapes);
      } else {
        read(kind == LARGE ? LARGE_ONES : SMALL_ONES, shapes);
      }
      KNOWN.put(kind, shapes);
    }
    return shapes;
  }

  private static void read(String[] texts, List<Shape> shapes) {
    for (String text : texts) {
      int mark = text.indexOf(':', 1);
      List<List<float[]>> strokes = new ArrayList<>();
      for (String line : text.substring(mark + 1).split("\\|")) {
        List<float[]> stroke = new ArrayList<>();
        for (String point : line.split(" ")) {
          String[] two = point.split(",");
          stroke.add(new float[] {Float.parseFloat(two[0]), Float.parseFloat(two[1])});
        }
        strokes.add(curve(stroke));
      }
      shapes.add(new Shape(text.substring(0, mark), cloud(strokes), form(strokes)));
    }
  }

  /** A hand makes no corners between the points, but it does not cut them off either. */
  static List<float[]> curve(List<float[]> corners) {
    if (corners.size() < 4) {
      return corners;
    }
    List<float[]> smooth = new ArrayList<>();
    for (int i = 0; i + 1 < corners.size(); i++) {
      float[] a = corners.get(Math.max(0, i - 1));
      float[] b = corners.get(i);
      float[] c = corners.get(i + 1);
      float[] d = corners.get(Math.min(corners.size() - 1, i + 2));
      for (int j = 0; j < 6; j++) {
        float t = j / 6f;
        float[] point = new float[2];
        for (int k = 0; k < 2; k++) {
          float from = 0.35f * (c[k] - a[k]);
          float to = 0.35f * (d[k] - b[k]);
          point[k] = (2 * t * t * t - 3 * t * t + 1) * b[k] + (t * t * t - 2 * t * t + t) * from
              + (-2 * t * t * t + 3 * t * t) * c[k] + (t * t * t - t * t) * to;
        }
        smooth.add(point);
      }
    }
    smooth.add(corners.get(corners.size() - 1));
    return smooth;
  }

  // ---------------------------------------------------------------- measuring

  /** left, top, right, bottom */
  private static float[] frame(List<List<float[]>> strokes) {
    float[] frame = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
    for (List<float[]> stroke : strokes) {
      for (float[] point : stroke) {
        frame[0] = Math.min(frame[0], point[0]);
        frame[1] = Math.min(frame[1], point[1]);
        frame[2] = Math.max(frame[2], point[0]);
        frame[3] = Math.max(frame[3], point[1]);
      }
    }
    return frame;
  }

  private static float form(List<List<float[]>> strokes) {
    float[] frame = frame(strokes);
    float wide = frame[2] - frame[0];
    float high = frame[3] - frame[1];
    return (float) Math.atan2(wide, Math.max(high, 0.001f));
  }

  private static float length(List<float[]> stroke) {
    float length = 0;
    for (int i = 1; i < stroke.size(); i++) {
      length += away(stroke.get(i - 1), stroke.get(i));
    }
    return length;
  }

  private static float away(float[] a, float[] b) {
    return (float) Math.hypot(a[0] - b[0], a[1] - b[1]);
  }

  /** The same number of points for everything, with the same space between them. */
  private static float[][] cloud(List<List<float[]>> strokes) {
    float all = 0;
    for (List<float[]> stroke : strokes) {
      all += length(stroke);
    }
    float step = all / (POINTS - 1);
    List<float[]> points = new ArrayList<>();
    float since = 0;
    for (List<float[]> stroke : strokes) {
      float[] last = stroke.get(0);
      if (points.isEmpty()) {
        points.add(last);
      }
      for (int i = 1; i < stroke.size(); i++) {
        float[] next = stroke.get(i);
        float way = away(last, next);
        while (way > 0 && since + way >= step && points.size() < POINTS) {
          float part = (step - since) / way;
          last = new float[] {
            last[0] + part * (next[0] - last[0]), last[1] + part * (next[1] - last[1])
          };
          points.add(last);
          way = away(last, next);
          since = 0;
        }
        since += way;
        last = next;
      }
    }
    while (points.size() < POINTS) {
      points.add(points.get(points.size() - 1));
    }
    float[] frame = frame(strokes);
    float size = Math.max(0.001f, Math.max(frame[2] - frame[0], frame[3] - frame[1]));
    float x = 0;
    float y = 0;
    for (float[] point : points) {
      x += point[0] / POINTS;
      y += point[1] / POINTS;
    }
    float[][] cloud = new float[POINTS][];
    for (int i = 0; i < POINTS; i++) {
      cloud[i] = new float[] {(points.get(i)[0] - x) / size, (points.get(i)[1] - y) / size};
    }
    return cloud;
  }

  /** How different two clouds are. Each point finds its closest free one. */
  private static float differ(float[][] one, float[][] two, float limit) {
    float best = limit;
    for (int start = 0; start < POINTS; start += 5) {
      best = Math.min(best, match(one, two, start, best));
      best = Math.min(best, match(two, one, start, best));
    }
    return best;
  }

  private static float match(float[][] one, float[][] two, int start, float limit) {
    boolean[] used = new boolean[POINTS];
    float sum = 0;
    for (int n = 0; n < POINTS; n++) {
      float[] point = one[(start + n) % POINTS];
      int closest = -1;
      float least = Float.MAX_VALUE;
      for (int i = 0; i < POINTS; i++) {
        if (!used[i]) {
          float x = point[0] - two[i][0];
          float y = point[1] - two[i][1];
          float now = x * x + y * y;
          if (now < least) {
            least = now;
            closest = i;
          }
        }
      }
      used[closest] = true;
      sum += (1 - (float) n / POINTS) * (float) Math.sqrt(least);
      if (sum >= limit) {
        return limit;
      }
    }
    return sum;
  }

  // ---------------------------------------------------------------- knowing

  /**
   * What the lines can be, with the best one first.
   *
   * @param arabicDigits whether the digits can also be the ones of Arabic
   */
  static List<String> find(List<List<float[]>> drawn, int kind, boolean arabicDigits) {
    List<List<float[]>> body = new ArrayList<>();
    List<List<float[]>> dots = new ArrayList<>();
    float longest = 0;
    float[] frame = frame(drawn);
    float size = Math.max(frame[2] - frame[0], frame[3] - frame[1]);
    for (List<float[]> stroke : drawn) {
      longest = Math.max(longest, length(stroke));
    }
    for (List<float[]> stroke : drawn) {
      boolean small = length(stroke) < Math.min(0.22f * size, 0.3f * longest);
      (small || longest < 0.35f ? dots : body).add(stroke);
    }
    List<String> found = new ArrayList<>();
    if (body.isEmpty()) {
      if (kind == MARKS || kind == ARABIC) {
        found.add(dots.size() == 1 ? "." : dots.size() == 2 ? ":" : "\u2026");
      } else if (kind == DIGITS) {
        found.add("0");
        found.add(".");
      } else {
        found.add(".");
      }
      return found;
    }
    int above = 0;
    int below = 0;
    float[] whole = frame(body);
    float middle = (whole[1] + whole[3]) / 2;
    for (List<float[]> dot : dots) {
      float[] place = frame(java.util.Collections.singletonList(dot));
      // Two dots are often one short line.
      int count = place[2] - place[0] > 0.12f * size && dots.size() == 1 ? 2 : 1;
      if ((place[1] + place[3]) / 2 < middle) {
        above += count;
      } else {
        below += count;
      }
    }
    float[][] cloud = cloud(body);
    float form = form(body);
    Map<String, Float> scores = new HashMap<>();
    compare(scores, shapes(kind), cloud, form, "");
    if (kind == DIGITS && arabicDigits) {
      compare(scores, shapes(DIGITS + 10), cloud, form, "");
    }
    if (kind != ARABIC) {
      List<String> names = sorted(scores);
      for (String name : names) {
        if (kind == SMALL) {
          // The dot decides between an i and an l.
          boolean dotted = name.equals("i") || name.equals("j");
          if (dotted != above > 0 && (dotted || names.indexOf(name) < 2 && above > 0)
              && !(name.equals("j") && above == 0)) {
            continue;
          }
        }
        if (kind == MARKS && "?!\u061f".contains(name) && below == 0 || found.contains(name)) {
          continue;
        }
        found.add(name);
      }
      if (kind == MARKS && below == 1 && above == 1 && names.get(0).equals("-")) {
        found.add(0, "\u00f7");
      }
      if (kind == MARKS) {
        found.add(Math.min(1, found.size()), "_");
      }
      return found;
    }
    Map<String, Float> letters = new HashMap<>();
    for (String entry : ARABIC_LETTERS) {
      int mark = entry.indexOf(':');
      Float score = scores.get(entry.substring(0, mark - 2));
      int wrong = Math.abs(entry.charAt(mark - 2) - '0' - above)
          + Math.abs(entry.charAt(mark - 1) - '0' - below);
      String letter = entry.substring(mark + 1);
      float sum = score + 1.2f * wrong;
      if (!letters.containsKey(letter) || letters.get(letter) > sum) {
        letters.put(letter, sum);
      }
    }
    return sorted(letters);
  }

  private static void compare(
      Map<String, Float> scores, List<Shape> shapes, float[][] cloud, float form, String add) {
    for (Shape shape : shapes) {
      float score =
          differ(cloud, shape.points, 1000) + 1.5f * Math.abs(form - shape.form);
      Float known = scores.get(shape.name);
      if (known == null || known > score) {
        scores.put(shape.name + add, score);
      }
    }
  }

  private static List<String> sorted(Map<String, Float> scores) {
    List<String> names = new ArrayList<>(scores.keySet());
    names.sort((a, b) -> {
      int order = Float.compare(scores.get(a), scores.get(b));
      return order != 0 ? order : a.compareTo(b);
    });
    return names;
  }
}
