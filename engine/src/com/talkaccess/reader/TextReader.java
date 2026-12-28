/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Reads Arabic and English text from the picture of the screen, on the phone itself. The recognizer
 * is large, so the phone loads it only when the user wants it, and the app stays small.
 */
public final class TextReader {

  /** A line of text and its place on the screen. */
  static final class Line {
    final String text;
    final Rect place;

    Line(String text, Rect place) {
      this.text = text;
      this.place = place;
    }
  }

  interface Listener {
    /**
     * @param lines what was found, or null when it was not possible
     * @param error why not
     */
    void onLines(List<Line> lines, String error);
  }

  interface Progress {
    void onProgress(int percent);

    /** @param error null when everything is ready */
    void onEnd(String error);
  }

  private static final String PAGE =
      "https://github.com/Ibrahim053/talk-access-releases/releases/download/ocr-";

  private static final int LEAST_CONFIDENCE = 35;

  /** The letters of small items are too small for the recognizer. */
  private static final int SMALL_HEIGHT = 200;

  /** It needs much memory, so it does not stay loaded. */
  private static final long KEEP_MS = 60_000;

  private static final int ATTEMPTS = 5;

  /** Where the parts of the recognizer are. */
  private static volatile File home;

  private final AccessibilityService service;
  private final Curtain curtain;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable release = () -> onWorker(this::closeRecognizer);

  private TessBaseAPI recognizer;
  private boolean loading;

  // From the list that the build has put into the app.
  private String key = "";
  private String abi = "";
  private String checksum = "";
  private long size;

  TextReader(AccessibilityService service, Curtain curtain) {
    this.service = service;
    this.curtain = curtain;
    readList();
    home = new File(service.getNoBackupFilesDir(), "ocr-" + key);
  }

  /** Called by the library in place of System.loadLibrary. */
  @SuppressLint("UnsafeDynamicallyLoadedCode")
  public static void load(String name) {
    File common = new File(home, "libc++_shared.so");
    if (common.isFile()) {
      System.load(common.getPath());
    }
    System.load(new File(home, "lib" + name + ".so").getPath());
  }

