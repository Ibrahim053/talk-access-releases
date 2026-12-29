/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.content.pm.ResolveInfo;
import com.talkaccess.ext.ui.ExtensionsActivity;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Turns the reader on, and holds its settings. */
public final class MainActivity extends Activity {

  private static final int[] MOVEMENTS = {
    R.string.move_right, R.string.move_left, R.string.move_down
  };

  private static final int[] LAYOUTS = {R.string.layout_iphone, R.string.layout_jieshuo};

  private static final int[] ECHOES = {
    R.string.echo_letters, R.string.echo_words, R.string.echo_both, R.string.echo_nothing
  };

  private static final int WRITE = 2;
  private static final int READ = 3;
  private static final int LONGEST_BACKUP = 2_000_000;

  private VoiceTest test;
  private Updater.Listener updates;
  private Settings settings;
  private LinearLayout content;
  private Button status;
  private Button restricted;
  private Button update;
  private Button microphone;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    settings = Settings.get(this);
    content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    int padding = Math.round(16 * getResources().getDisplayMetrics().density);
    content.setPadding(padding, padding, padding, padding);
    ScrollView scroll = new ScrollView(this);
    scroll.setFitsSystemWindows(true);
    scroll.addView(content);
    setContentView(scroll);

    status = addButton("", this::openAccessibility);
    restricted = addButton(getString(R.string.restricted), this::openDetails);

    Button movement = addButton("", null);
    movement.setText(getString(R.string.movement, getString(MOVEMENTS[settings.movement])));
    movement.setOnClickListener(
        view -> {
          int next = (settings.movement + 1) % MOVEMENTS.length;
          settings.stored.edit().putInt(Settings.MOVEMENT, next).apply();
          movement.setText(getString(R.string.movement, getString(MOVEMENTS[next])));
        });

    Button layout = addButton("", null);
    layout.setText(getString(R.string.layout, getString(LAYOUTS[settings.layout])));
    layout.setOnClickListener(
        view -> {
          int next = (settings.layout + 1) % LAYOUTS.length;
          settings.stored.edit().putInt(Settings.LAYOUT, next).apply();
          layout.setText(getString(R.string.layout, getString(LAYOUTS[next])));
        });
    addButton(
        getString(R.string.rotor_choose),
        () -> startActivity(new Intent(this, RotorActivity.class)));
    if (Build.VERSION.SDK_INT >= 33) {
      Button touch = addButton("", null);
      touch.setText(settings.ownTouch ? R.string.touch_own : R.string.touch_android);
      touch.setOnClickListener(
          view -> {
            boolean own = !settings.ownTouch;
            settings.stored.edit().putBoolean(Settings.OWN_TOUCH, own).apply();
            touch.setText(own ? R.string.touch_own : R.string.touch_android);
          });
    }

    TextView rate = addText(getString(R.string.rate_now, settings.rate));
    addButton(getString(R.string.rate_up), () -> changeRate(rate, 10));
    addButton(getString(R.string.rate_down), () -> changeRate(rate, -10));

    Button voice = addButton("", null);
    voice.setText(getString(R.string.voice, voiceName()));
    voice.setOnClickListener(view -> chooseVoice(voice));
    addButton(getString(R.string.voices_compare), () -> compareVoices(voice));
    addButton(
        getString(R.string.voice_settings),
        () -> open(new Intent("com.android.settings.TTS_SETTINGS")));

