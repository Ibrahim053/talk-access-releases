/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Finds, loads and installs new versions from our public project. Android accepts them only with
 * our signature. The state is used on the main thread only.
 */
final class Updater {

  enum Stage {
    IDLE,
    CHECKING,
    NONE,
    FOUND,
    LOADING,
    NOT_ALLOWED,
    INSTALLING,
    CONFIRM,
    NOT_SAFE,
    FAILED
  }

  interface Listener {
    void onUpdate(Stage stage);
  }

  private static final String ADDRESS =
      "https://api.github.com/repos/Ibrahim053/talk-access-releases/releases?per_page=30";

  private static final String PAGE =
      "https://github.com/Ibrahim053/talk-access-releases/releases";

  /** The computer that runs the emulator. Only somebody with adb can write this setting. */
  private static final String TEST = "talk_access_test_update";

  static final String TEST_PLACE = "http://10.0.2.2:8765/";

  private static final String TAG_START = "build-";
  private static final int ATTEMPTS = 5;
  private static final Pattern NAME = Pattern.compile("\\d+(\\.\\d+)+");

  private static Updater instance;

  private final Context context;
  private final SharedPreferences stored;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();

  private Listener listener;
  private Stage stage = Stage.IDLE;
  private int build;
  private String name = "";
  private String address = "";
  private String news = "";
  private long size;
  private int percent;
  private String error = "";
  private File file;
  private Intent question;

  private Updater(Context context) {
    this.context = context;
    stored = Store.settings(context, "update");
  }

  static synchronized Updater get(Context context) {
    if (instance == null) {
      instance = new Updater(context.getApplicationContext());
    }
    return instance;
  }

  void listen(Listener listener) {
    this.listener = listener;
  }

  /** An old screen may close after the new one has opened, and must not silence it. */
  void forget(Listener old) {
    if (listener == old) {
      listener = null;
    }
  }

  /** What the button for updates says now. */
  String describe() {
    switch (stage) {
      case CHECKING:
        return context.getString(R.string.update_checking);
      case NONE:
        return context.getString(R.string.update_none, Errors.name(context));
      case FOUND:
        return context.getString(R.string.update_found, name);
      case LOADING:
        return context.getString(R.string.update_loading, percent);
      case NOT_ALLOWED:
        return context.getString(R.string.update_allow);
      case INSTALLING:
        return context.getString(R.string.update_installing);
      case CONFIRM:
        return context.getString(R.string.update_confirm);
      case NOT_SAFE:
        return context.getString(R.string.update_page);
      case FAILED:
        return context.getString(R.string.update_failed, error);
      default:
        return context.getString(R.string.update_check, Errors.name(context));
    }
  }

  /** Does the next step. The user presses the same button for all of them. */
  void next(Context from) {
    switch (stage) {
      case FOUND:
        load();
        break;
      case NOT_ALLOWED:
        install();
        break;
      case CONFIRM:
        ask(from);
        break;
      case NOT_SAFE:
        openPage(from);
        break;
      case CHECKING:
      case LOADING:
      case INSTALLING:
        set(stage);
        break;
      default:
        set(Stage.CHECKING);
        check(true, null);
    }
  }

  /** Looks for a new version without the user. Runs the task once for each new version. */
  void checkQuietly(Runnable onNew) {
    boolean locked =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
            && !((UserManager) context.getSystemService(Context.USER_SERVICE)).isUserUnlocked();
    if (!locked && (stage == Stage.IDLE || stage == Stage.NONE || stage == Stage.FAILED
        || stage == Stage.FOUND || stage == Stage.NOT_SAFE)) {
      lookAgainAfter(AFTER_ERROR_MS);
      check(false, onNew);
    }
  }

  private static final long EVERY_MS = 6L * 60 * 60 * 1000;
  private static final long AFTER_ERROR_MS = 30L * 60 * 1000;
  private static final long REMIND_MS = 24L * 60 * 60 * 1000;

  /** Whether it is time to look again. The clock also goes on while the phone sleeps. */
  boolean isDue() {
    long now = System.currentTimeMillis();
    long next = stored.getLong("next", 0);
    return isTest(context) || now >= next || next - now > EVERY_MS;
  }

  private void lookAgainAfter(long time) {
    stored.edit().putLong("next", System.currentTimeMillis() + time).apply();
  }

  /** What is new in the version that was found, or an empty text. */
  String news() {
    return build > Errors.version(context) ? news : "";
  }

  /** What people call the new version. */
  String name() {
    return name;
  }

  /** The title of a release has the name, such as 1.2. The very old ones have only a number. */
  private String nameOf(JSONObject release, int build) {
    Matcher found = NAME.matcher(release.optString("name"));
    String name = found.find() ? found.group() : String.valueOf(build);
    return release.optBoolean("prerelease")
        ? context.getString(R.string.version_test, name) : name;
  }

