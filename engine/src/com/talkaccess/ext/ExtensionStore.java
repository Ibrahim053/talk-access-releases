/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** The extensions, tools and commands that are saved on the phone. */
public final class ExtensionStore {

  /** The kinds of files that Jieshuo uses. */
  public enum Kind {
    PLUGIN("plugins", ".ppk"),
    TOOL("tools", ".xpk"),
    COMMAND("commands", ".txt"),
    /** Projects that answer whole sentences of the voice assistant. */
    VOICE("voice", ".vpk");

    final String directory;
    public final String suffix;

    Kind(String directory, String suffix) {
      this.directory = directory;
      this.suffix = suffix;
    }
  }

  /** The reason why a file cannot be used, for the message to the user. */
  public enum Problem {
    NOT_EXTENSION,
    LOCKED,
    TOO_LARGE,
    FAILED
  }

  /** A file cannot be imported. */
  public static final class ImportException extends Exception {
    public final Problem problem;

    ImportException(Problem problem) {
      super(problem.name());
      this.problem = problem;
    }
  }

  /** What was imported. */
  public static final class Imported {
    public final Kind kind;
    public final String name;

    Imported(Kind kind, String name) {
      this.kind = kind;
      this.name = name;
    }
  }

  public static final String MAIN = "main.lua";
  private static final long MAX_BYTES = 200L * 1024 * 1024;
  private static final int MAX_FILES = 5000;

  private final Context context;

  public ExtensionStore(Context context) {
    this.context = context;
  }

  public File directory(Kind kind) {
    File directory = new File(new File(context.getFilesDir(), "extensions"), kind.directory);
    directory.mkdirs();
    return directory;
  }

  /** The names, sorted. */
  public List<String> list(Kind kind) {
    List<String> names = new ArrayList<>();
    File[] files = directory(kind).listFiles();
    if (files != null) {
      for (File file : files) {
        boolean ready =
            kind == Kind.COMMAND ? file.isFile() : new File(file, MAIN).isFile();
        if (ready && !file.getName().startsWith(".")) {
          names.add(file.getName());
        }
      }
    }
    Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
    int order = order();
    if (order != BY_NAME) {
      // The sorting keeps the names in order where the times are the same.
      SharedPreferences kept = ExtensionManager.preferences(context);
      Map<String, Long> times = new HashMap<>();
      for (String name : names) {
        String key = (order == BY_USE ? "used/" : "added/") + kind + "/" + name;
        long time = kept.getLong(key, 0);
        times.put(name, time == 0 && order == BY_IMPORT ? file(kind, name).lastModified() : time);
      }
      names.sort((one, two) -> Long.compare(times.get(two), times.get(one)));
    }
    return names;
  }

  public static final int BY_USE = 0;
  public static final int BY_IMPORT = 1;
  public static final int BY_NAME = 2;

  /** How the lists are sorted. */
  public int order() {
    return ExtensionManager.preferences(context).getInt("order", BY_USE);
  }

  public void setOrder(int order) {
    ExtensionManager.preferences(context).edit().putInt("order", order).apply();
  }

  /** The user has run it now. */
  void used(Kind kind, String name) {
    keep("used/" + kind + "/" + name, System.currentTimeMillis());
  }

  private void keep(String key, long time) {
    ExtensionManager.preferences(context).edit().putLong(key, time).apply();
  }

  public File file(Kind kind, String name) {
    return new File(directory(kind), name);
  }

  public boolean exists(Kind kind, String name) {
    return name != null && !name.isEmpty() && name.indexOf('/') < 0 && list(kind).contains(name);
  }

  public boolean delete(Kind kind, String name) {
    return exists(kind, name) && deleteAll(file(kind, name));
  }

  /** Returns the new name, or null when it cannot be used. */
  public String rename(Kind kind, String name, String newName) {
    String clean = cleanName(newName);
    boolean done =
        !clean.isEmpty()
            && exists(kind, name)
            && !file(kind, clean).exists()
            && file(kind, name).renameTo(file(kind, clean));
    if (done) {
      SharedPreferences kept = ExtensionManager.preferences(context);
      for (String list : new String[] {"used/", "added/"}) {
        keep(list + kind + "/" + clean, kept.getLong(list + kind + "/" + name, 0));
      }
    }
    return done ? clean : null;
  }

  public String readCommand(String name) throws IOException {
    try (InputStream input = new FileInputStream(file(Kind.COMMAND, name))) {
      return new String(readAll(input, 1024 * 1024), StandardCharsets.UTF_8);
    }
  }

