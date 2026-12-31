/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.Date;

/** Keeps the last error in a file on the phone. Nothing is sent by itself. */
final class Errors {

  private static final String TAG = "TalkAccessCrash";
  private static final Charset UTF_8 = Charset.forName("UTF-8");

  private Errors() {}

  static void watch(Context context) {
    Context app = context.getApplicationContext();
    Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(
        (thread, error) -> {
          save(app, error, "closing");
          if (next != null) {
            next.uncaughtException(thread, error);
          }
        });
  }

  static void save(Context context, Throwable error, String what) {
    Log.e(TAG, what, error);
    String text =
        what + " " + new Date() + "\n" + Build.MANUFACTURER + " " + Build.MODEL + ", Android "
            + Build.VERSION.RELEASE + ", version " + name(context) + ", build " + version(context) + "\n"
            + Log.getStackTraceString(error);
    try (FileOutputStream output = new FileOutputStream(file(context))) {
      output.write(text.getBytes(UTF_8));
    } catch (IOException e) {
      Log.e(TAG, "cannot write", e);
    }
  }

  /** Returns the last error, or null. */
  static String read(Context context) {
    if (!file(context).exists()) {
      return null;
    }
    try (RandomAccessFile input = new RandomAccessFile(file(context), "r")) {
      byte[] bytes = new byte[(int) Math.min(input.length(), 30_000)];
      input.readFully(bytes);
      return new String(bytes, UTF_8);
    } catch (IOException e) {
      return null;
    }
  }

  @SuppressWarnings("deprecation")
  static int version(Context context) {
    try {
      return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode;
    } catch (android.content.pm.PackageManager.NameNotFoundException e) {
      return 0;
    }
  }

  /** What people call this version, such as 1.2. */
  static String name(Context context) {
    try {
      return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
    } catch (android.content.pm.PackageManager.NameNotFoundException e) {
      return "";
    }
  }

  private static File file(Context context) {
    return new File(Store.early(context).getFilesDir(), "error.txt");
  }
}