  private void readList() {
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(service.getAssets().open("ocr.txt")))) {
      String first = reader.readLine();
      List<String[]> packs = new ArrayList<>();
      for (String line = reader.readLine(); line != null; line = reader.readLine()) {
        packs.add(line.split(" "));
      }
      for (String wanted : android.os.Build.SUPPORTED_ABIS) {
        for (String[] pack : packs) {
          if (pack.length == 3 && pack[0].equals(wanted) && abi.isEmpty()) {
            abi = pack[0];
            checksum = pack[1];
            size = Long.parseLong(pack[2]);
          }
        }
      }
      key = first == null ? "" : first;
    } catch (IOException | NumberFormatException e) {
      abi = "";
    }
  }

  /** Only Android 11 and later lets a reader look at the picture of the screen. */
  boolean isSupported() {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !abi.isEmpty();
  }

  boolean isReady() {
    return new File(home, "ready").isFile();
  }

  int megabytes() {
    return (int) Math.max(1, Math.round(size / 1_000_000.0));
  }

  boolean isLoading() {
    return loading;
  }

  // ---------------------------------------------------------------- loading the parts

  void download(Progress progress) {
    if (loading) {
      return;
    }
    loading = true;
    onWorker(
        () -> {
          String error = null;
          try {
            install(progress);
          } catch (IOException | RuntimeException e) {
            error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
          }
          String result = error;
          main.post(
              () -> {
                loading = false;
                progress.onEnd(result);
              });
        });
  }

  private void install(Progress progress) throws IOException {
    String name = "ocr-" + abi + ".zip";
    File pack = new File(service.getCacheDir(), key + "-" + name);
    String address = Updater.isTest(service) ? Updater.TEST_PLACE + name : PAGE + key + "/" + name;
    int[] told = new int[1];
    for (int attempt = 1; pack.length() < size; attempt++) {
      try {
        Updater.loadPart(
            address, pack, size,
            percent -> {
              if (percent >= told[0] + 25 && percent < 100) {
                told[0] = percent;
                main.post(() -> progress.onProgress(percent));
              }
            });
      } catch (IOException e) {
        if (attempt >= ATTEMPTS) {
          throw e;
        }
        android.os.SystemClock.sleep(1500L * attempt);
      }
      if (attempt >= ATTEMPTS && pack.length() < size) {
        throw new IOException("size");
      }
    }
    if (!checksum.equals(checksumOf(pack))) {
      pack.delete();
      // Code from somebody else must never run.
      throw new IOException("checksum");
    }
    deleteOld();
    unpack(pack, home);
    pack.delete();
    if (!new File(home, "ready").createNewFile()) {
      throw new IOException("ready");
    }
  }

  private void deleteOld() {
    File[] all = service.getNoBackupFilesDir().listFiles();
    for (int i = 0; all != null && i < all.length; i++) {
      if (all[i].getName().startsWith("ocr-")) {
        delete(all[i]);
      }
    }
  }

  private static void delete(File file) {
    File[] inside = file.listFiles();
    for (int i = 0; inside != null && i < inside.length; i++) {
      delete(inside[i]);
    }
    file.delete();
  }

  private static String checksumOf(File file) throws IOException {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      try (InputStream input = new DigestInputStream(new FileInputStream(file), digest)) {
        byte[] buffer = new byte[64 * 1024];
        while (input.read(buffer) >= 0) {
          // Reading is enough.
        }
      }
      StringBuilder text = new StringBuilder();
      for (byte part : digest.digest()) {
        text.append(String.format("%02x", part & 0xFF));
      }
      return text.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IOException(e);
    }
  }

  private static void unpack(File pack, File target) throws IOException {
    String inside = target.getCanonicalPath() + File.separator;
    try (ZipInputStream input = new ZipInputStream(new FileInputStream(pack))) {
      byte[] buffer = new byte[64 * 1024];
      for (ZipEntry entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
        File file = new File(target, entry.getName());
        if (!file.getCanonicalPath().startsWith(inside)) {
          throw new IOException("path");
        }
        file.getParentFile().mkdirs();
        try (OutputStream output = new FileOutputStream(file)) {
          for (int count = input.read(buffer); count >= 0; count = input.read(buffer)) {
            output.write(buffer, 0, count);
          }
        }
        file.setReadOnly();
      }
    }
  }

  // ---------------------------------------------------------------- reading

  /** Reads the whole screen, or only the area. */
  void read(Rect area, Listener listener) {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      main.post(() -> read(area, listener));
      return;
    }
    if (!curtain.isOn()) {
      take(area, listener);
      return;
    }
    // The picture would be black.
    curtain.lift();
    main.postDelayed(
        () ->
            take(
                area,
                (lines, error) -> {
                  curtain.putBack(0);
                  listener.onLines(lines, error);
                }),
        200);
  }

  @TargetApi(Build.VERSION_CODES.R)
  private void take(Rect area, Listener listener) {
    service.takeScreenshot(
        Display.DEFAULT_DISPLAY,
        worker,
        new AccessibilityService.TakeScreenshotCallback() {
          @Override
          public void onSuccess(AccessibilityService.ScreenshotResult shot) {
            // This runs on the worker already.
            main.removeCallbacks(release);
            List<Line> lines = null;
            String error = "";
            try {
              Bitmap picture =
                  Bitmap.wrapHardwareBuffer(shot.getHardwareBuffer(), shot.getColorSpace());
              lines = recognize(picture, area);
            } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError e) {
              error = String.valueOf(e.getMessage());
            } finally {
              shot.getHardwareBuffer().close();
            }
            List<Line> result = lines;
            String problem = error;
            main.post(() -> listener.onLines(result, problem));
            main.postDelayed(release, KEEP_MS);
          }

          @Override
          public void onFailure(int code) {
            // 4: the app does not allow pictures of its window.
            main.post(
                () ->
                    listener.onLines(
                        null,
                        code == 4 ? service.getString(R.string.ocr_secret) : String.valueOf(code)));
          }
        });
  }

  void close() {
    main.removeCallbacksAndMessages(null);
    onWorker(this::closeRecognizer);
    worker.shutdown();
  }

  private void onWorker(Runnable task) {
    if (!worker.isShutdown()) {
      worker.execute(task);
    }
  }

  private void closeRecognizer() {
    if (recognizer != null) {
      recognizer.recycle();
      recognizer = null;
    }
  }

  private List<Line> recognize(Bitmap screen, Rect area) throws IOException {
    if (screen == null) {
      throw new IOException("picture");
    }
    Bitmap picture = screen.copy(Bitmap.Config.ARGB_8888, false);
    int left = 0;
    int top = 0;
    int scale = 1;
    if (area != null) {
      Rect inside = new Rect(area);
      if (!inside.intersect(0, 0, picture.getWidth(), picture.getHeight())) {
        return new ArrayList<>();
      }
      left = inside.left;
      top = inside.top;
      picture = Bitmap.createBitmap(picture, left, top, inside.width(), inside.height());
      if (inside.height() < SMALL_HEIGHT) {
        scale = 2;
        picture =
            Bitmap.createScaledBitmap(
                picture, picture.getWidth() * scale, picture.getHeight() * scale, true);
      }
    }
    if (recognizer == null) {
      recognizer = open();
    }
    recognizer.setImage(picture);
    List<Line> lines = new ArrayList<>();
    if (recognizer.getUTF8Text() != null) {
      ResultIterator iterator = recognizer.getResultIterator();
      if (iterator != null) {
        int level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE;
        iterator.begin();
        do {
          String text = Nodes.clean(iterator.getUTF8Text(level));
          if (!text.isEmpty() && iterator.confidence(level) >= LEAST_CONFIDENCE) {
            Rect place = iterator.getBoundingRect(level);
            place.set(
                place.left / scale + left,
                place.top / scale + top,
                place.right / scale + left,
                place.bottom / scale + top);
            lines.add(new Line(text, place));
          }
        } while (iterator.next(level));
        iterator.delete();
      }
    }
    recognizer.clear();
    return lines;
  }

  private static TessBaseAPI open() throws IOException {
    TessBaseAPI created = new TessBaseAPI();
    if (!created.init(home.getPath(), "ara+eng", TessBaseAPI.OEM_LSTM_ONLY)) {
      created.recycle();
      throw new IOException("init");
    }
    created.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
    return created;
  }
}