  public String saveCommand(String name, String text) throws IOException {
    String clean = cleanName(name);
    if (clean.isEmpty()) {
      throw new IOException("empty name");
    }
    try (OutputStream output = new FileOutputStream(file(Kind.COMMAND, clean))) {
      output.write(text.getBytes(StandardCharsets.UTF_8));
    }
    return clean;
  }

  public String readVoice(String name) throws IOException {
    try (InputStream input = new FileInputStream(new File(file(Kind.VOICE, name), MAIN))) {
      return new String(readAll(input, 1024 * 1024), StandardCharsets.UTF_8);
    }
  }

  /** Saves the code of a project for sentences. The other files of the project stay. */
  public String saveVoice(String name, String code) throws IOException {
    String clean = cleanName(name);
    if (clean.isEmpty()) {
      throw new IOException("empty name");
    }
    File directory = file(Kind.VOICE, clean);
    directory.mkdirs();
    try (OutputStream output = new FileOutputStream(new File(directory, MAIN))) {
      output.write(code.getBytes(StandardCharsets.UTF_8));
    }
    return clean;
  }

  /** Saves a command, and never writes over another one with the same name. */
  public String saveNewCommand(String name, String text) throws IOException {
    String clean = cleanName(name);
    String free = clean;
    for (int i = 2; !clean.isEmpty() && file(Kind.COMMAND, free).exists(); i++) {
      free = clean + " " + i;
    }
    return saveCommand(free, text);
  }

  // ---------------------------------------------------------------- import

  /** Imports a file that the user picked. An extension with the same name is replaced. */
  public Imported importFile(Uri uri) throws ImportException {
    String name = displayName(uri);
    try (InputStream raw = context.getContentResolver().openInputStream(uri)) {
      if (raw == null) {
        throw new ImportException(Problem.FAILED);
      }
      Imported done = importStream(new BufferedInputStream(raw), name);
      keep("added/" + done.kind + "/" + done.name, System.currentTimeMillis());
      return done;
    } catch (IOException | SecurityException | IllegalArgumentException e) {
      throw new ImportException(Problem.FAILED);
    }
  }

  Imported importStream(BufferedInputStream input, String fileName)
      throws IOException, ImportException {
    String lower = fileName.toLowerCase(java.util.Locale.ROOT);
    int dot = fileName.lastIndexOf('.');
    String name = cleanName(dot > 0 ? fileName.substring(0, dot) : fileName);
    if (name.isEmpty()) {
      name = "extension";
    }
    input.mark(4);
    int first = input.read();
    int second = input.read();
    input.reset();
    if (first == 'P' && second == 'K') {
      Kind kind =
          lower.endsWith(".xpk")
              ? Kind.TOOL : lower.endsWith(".vpk") ? Kind.VOICE : Kind.PLUGIN;
      return new Imported(kind, importZip(input, kind, name));
    }
    byte[] bytes = readAll(input, 8 * 1024 * 1024);
    if (first == 0x1B || !isText(bytes)) {
      throw new ImportException(first == 0x1B ? Problem.LOCKED : Problem.NOT_EXTENSION);
    }
    if (lower.endsWith(".lua")) {
      File directory = file(Kind.PLUGIN, name);
      deleteAll(directory);
      directory.mkdirs();
      try (OutputStream output = new FileOutputStream(new File(directory, MAIN))) {
        output.write(bytes);
      }
      return new Imported(Kind.PLUGIN, name);
    }
    if (dot > 0 && !lower.endsWith(".txt")) {
      throw new ImportException(Problem.NOT_EXTENSION);
    }
    return new Imported(
        Kind.COMMAND, saveCommand(name, new String(bytes, StandardCharsets.UTF_8)));
  }

  private String importZip(InputStream input, Kind kind, String name)
      throws IOException, ImportException {
    File temporary = new File(directory(kind), ".import");
    deleteAll(temporary);
    if (!temporary.mkdirs()) {
      throw new IOException("cannot create a folder");
    }
    try {
      unzip(input, temporary);
      File source = temporary;
      if (!new File(source, MAIN).isFile()) {
        // Some packages have one folder around everything.
        File[] inside = temporary.listFiles();
        if (inside != null && inside.length == 1 && new File(inside[0], MAIN).isFile()) {
          source = inside[0];
        } else {
          throw new ImportException(Problem.NOT_EXTENSION);
        }
      }
      if (isLocked(new File(source, MAIN))) {
        throw new ImportException(Problem.LOCKED);
      }
      File target = file(kind, name);
      deleteAll(target);
      if (!source.renameTo(target)) {
        throw new IOException("cannot save the extension");
      }
      return name;
    } finally {
      deleteAll(temporary);
    }
  }