  private void check(boolean asked, Runnable onNew) {
    worker.execute(
        () -> {
          try {
            JSONObject best = findBest();
            lookAgainAfter(EVERY_MS);
            main.post(
                () -> {
                  boolean isNew = best != null && best.optInt("build") > Errors.version(context);
                  if (isNew) {
                    build = best.optInt("build");
                    name = best.optString("name");
                    address = best.optString("address");
                    news = best.optString("news");
                    size = best.optLong("size");
                    set(Stage.FOUND);
                    long now = System.currentTimeMillis();
                    long away = Math.abs(now - stored.getLong("told_at", 0));
                    if (onNew != null
                        && (stored.getInt("told", 0) < build || away > REMIND_MS)) {
                      stored.edit().putInt("told", build).putLong("told_at", now).apply();
                      notifyUser();
                      onNew.run();
                    }
                  } else if (asked) {
                    set(Stage.NONE);
                  }
                });
          } catch (IOException | JSONException | RuntimeException e) {
            if (asked) {
              fail(e);
            }
          }
        });
  }

  /** Stays in the notifications until the user opens it. */
  private void notifyUser() {
    NotificationManager notices =
        (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
    if (!notices.areNotificationsEnabled()) {
      return;
    }
    // The reader says it itself, so the notification comes without a sound.
    notices.createNotificationChannel(
        new NotificationChannel(
            "updates", context.getString(R.string.group_updates),
            NotificationManager.IMPORTANCE_LOW));
    Intent open =
        new Intent(context, MainActivity.class)
            .putExtra(MainActivity.SECTION, 7)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    String text = context.getString(R.string.update_notice, name);
    notices.notify(
        7,
        new Notification.Builder(context, "updates")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 7, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
            .build());
  }

  static boolean isTest(Context context) {
    return android.provider.Settings.Global.getInt(context.getContentResolver(), TEST, 0) == 1;
  }

  interface Percent {
    void onPercent(int percent);
  }

  private JSONObject findBest() throws IOException, JSONException {
    JSONArray releases = new JSONArray(read(isTest(context) ? TEST_PLACE + "releases.json" : ADDRESS));
    JSONObject best = null;
    boolean tests = Settings.get(context).isOn(Settings.TESTS);
    for (int i = 0; i < releases.length(); i++) {
      JSONObject release = releases.getJSONObject(i);
      // Whoever has a test version goes on with them until the next one for all.
      tests |= release.optBoolean("prerelease")
          && release.optString("tag_name").equals(TAG_START + Errors.version(context));
    }
    for (int i = 0; i < releases.length(); i++) {
      JSONObject release = releases.getJSONObject(i);
      String tag = release.optString("tag_name");
      JSONArray files = release.optJSONArray("assets");
      if (release.optBoolean("draft") || release.optBoolean("prerelease") && !tests
          || !tag.matches(TAG_START + "\\d{1,9}") || files == null) {
        continue;
      }
      int build = Integer.parseInt(tag.substring(TAG_START.length()));
      for (int j = 0; j < files.length(); j++) {
        JSONObject file = files.getJSONObject(j);
        if (file.optString("name").endsWith(".apk")
            && (best == null || best.optInt("build") < build)) {
          best =
              new JSONObject()
                  .put("build", build)
                  .put("name", nameOf(release, build))
                  .put("news", NewsActivity.of(release.optString("body")))
                  .put("address", file.getString("browser_download_url"))
                  .put("size", file.getLong("size"));
        }
      }
    }
    return best;
  }

  private void load() {
    percent = 0;
    set(Stage.LOADING);
    int wanted = build;
    long length = size;
    String from = address;
    worker.execute(
        () -> {
          try {
            File loaded = loadFile(wanted, from, length);
            main.post(
                () -> {
                  file = loaded;
                  install();
                });
          } catch (IOException | RuntimeException e) {
            fail(e);
          }
        });
  }

  /** Goes on where a broken download has stopped, and accepts only a file with the right size. */
  private File loadFile(int wanted, String from, long length) throws IOException {
    File folder = new File(context.getCacheDir(), "update");
    folder.mkdirs();
    File target = new File(folder, wanted + ".apk");
    File[] old = folder.listFiles();
    for (int i = 0; old != null && i < old.length; i++) {
      if (!old[i].equals(target) || target.length() > length) {
        old[i].delete();
      }
    }
    for (int attempt = 1; target.length() < length; attempt++) {
      try {
        int[] told = new int[1];
        loadPart(
            from, target, length,
            now -> {
              if (now >= told[0] + 25 && now < 100) {
                told[0] = now;
                main.post(
                    () -> {
                      percent = now;
                      set(Stage.LOADING);
                    });
              }
            });
      } catch (IOException e) {
        if (attempt >= ATTEMPTS) {
          throw e;
        }
      }
      if (attempt >= ATTEMPTS) {
        break;
      }
      if (target.length() < length) {
        android.os.SystemClock.sleep(1500L * attempt);
      }
    }
    if (target.length() != length) {
      target.delete();
      throw new IOException("size");
    }
    return target;
  }

  /** Loads what is still missing of the file. */
  static void loadPart(String from, File target, long length, Percent progress)
      throws IOException {
    HttpURLConnection connection = open(from);
    long there = target.length();
    if (there > 0) {
      connection.setRequestProperty("Range", "bytes=" + there + "-");
    }
    try {
      int code = connection.getResponseCode();
      if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
        throw new IOException("HTTP " + code);
      }
      boolean goesOn = code == HttpURLConnection.HTTP_PARTIAL;
      long written = goesOn ? there : 0;
      try (InputStream input = connection.getInputStream();
          FileOutputStream output = new FileOutputStream(target, goesOn)) {
        byte[] buffer = new byte[16 * 1024];
        for (int count = input.read(buffer); count >= 0; count = input.read(buffer)) {
          output.write(buffer, 0, count);
          written += count;
          progress.onPercent((int) (written * 100 / Math.max(1, length)));
        }
      }
    } finally {
      connection.disconnect();
    }
  }

