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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Turns the reader on, and holds its settings in groups. */
public final class MainActivity extends Activity {

  private static final int[] MOVEMENTS = {
    R.string.move_right, R.string.move_left, R.string.move_down
  };

  private static final int[] LAYOUTS = {R.string.layout_iphone, R.string.layout_jieshuo};

  private static final int[] ECHOES = {
    R.string.echo_letters, R.string.echo_words, R.string.echo_both, R.string.echo_nothing
  };

  private static final int[] TIMES = {
    R.string.time_never, R.string.time_hour, R.string.time_half, R.string.time_hour_always,
    R.string.time_half_always
  };

  private static final int[] LEVELS = {
    R.string.level_medium, R.string.level_quiet, R.string.level_loud
  };

  /** Which group of settings the screen shows. Without it, the screen shows the groups. */
  static final String SECTION = "section";

  private static final int[] TITLES = {
    R.string.group_voice, R.string.group_sounds, R.string.group_gestures, R.string.group_typing,
    R.string.group_notices, R.string.group_tools, R.string.group_updates, R.string.group_help
  };

  private static final int WRITE = 2;
  private static final int READ = 3;
  private static final int LONGEST_BACKUP = 2_000_000;

  private int section;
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

    section = getIntent().getIntExtra(SECTION, 0);
    if (section > 0 && section <= TITLES.length) {
      setTitle(TITLES[section - 1]);
    }
    switch (section) {
      case 1:
        addVoice();
        break;
      case 2:
        addSounds();
        break;
      case 3:
        addGestures();
        break;
      case 4:
        addTyping();
        break;
      case 5:
        addNotices();
        break;
      case 6:
        addTools();
        break;
      case 7:
        addUpdates();
        break;
      case 8:
        addHelp();
        break;
      default:
        addGroups();
        break;
    }
  }

  /** The first screen: the reader itself, then the groups in the order of their use. */
  private void addGroups() {
    status = addButton("", this::openAccessibility);
    restricted = addButton(getString(R.string.restricted), this::openDetails);
    if (Errors.read(this) != null) {
      addButton(getString(R.string.error_copy), this::copyError);
    }
    addGroup(1);
    addButton(
        getString(R.string.details), () -> startActivity(new Intent(this, ReadingActivity.class)));
    for (int i = 2; i <= TITLES.length; i++) {
      addGroup(i);
    }
  }

  private void addGroup(int number) {
    addButton(
        getString(TITLES[number - 1]),
        () -> startActivity(new Intent(this, MainActivity.class).putExtra(SECTION, number)));
  }

  private void addVoice() {
    TextView rate = addText(getString(R.string.rate_now, settings.rate));
    addButton(getString(R.string.rate_up), () -> changeRate(rate, 10));
    addButton(getString(R.string.rate_down), () -> changeRate(rate, -10));
    TextView pitch = addText(getString(R.string.pitch_now, settings.pitch));
    addButton(getString(R.string.pitch_up), () -> changePitch(pitch, 10));
    addButton(getString(R.string.pitch_down), () -> changePitch(pitch, -10));
    Button voice = addButton("", null);
    voice.setText(getString(R.string.voice, voiceName()));
    voice.setOnClickListener(view -> chooseVoice(voice));
    addButton(getString(R.string.voices_compare), () -> compareVoices(voice));
    addButton(
        getString(R.string.voice2), () -> startActivity(new Intent(this, VoiceActivity.class)));
    addButton(
        getString(R.string.words), () -> startActivity(new Intent(this, WordActivity.class)));
    addSwitch(Settings.BY_SCRIPT, R.string.by_script);
    addSwitch(Settings.LOWER, R.string.lower_others);
    addSwitch(Settings.COVER, R.string.cover_stops);
    addSwitch(Settings.SHAKE, R.string.shake_stops);
    addButton(
        getString(R.string.voice_settings),
        () -> open(new Intent("com.android.settings.TTS_SETTINGS")));
  }

  private void addSounds() {
    addSwitch(Settings.SOUNDS, R.string.sounds);
    addChoice(Settings.SOUND_LEVEL, R.string.sound_level, LEVELS, settings.soundLevel);
    addSwitch(Settings.VIBRATE, R.string.vibrate);
    addButton(
        getString(R.string.sounds_hear),
        () -> startActivity(new Intent(this, SoundActivity.class)));
  }

  private void addGestures() {
    addButton(getString(R.string.guide), this::showGuide);
    addButton(
        getString(R.string.practice),
        () -> startActivity(new Intent(this, PracticeActivity.class)));
    addButton(
        getString(R.string.rotor_choose),
        () -> startActivity(new Intent(this, RotorActivity.class)));
    addChoice(Settings.LAYOUT, R.string.layout, LAYOUTS, settings.layout);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
      addSwitch(Settings.UPRIGHT, R.string.keep_upright);
    }
    addButton(getString(R.string.rotor_starts), this::showRotorStarts);
    addChoice(
        Settings.SELECT_DELAY, R.string.select_delay,
        new int[] {
          R.string.delay_none, R.string.delay_short, R.string.delay_medium, R.string.delay_long
        },
        settings.selectDelay);
    Button ends = addButton(wrapState(), null);
    ends.setOnClickListener(
        view -> {
          settings.stored.edit().putBoolean(Settings.WRAP, !settings.wrap).apply();
          ends.setText(wrapState());
        });
    addChoice(
        Settings.IMAGES, R.string.stop_images,
        new int[] {R.string.images_all, R.string.images_named, R.string.images_none},
        settings.images);
    addSwitch(Settings.SIDE_KEY, R.string.side_key);
    addSwitch(Settings.GROUPED, R.string.grouped);
    addSwitch(Settings.CAPTIONS, R.string.captions);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      addSwitch(Settings.BIG_FRAME, R.string.big_frame);
    }
    addChoice(Settings.MOVEMENT, R.string.movement, MOVEMENTS, settings.movement);
    addButton(
        getString(R.string.gestures_change),
        () -> startActivity(new Intent(this, GestureActivity.class)));
    addButton(getString(R.string.gestures_reset), () -> askReset(true));
    if (Build.VERSION.SDK_INT >= 33) {
      addSwitch(Settings.THIRD_TAP, R.string.third_tap);
      addChoice(
          Settings.TAP_PAUSE, R.string.tap_pause,
          new int[] {R.string.tap_usual, R.string.tap_slow, R.string.tap_slowest},
          settings.tapPause);
      Button touch = addButton("", null);
      touch.setText(settings.ownTouch ? R.string.touch_own : R.string.touch_android);
      touch.setOnClickListener(
          view -> {
            boolean own = !settings.ownTouch;
            settings.stored.edit().putBoolean(Settings.OWN_TOUCH, own).apply();
            touch.setText(own ? R.string.touch_own : R.string.touch_android);
          });
    }
  }

  private String wrapState() {
    return getString(
        R.string.wrap, getString(settings.wrap ? R.string.wrap_endless : R.string.wrap_stop));
  }

  /** Lists the apps. Pressing one changes where the rotor stands in it. */
  private void showRotorStarts() {
    List<ResolveInfo> apps =
        getPackageManager()
            .queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
    apps.sort(new ResolveInfo.DisplayNameComparator(getPackageManager()));
    List<String> names = new ArrayList<>();
    List<String> rows = new ArrayList<>();
    for (ResolveInfo app : apps) {
      String name = app.activityInfo.packageName;
      if (!names.contains(name) && !name.equals(getPackageName())) {
        names.add(name);
        rows.add(rotorRow(String.valueOf(app.loadLabel(getPackageManager())), name));
      }
    }
    android.widget.ArrayAdapter<String> list =
        new android.widget.ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(R.string.rotor_starts)
            .setAdapter(list, null)
            .setNegativeButton(R.string.close, null)
            .create();
    dialog.getListView().setOnItemClickListener(
        (parent, view, place, id) -> {
          String name = names.get(place);
          settings.setRotorStart(name, (settings.rotorStart(name) + 1) % 3);
          String row = rows.get(place);
          rows.set(place, rotorRow(row.substring(0, row.lastIndexOf(": ")), name));
          // Only this row changes, so the reader stays on it.
          ((TextView) view).setText(rows.get(place));
          content.announceForAccessibility(rows.get(place));
        });
    dialog.show();
  }

  static final int[] STARTS = {
    R.string.start_usual, R.string.rotor_actions, R.string.rotor_main
  };

  private String rotorRow(String title, String name) {
    return title + ": " + getString(STARTS[settings.rotorStart(name)]);
  }

  private void addTyping() {
    addChoice(
        Settings.KEYS, R.string.key_mode, Build.VERSION.SDK_INT >= 33
            ? Rotor.KEY_MODES : java.util.Arrays.copyOf(Rotor.KEY_MODES, 2),
        Math.min(settings.keys, Build.VERSION.SDK_INT >= 33 ? 2 : 1));
    addChoice(Settings.ECHO, R.string.echo, ECHOES, settings.echo);
    addSwitch(Settings.PHONETIC, R.string.say_phonetic);
    addSwitch(Settings.CAPITALS, R.string.say_capitals);
    addSwitch(Settings.SHAKE_UNDO, R.string.shake_undo);
    addButton(
        getString(R.string.shortcuts),
        () -> startActivity(new Intent(this, ShortcutActivity.class)));
    addButton(
        getString(R.string.braille),
        () -> open(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)));
  }

  private void addNotices() {
    addSwitch(Settings.NOTIFICATIONS, R.string.notices);
    addSwitch(Settings.NOTICE_SOUND, R.string.notice_sound);
    addChoice(Settings.SAY_TIME, R.string.say_time, TIMES, settings.sayTime);
    addSwitch(Settings.STATUS, R.string.say_status);
  }

  private void addTools() {
    Button gemini = addButton("", null);
    gemini.setText(geminiState());
    gemini.setOnClickListener(view -> askForKey(gemini));
    addButton(
        getString(R.string.gemini_page),
        () -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(Describer.KEY_PAGE))));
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
  }

  private String geminiState() {
    return getString(
        R.string.gemini_key,
        getString(Describer.key(this).isEmpty() ? R.string.gemini_none : R.string.gemini_there));
  }

  private void askForKey(Button button) {
    android.widget.EditText box = new android.widget.EditText(this);
    box.setHint(R.string.gemini_hint);
    box.setSingleLine(true);
    box.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    AlertDialog.Builder builder =
        new AlertDialog.Builder(this)
            .setTitle(R.string.describe)
            .setMessage(R.string.gemini_note)
            .setView(box)
            .setPositiveButton(
                android.R.string.ok,
                (dialog, which) -> {
                  if (box.length() > 0) {
                    Describer.setKey(this, box.getText().toString());
                    button.setText(geminiState());
                  }
                })
            .setNegativeButton(R.string.close, null);
    if (!Describer.key(this).isEmpty()) {
      builder.setNeutralButton(
          R.string.delete,
          (dialog, which) -> {
            Describer.setKey(this, "");
            button.setText(geminiState());
          });
    }
    builder.show();
  }

  private void addUpdates() {
    update = addButton("", this::pressUpdate);
    // Before he installs it, the user can hear what it brings.
    Button coming =
        addButton(
            "",
            () -> startActivity(
                NewsActivity.open(this, Updater.get(this).name(), Updater.get(this).news())));
    showComing(coming);
    addButton(
        getString(R.string.news_of, Errors.name(this)),
        () -> startActivity(NewsActivity.open(this, null, null)));
    addSwitch(Settings.AUTO_UPDATE, R.string.update_auto);
    addSwitch(Settings.TESTS, R.string.update_tests);
    updates =
        stage -> {
          String text = Updater.get(this).describe();
          update.setText(text);
          showComing(coming);
          content.announceForAccessibility(text);
        };
    Updater.get(this).listen(updates);
    addButton(getString(R.string.backup_write), this::askWhereToWrite);
    addButton(getString(R.string.backup_read), this::askWhatToRead);
    addButton(getString(R.string.settings_reset), () -> askReset(false));
  }

  private void showComing(Button button) {
    Updater updater = Updater.get(this);
    button.setText(getString(R.string.news_of, updater.name()));
    button.setVisibility(updater.news().isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
  }

  private void addHelp() {
    addButton(getString(R.string.guide), this::showGuide);
    addButton(
        getString(R.string.practice),
        () -> startActivity(new Intent(this, PracticeActivity.class)));
    addButton(getString(R.string.speed), this::showSpeed);
  }

  /** Everything as it was at first. The key for Gemini and the user's own names stay. */
  private void askReset(boolean gestures) {
    new AlertDialog.Builder(this)
        .setTitle(gestures ? R.string.gestures_reset : R.string.settings_reset)
        .setMessage(R.string.reset_ask)
        .setPositiveButton(
            R.string.reset_yes,
            (dialog, which) -> {
              if (gestures) {
                Schemes.get(this).reset();
              } else {
                settings.stored.edit().clear().apply();
                settings.reload();
              }
              Toast.makeText(this, R.string.reset_done, Toast.LENGTH_LONG).show();
              recreate();
            })
        .setNegativeButton(R.string.close, null)
        .show();
  }

  /** So that a new version can stay in the notifications. Asked once, when the reader is on. */
  private void askForNotices() {
    if (Build.VERSION.SDK_INT < 33 || !ReaderService.running
        || settings.stored.getBoolean("asked_notices", false)
        || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            == android.content.pm.PackageManager.PERMISSION_GRANTED) {
      return;
    }
    settings.stored.edit().putBoolean("asked_notices", true).apply();
    requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 5);
  }

  /** A button that turns a setting on or off and says so. */
  private void addSwitch(String key, int title) {
    Button button = addButton(getString(title) + ": " + state(key), null);
    button.setOnClickListener(
        view -> {
          settings.stored.edit().putBoolean(key, !settings.isOn(key)).apply();
          button.setText(getString(title) + ": " + state(key));
        });
  }

  private String state(String key) {
    return getString(settings.isOn(key) ? R.string.on : R.string.off);
  }

  /** A button that goes on to the next choice. */
  private void addChoice(String key, int title, int[] choices, int now) {
    Button button = addButton(getString(title, getString(choices[now])), null);
    int[] place = {now};
    button.setOnClickListener(
        view -> {
          place[0] = (place[0] + 1) % choices.length;
          settings.stored.edit().putInt(key, place[0]).apply();
          button.setText(getString(title, getString(choices[place[0]])));
        });
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (update != null) {
      update.setText(Updater.get(this).describe());
    }
    if (microphone != null && Assistant.isAllowed(this)) {
      microphone.setVisibility(Button.GONE);
    }
    if (status == null) {
      return;
    }
    status.setText(ReaderService.running ? R.string.status_on : R.string.status_off);
    boolean asked = !ReaderService.running && Build.VERSION.SDK_INT >= 33;
    restricted.setVisibility(asked ? Button.VISIBLE : Button.GONE);
    askForNotices();
  }

  @Override
  protected void onDestroy() {
    if (updates != null) {
      Updater.get(this).forget(updates);
    }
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

  private void changePitch(TextView text, int step) {
    settings.setPitch(settings.pitch + step);
    String now = getString(R.string.pitch_now, settings.pitch);
    text.setText(now);
    content.announceForAccessibility(now);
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