  private static void unzip(InputStream input, File directory)
      throws IOException, ImportException {
    String base = directory.getCanonicalPath() + File.separator;
    long total = 0;
    int count = 0;
    byte[] buffer = new byte[16384];
    ZipInputStream zip = new ZipInputStream(input);
    for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
      File file = new File(directory, entry.getName().replace('\\', '/'));
      if (!(file.getCanonicalPath() + File.separator).startsWith(base)) {
        throw new ImportException(Problem.NOT_EXTENSION);
      }
      if (++count > MAX_FILES) {
        throw new ImportException(Problem.TOO_LARGE);
      }
      if (entry.isDirectory()) {
        file.mkdirs();
        continue;
      }
      file.getParentFile().mkdirs();
      try (OutputStream output = new FileOutputStream(file)) {
        for (int read; (read = zip.read(buffer)) > 0; ) {
          total += read;
          if (total > MAX_BYTES) {
            throw new ImportException(Problem.TOO_LARGE);
          }
          output.write(buffer, 0, read);
        }
      }
    }
  }

  /** Some authors publish compiled or encrypted code. Only the readable kind can run here. */
  static boolean isLocked(File main) throws IOException {
    try (InputStream input = new FileInputStream(main)) {
      byte[] bytes = readAll(input, 8 * 1024 * 1024);
      return bytes.length > 0 && (!isText(bytes) || isEncoded(bytes));
    }
  }

  /** Protected code can also be one long word of letters that begins with this mark. */
  private static boolean isEncoded(byte[] bytes) {
    if (bytes[0] != '=') {
      return false;
    }
    int length = Math.min(bytes.length, 200);
    for (int i = 1; i < length; i++) {
      if (bytes[i] == ' ' || bytes[i] == '(') {
        return false;
      }
    }
    return true;
  }

  static boolean isText(byte[] bytes) {
    int length = Math.min(bytes.length, 4096);
    int strange = 0;
    for (int i = 0; i < length; i++) {
      int c = bytes[i] & 0xFF;
      if (c == 0) {
        return false;
      }
      if (c < 9 || (c > 13 && c < 32)) {
        strange++;
      }
    }
    return length == 0 || strange * 50 < length;
  }

  // ---------------------------------------------------------------- export

  /** Writes the extension to a package that can be shared. */
  public File export(Kind kind, String name) throws IOException {
    File directory = new File(context.getCacheDir(), "shared");
    deleteAll(directory);
    directory.mkdirs();
    File result = new File(directory, name + kind.suffix);
    File source = file(kind, name);
    if (kind == Kind.COMMAND) {
      try (InputStream input = new FileInputStream(source);
          OutputStream output = new FileOutputStream(result)) {
        output.write(readAll(input, 1024 * 1024));
      }
      return result;
    }
    try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(result))) {
      zip(source, "", zip);
    }
    return result;
  }

  private static void zip(File file, String path, ZipOutputStream zip) throws IOException {
    File[] children = file.listFiles();
    if (children == null) {
      return;
    }
    for (File child : children) {
      if (child.isDirectory()) {
        zip(child, path + child.getName() + "/", zip);
        continue;
      }
      zip.putNextEntry(new ZipEntry(path + child.getName()));
      try (InputStream input = new FileInputStream(child)) {
        byte[] buffer = new byte[16384];
        for (int read; (read = input.read(buffer)) > 0; ) {
          zip.write(buffer, 0, read);
        }
      }
      zip.closeEntry();
    }
  }

  // ---------------------------------------------------------------- helpers

  private String displayName(Uri uri) {
    if ("content".equals(uri.getScheme())) {
      try (Cursor cursor =
          context
              .getContentResolver()
              .query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
        if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
          return cursor.getString(0);
        }
      } catch (RuntimeException e) {
        // Use the address instead.
      }
    }
    String last = uri.getLastPathSegment();
    return last == null ? "extension" : last.substring(last.lastIndexOf('/') + 1);
  }

  public static String cleanName(String name) {
    String clean = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").trim();
    while (clean.startsWith(".")) {
      clean = clean.substring(1).trim();
    }
    return clean.length() > 80 ? clean.substring(0, 80).trim() : clean;
  }

  private static byte[] readAll(InputStream input, int limit) throws IOException {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    byte[] buffer = new byte[16384];
    for (int read; (read = input.read(buffer)) > 0; ) {
      output.write(buffer, 0, read);
      if (output.size() > limit) {
        throw new IOException("the file is too large");
      }
    }
    return output.toByteArray();
  }

  private static boolean deleteAll(File file) {
    File[] children = file.listFiles();
    if (children != null) {
      for (File child : children) {
        deleteAll(child);
      }
    }
    return file.delete();
  }
}