  // ---------------------------------------------------------------- installing

  boolean mayInstall() {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.O
        || context.getPackageManager().canRequestPackageInstalls();
  }

  private void install() {
    if (file == null) {
      return;
    }
    if (!mayInstall()) {
      set(Stage.NOT_ALLOWED);
      return;
    }
    set(Stage.INSTALLING);
    File apk = file;
    worker.execute(
        () -> {
          try {
            hand(apk);
          } catch (IOException | RuntimeException e) {
            fail(e);
          }
        });
  }

  /** Gives the file to Android, which asks the user when it wants to. */
  private void hand(File apk) throws IOException {
    PackageInstaller installer = context.getPackageManager().getPackageInstaller();
    PackageInstaller.SessionParams params =
        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
    }
    int id = installer.createSession(params);
    try (PackageInstaller.Session session = installer.openSession(id)) {
      try (InputStream input = new FileInputStream(apk);
          OutputStream output = session.openWrite("update.apk", 0, apk.length())) {
        copy(input, output);
        session.fsync(output);
      }
      int flags = PendingIntent.FLAG_UPDATE_CURRENT;
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        flags |= PendingIntent.FLAG_MUTABLE;
      }
      session.commit(
          PendingIntent.getBroadcast(context, id, new Intent(context, UpdateResult.class), flags)
              .getIntentSender());
    }
  }

  void onQuestion(Intent asked) {
    question = asked;
    set(Stage.CONFIRM);
    // Android may refuse this. Then the button does it.
    ask(context);
  }

  private void ask(Context from) {
    if (question == null) {
      return;
    }
    try {
      from.startActivity(new Intent(question).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    } catch (RuntimeException e) {
      fail(e);
    }
  }

  void fail(Exception e) {
    String text = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    main.post(
        () -> {
          error = text;
          // Phones before Android 7 do not know the newer certificates. A browser brings its own.
          set(e instanceof SSLException ? Stage.NOT_SAFE : Stage.FAILED);
        });
  }

  private void openPage(Context from) {
    stage = Stage.IDLE;
    try {
      from.startActivity(
          new Intent(Intent.ACTION_VIEW, Uri.parse(PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    } catch (RuntimeException e) {
      fail(e);
    }
  }

  private void set(Stage now) {
    stage = now;
    if (listener != null) {
      listener.onUpdate(now);
    }
  }

  // ---------------------------------------------------------------- the network

  private static HttpURLConnection open(String address) throws IOException {
    HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
    connection.setConnectTimeout(20_000);
    connection.setReadTimeout(30_000);
    return connection;
  }

  static String read(String address) throws IOException {
    HttpURLConnection connection = open(address);
    int code = connection.getResponseCode();
    if (code != HttpURLConnection.HTTP_OK) {
      connection.disconnect();
      throw new IOException("HTTP " + code);
    }
    try (InputStream input = connection.getInputStream()) {
      ByteArrayOutputStream output = new ByteArrayOutputStream();
      copy(input, output);
      return new String(output.toByteArray(), Charset.forName("UTF-8"));
    } finally {
      connection.disconnect();
    }
  }

  private static void copy(InputStream input, OutputStream output) throws IOException {
    byte[] buffer = new byte[16 * 1024];
    for (int count = input.read(buffer); count >= 0; count = input.read(buffer)) {
      output.write(buffer, 0, count);
    }
  }
}
