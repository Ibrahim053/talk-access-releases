/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The sound packs of the user. Each is a folder with files like click.ogg. They lie in the place
 * that is open before the first unlock, because the reader sounds there too.
 */
final class SoundPacks {

  private static final String[] KINDS = {".ogg", ".wav", ".mp3", ".m4a"};
  private static final int LONGEST = 1 << 20;
  private static final int MOST_FILES = 500;
  private static final int LONGEST_NAME = 40;

  /** What Jieshuo and TalkBack call their sounds, and where the reader uses each of them. */
  private static final Map<String, String> OTHERS = new HashMap<>();

  static {
    String clickable = "row button checkbox toggle radio slider dropdown tab link";
    String plain = "text image heading progress";
    String[] names = {
      "focus0", "rotor", "focus1", clickable, "focus2", "edit password", "focus3", "key",
      "focus4", plain, "click2", "done", "long_click", "hold", "long_clicked", "hold",
      "scroll_up", "scroll", "scroll_down", "scroll", "beep", "edge", "screen_off", "lock",
      "screen_on", "wake unlock", "window_state", "window", "cancel", "back",
      "focus", plain, "focus_actionable", clickable, "hyperlink", "link", "complete", "edge",
      "chime_up", "on", "chime_down", "off", "turn_on", "on", "turn_off", "off", "typo", "error",
      "scroll_tone", "scroll", "view_entered", "text", "popup_window", "popup"
    };
    for (int i = 0; i < names.length; i += 2) {
      OTHERS.put(names[i], names[i + 1]);
    }
  }

  private SoundPacks() {}

  private static File home(Context context) {
    return new File(Store.early(context).getFilesDir(), "sounds");
  }

  static List<String> all(Context context) {
    String[] names = home(context).list();
    List<String> packs = new ArrayList<>(names == null ? new ArrayList<>() : Arrays.asList(names));
    Collections.sort(packs, String.CASE_INSENSITIVE_ORDER);
    return packs;
  }

  /** The file of the sound in the pack, or null. */
  static File find(Context context, String pack, String sound) {
    if (!pack.isEmpty() && pack.equals(clean(pack))) {
      for (String kind : KINDS) {
        File file = new File(new File(home(context), pack), sound + kind);
        if (file.isFile()) {
          return file;
        }
      }
    }
    return null;
  }

  static int count(Context context, String pack) {
    int count = 0;
    for (String name : Sounds.NAMES) {
      count += find(context, pack, name) == null ? 0 : 1;
    }
    return count;
  }

  /** A name that can be a folder. */
  static String clean(String name) {
    String clean = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").trim();
    while (clean.startsWith(".")) {
      clean = clean.substring(1).trim();
    }
    return clean.length() > LONGEST_NAME ? clean.substring(0, LONGEST_NAME).trim() : clean;
  }

  /** Makes an empty pack and returns its name, which nobody has yet. */
  static String create(Context context, String wanted) {
    String base = clean(wanted);
    base = base.isEmpty() ? "1" : base;
    String name = base;
    for (int i = 2; new File(home(context), name).exists(); i++) {
      name = base + " " + i;
    }
    new File(home(context), name).mkdirs();
    return name;
  }

  static void delete(Context context, String pack) {
    File folder = new File(home(context), clean(pack));
    File[] files = folder.listFiles();
    if (files != null && !clean(pack).isEmpty()) {
      for (File file : files) {
        file.delete();
      }
      folder.delete();
    }
  }

  static void remove(Context context, String pack, String sound) {
    for (File old = find(context, pack, sound); old != null; old = find(context, pack, sound)) {
      old.delete();
    }
  }

  /** Puts a sound into the pack. The name of the file only tells its kind. */
  static void put(Context context, String pack, String sound, String file, InputStream from)
      throws IOException {
    String kind = kind(file);
    byte[] data = read(from);
    if (data == null || data.length == 0) {
      throw new IOException("size");
    }
    remove(context, pack, sound);
    File target =
        new File(new File(home(context), clean(pack)), sound + (kind == null ? ".ogg" : kind));
    try (OutputStream out = new FileOutputStream(target)) {
      out.write(data);
    }
  }

  private static String kind(String file) {
    for (String kind : KINDS) {
      if (file.toLowerCase(Locale.ROOT).endsWith(kind)) {
        return kind;
      }
    }
    return null;
  }

  /** Null when it is too long for a short sound. */
  private static byte[] read(InputStream from) throws IOException {
    ByteArrayOutputStream all = new ByteArrayOutputStream();
    byte[] part = new byte[8192];
    for (int n = from.read(part); n >= 0; n = from.read(part)) {
      all.write(part, 0, n);
      if (all.size() > LONGEST) {
        return null;
      }
    }
    return all.toByteArray();
  }

  /** Takes a pack from a zip file. Returns its name, or null when no sound in it is known. */
  static String take(Context context, String title, InputStream from) throws IOException {
    int dot = title.lastIndexOf('.');
    String pack = create(context, dot > 0 ? title.substring(0, dot) : title);
    boolean done = false;
    Map<String, byte[]> others = new HashMap<>();
    Set<String> own = new HashSet<>();
    try (ZipInputStream zip = new ZipInputStream(from)) {
      int files = 0;
      for (ZipEntry entry = zip.getNextEntry();
          entry != null && files < MOST_FILES;
          entry = zip.getNextEntry(), files++) {
        // Only the last part of the name is used, so nothing can be written elsewhere.
        String path = entry.getName().replace('\\', '/');
        String file = path.substring(path.lastIndexOf('/') + 1);
        String kind = entry.isDirectory() ? null : kind(file);
        String sound =
            kind == null
                ? "" : file.substring(0, file.length() - kind.length()).toLowerCase(Locale.ROOT);
        if (Arrays.asList(Sounds.NAMES).contains(sound)) {
          put(context, pack, sound, file, zip);
          own.add(sound);
          done = true;
        }
        if (kind != null && OTHERS.containsKey(sound) && others.size() < 100) {
          byte[] data = own.contains(sound) ? null : read(zip);
          if (data != null && data.length > 0) {
            others.put(sound + kind, data);
          }
        }
      }
    } catch (ZipException e) {
      // Android stops at a file with a dangerous name. What came before it is fine.
    } finally {
      for (Map.Entry<String, byte[]> other : others.entrySet()) {
        String file = other.getKey();
        for (String sound : OTHERS.get(file.substring(0, file.lastIndexOf('.'))).split(" ")) {
          // A sound with our own name in the same file comes first.
          if (!own.contains(sound)) {
            put(context, pack, sound, file, new ByteArrayInputStream(other.getValue()));
            done = true;
          }
        }
      }
      if (!done) {
        delete(context, pack);
      }
    }
    return done ? pack : null;
  }

  /** The pack as one file for somebody else. */
  static File share(Context context, String pack) throws IOException {
    File folder = new File(context.getCacheDir(), "shared");
    folder.mkdirs();
    File target = new File(folder, clean(pack) + ".zip");
    try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(target))) {
      for (String name : Sounds.NAMES) {
        File file = find(context, pack, name);
        if (file != null) {
          zip.putNextEntry(new ZipEntry(file.getName()));
          try (InputStream in = new FileInputStream(file)) {
            byte[] data = read(in);
            zip.write(data == null ? new byte[0] : data);
          }
          zip.closeEntry();
        }
      }
    }
    return target;
  }
}