    if (!Assistant.isAllowed(this)) {
      microphone =
          addButton(
              getString(R.string.assistant_microphone),
              () -> requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1));
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        && Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !ReaderService.canAnswer(this)) {
      addButton(
          getString(R.string.calls_allow),
          () -> requestPermissions(new String[] {Manifest.permission.ANSWER_PHONE_CALLS}, 4));
    }
    addButton(
        getString(R.string.voice2), () -> startActivity(new Intent(this, VoiceActivity.class)));

    addButton(
        getString(R.string.extensions),
        () -> startActivity(new Intent(this, ExtensionsActivity.class)));
    addButton(
        getString(R.string.words), () -> startActivity(new Intent(this, WordActivity.class)));

    addButton(
        getString(R.string.details), () -> startActivity(new Intent(this, ReadingActivity.class)));

    Button sounds = addButton("", null);
    sounds.setText(settings.sounds ? R.string.sounds_on : R.string.sounds_off);
    sounds.setOnClickListener(
        view -> {
          boolean on = !settings.sounds;
          settings.stored.edit().putBoolean(Settings.SOUNDS, on).apply();
          sounds.setText(on ? R.string.sounds_on : R.string.sounds_off);
        });

    Button echo = addButton("", null);
    echo.setText(getString(R.string.echo, getString(ECHOES[settings.echo])));
    echo.setOnClickListener(
        view -> {
          int next = (settings.echo + 1) % ECHOES.length;
          settings.stored.edit().putInt(Settings.ECHO, next).apply();
          echo.setText(getString(R.string.echo, getString(ECHOES[next])));
        });

    Button notifications = addButton("", null);
    notifications.setText(
        settings.notifications ? R.string.notifications_on : R.string.notifications_off);
    notifications.setOnClickListener(
        view -> {
          boolean on = !settings.notifications;
          settings.stored.edit().putBoolean(Settings.NOTIFICATIONS, on).apply();
          notifications.setText(on ? R.string.notifications_on : R.string.notifications_off);
        });

    update = addButton("", this::pressUpdate);
    Button autoUpdate = addButton("", null);
    autoUpdate.setText(settings.autoUpdate ? R.string.update_auto_on : R.string.update_auto_off);
    autoUpdate.setOnClickListener(
        view -> {
          boolean on = !settings.autoUpdate;
          settings.stored.edit().putBoolean(Settings.AUTO_UPDATE, on).apply();
          autoUpdate.setText(on ? R.string.update_auto_on : R.string.update_auto_off);
        });
    updates =
        stage -> {
          String text = Updater.get(this).describe();
          update.setText(text);
          content.announceForAccessibility(text);
        };
    Updater.get(this).listen(updates);

    addButton(
        getString(R.string.gestures_change),
        () -> startActivity(new Intent(this, GestureActivity.class)));
    addButton(getString(R.string.backup_write), this::askWhereToWrite);
    addButton(getString(R.string.backup_read), this::askWhatToRead);
    addButton(getString(R.string.speed), this::showSpeed);
    addButton(getString(R.string.guide), this::showGuide);
    addButton(
        getString(R.string.practice),
        () -> startActivity(new Intent(this, PracticeActivity.class)));
    if (Errors.read(this) != null) {
      addButton(getString(R.string.error_copy), this::copyError);
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    update.setText(Updater.get(this).describe());
    if (microphone != null && Assistant.isAllowed(this)) {
      microphone.setVisibility(Button.GONE);
    }
    status.setText(ReaderService.running ? R.string.status_on : R.string.status_off);
    boolean asked = !ReaderService.running && Build.VERSION.SDK_INT >= 33;
    restricted.setVisibility(asked ? Button.VISIBLE : Button.GONE);
  }

  @Override
  protected void onDestroy() {
    Updater.get(this).forget(updates);
    if (test != null) {
      test.cancel();
    }
    super.onDestroy();
  }

  private void openAccessibility() {
    String name = new ComponentName(this, ReaderService.class).flattenToString();
    Bundle place = new Bundle();
    place.putString(":settings:fragment_args_key", name);
    open(
        new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .putExtra(":settings:fragment_args_key", name)
            .putExtra(":settings:show_fragment_args", place));
  }

  private void pressUpdate() {
    Updater updater = Updater.get(this);
    if (updater.describe().equals(getString(R.string.update_allow)) && !updater.mayInstall()) {
      // Only asked from Android 8 on, where this screen exists.
      open(
          new Intent(
              "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
              Uri.fromParts("package", getPackageName(), null)));
      return;
    }
    updater.next(this);
  }

  private void openDetails() {
    open(
        new Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", getPackageName(), null)));
  }

  private void open(Intent intent) {
    try {
      startActivity(intent);
    } catch (ActivityNotFoundException | SecurityException e) {
      Toast.makeText(this, String.valueOf(intent.getAction()), Toast.LENGTH_LONG).show();
    }
  }

  private void changeRate(TextView text, int step) {
    settings.setRate(settings.rate + step);
    String now = getString(R.string.rate_now, settings.rate);
    text.setText(now);
    content.announceForAccessibility(now);
  }

  // ---------------------------------------------------------------- the voice

  /** Null stands for the fastest one, which the reader looks for itself. */
  private String voiceName() {
    boolean fastest =
        settings.voiceAuto && settings.stored.getString(Settings.VOICE, "").isEmpty();
    return fastest
        ? getString(R.string.voice_auto, voiceName(settings.voice)) : voiceName(settings.voice);
  }

  private String voiceName(String name) {
    if (!name.isEmpty()) {
      for (ResolveInfo voice : voices()) {
        if (voice.serviceInfo.packageName.equals(name)) {
          return String.valueOf(voice.loadLabel(getPackageManager()));
        }
      }
    }
    return getString(R.string.voice_default);
  }

  private List<ResolveInfo> voices() {
    return getPackageManager()
        .queryIntentServices(new Intent("android.intent.action.TTS_SERVICE"), 0);
  }

  private void chooseVoice(Button button) {
    List<String> labels = new ArrayList<>();
    List<String> names = new ArrayList<>();
    labels.add(getString(R.string.voice_fast));
    names.add(null);
    labels.add(getString(R.string.voice_default));
    names.add("");
    for (ResolveInfo voice : voices()) {
      labels.add(String.valueOf(voice.loadLabel(getPackageManager())));
      names.add(voice.serviceInfo.packageName);
    }
    new AlertDialog.Builder(this)
        .setItems(
            labels.toArray(new String[0]),
            (dialog, which) -> {
              String name = names.get(which);
              settings.stored.edit()
                  .putBoolean(Settings.VOICE_AUTO, name == null)
                  .putString(Settings.VOICE, name == null ? "" : name).apply();
              button.setText(getString(R.string.voice, labels.get(which)));
            })
        .show();
  }

  /** Shows the voices with the fastest first. Pressing one chooses it. */
  private void compareVoices(Button button) {
    if (test != null) {
      return;
    }
    List<String> names = new ArrayList<>();
    List<String> labels = new ArrayList<>();
    for (ResolveInfo voice : voices()) {
      names.add(voice.serviceInfo.packageName);
      labels.add(String.valueOf(voice.loadLabel(getPackageManager())));
    }
    content.announceForAccessibility(getString(R.string.voices_wait));
    test =
        new VoiceTest(
            this,
            names,
            getString(R.string.about),
            times -> {
              test = null;
              showVoices(button, names, labels, times);
            });
    test.start();
  }

  private void showVoices(Button button, List<String> names, List<String> labels, int[] times) {
    List<Integer> order = new ArrayList<>();
    for (int i = 0; i < times.length; i++) {
      int place = 0;
      while (place < order.size() && times[order.get(place)] >= 0
          && (times[i] < 0 || times[order.get(place)] <= times[i])) {
        place++;
      }
      order.add(place, i);
    }
    String[] rows = new String[times.length];
    for (int i = 0; i < rows.length; i++) {
      int voice = order.get(i);
      rows[i] =
          times[voice] < 0
              ? getString(R.string.voices_failed, labels.get(voice))
              : getString(R.string.voices_time, labels.get(voice), times[voice]);
    }
    new AlertDialog.Builder(this)
        .setTitle(R.string.voices_title)
        .setItems(
            rows,
            (dialog, which) -> {
              int voice = order.get(which);
              settings.stored.edit().putString(Settings.VOICE, names.get(voice)).apply();
              button.setText(getString(R.string.voice, labels.get(voice)));
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  // ---------------------------------------------------------------- the backup

  private void askWhereToWrite() {
    askForFile(
        new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .putExtra(Intent.EXTRA_TITLE, "talk-access-settings.txt"),
        WRITE);
  }

  private void askWhatToRead() {
    askForFile(new Intent(Intent.ACTION_OPEN_DOCUMENT), READ);
  }

  private void askForFile(Intent intent, int request) {
    try {
      startActivityForResult(
          intent.addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain"), request);
    } catch (ActivityNotFoundException e) {
      Toast.makeText(this, R.string.backup_failed, Toast.LENGTH_LONG).show();
    }
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (result != RESULT_OK || data == null || data.getData() == null) {
      return;
    }
    boolean done;
    try {
      done = request == WRITE ? writeBackup(data.getData()) : readBackup(data.getData());
    } catch (IOException | SecurityException e) {
      done = false;
    }
    int text = !done ? R.string.backup_failed
        : request == WRITE ? R.string.backup_written : R.string.backup_taken;
    Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    if (done && request == READ) {
      // The screen shows the new choices.
      recreate();
    }
  }

  private boolean writeBackup(Uri file) throws IOException {
    try (OutputStream out = getContentResolver().openOutputStream(file, "wt")) {
      if (out == null) {
        return false;
      }
      out.write(Backup.write(this).getBytes("UTF-8"));
      return true;
    }
  }

  private boolean readBackup(Uri file) throws IOException {
    try (InputStream in = getContentResolver().openInputStream(file)) {
      if (in == null) {
        return false;
      }
      ByteArrayOutputStream text = new ByteArrayOutputStream();
      byte[] part = new byte[8192];
      for (int count = in.read(part); count >= 0; count = in.read(part)) {
        text.write(part, 0, count);
        if (text.size() > LONGEST_BACKUP) {
          return false;
        }
      }
      return Backup.read(this, text.toString("UTF-8"));
    }
  }

  // ---------------------------------------------------------------- texts

  private void showSpeed() {
    int[] results = Stopwatch.results();
    show(
        results[2] == 0
            ? getString(R.string.speed_none)
            : getString(R.string.speed_result, results[0], results[1], results[2]));
  }

  private void showGuide() {
    new AlertDialog.Builder(this)
        .setTitle(R.string.guide)
        .setItems(R.array.gestures, null)
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  private void show(String text) {
    new AlertDialog.Builder(this)
        .setMessage(text)
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  private void copyError() {
    ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
    clipboard.setPrimaryClip(ClipData.newPlainText(null, Errors.read(this)));
    Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
  }

  private TextView addText(String text) {
    TextView view = new TextView(this);
    view.setText(text);
    view.setTextSize(18);
    content.addView(view);
    return view;
  }

  private Button addButton(String text, Runnable action) {
    Button button = new Button(this);
    button.setText(text);
    button.setAllCaps(false);
    if (action != null) {
      button.setOnClickListener(view -> action.run());
    }
    content.addView(
        button,
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    return button;
  }
}
