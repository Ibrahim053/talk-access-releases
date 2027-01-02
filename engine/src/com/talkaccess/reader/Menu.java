/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The one menu of the reader. It lies over the app, so the app keeps its place. */
final class Menu {

  private static final int SHOWN = 200;
  private static final String TRANSLATE_ALLOWED = "translate_allowed";

  /** The window of the menu needs a moment to go away before something is spoken or pasted. */
  private static final long CLOSE_MS = 350;

  private final ReaderService service;
  private final Speaker speaker;
  private final Engine engine;
  private final Clips clips;
  private final TextReader textReader;
  private final Handler main = new Handler(Looper.getMainLooper());
  private AlertDialog dialog;
  private Translator translator;

  /** The box in which the user was writing when the menu opened. */
  private AccessibilityNodeInfo editor;

  /** What was spoken before the menu opened. */
  private String spoken = "";

  Menu(ReaderService service, Speaker speaker, Engine engine, TextReader textReader) {
    this.textReader = textReader;
    this.service = service;
    this.speaker = speaker;
    this.engine = engine;
    clips = Clips.get(service);
  }

  boolean isShowing() {
    return dialog != null && dialog.isShowing();
  }

  void close() {
    main.removeCallbacksAndMessages(null);
    if (translator != null) {
      translator.close();
      translator = null;
    }
    if (describer != null) {
      describer.close();
      describer = null;
    }
    if (dialog != null) {
      dialog.dismiss();
      dialog = null;
    }
  }

  void open(AccessibilityNodeInfo editor, String spoken, String item, String key) {
    this.editor = editor;
    this.spoken = spoken;
    List<String> titles = new ArrayList<>();
    List<Runnable> tasks = new ArrayList<>();
    add(titles, tasks, R.string.clipboard, () -> showClips(Clips.RECENT));
    String shown = engine.app();
    if (!shown.isEmpty() && !shown.equals(service.getPackageName())) {
      titles.add(service.getString(R.string.share_app, appName(shown)));
      tasks.add(() -> chooseSharing(shown));
    }
    add(titles, tasks, R.string.assistant,
        () -> main.postDelayed(() -> service.perform(Gesture.ASSISTANT), CLOSE_MS));
    add(titles, tasks, R.string.items, () -> main.postDelayed(this::collectItems, CLOSE_MS));
    add(titles, tasks, R.string.time_battery, () -> main.postDelayed(service::sayTime, CLOSE_MS));
    if (textReader.isSupported()) {
      add(titles, tasks, R.string.ocr, this::showOcr);
    }
    add(titles, tasks, R.string.describe, this::showDescribe);
    add(titles, tasks, R.string.bookmarks,
        () -> main.postDelayed(
            () -> service.backToItem(() -> service.perform(Gesture.MARKS)), 2 * CLOSE_MS));
    add(titles, tasks, R.string.watch,
        () -> main.postDelayed(
            () -> service.backToItem(() -> service.perform(Gesture.WATCH)), 2 * CLOSE_MS));
    add(titles, tasks, R.string.camera, this::openCamera);
    if (!item.isEmpty()) {
      add(titles, tasks, R.string.pieces,
          () -> main.postDelayed(() -> service.perform(Gesture.PIECES), 2 * CLOSE_MS));
    }
    if (editor != null) {
      add(titles, tasks, R.string.rotor_edit, () -> showEditing(editor));
    }
    if (!item.isEmpty()) {
      add(titles, tasks, R.string.translate, () -> translate(item));
    }
    if (!key.isEmpty()) {
      add(titles, tasks, R.string.label, () -> askName(key));
    }
    if (!spoken.isEmpty()) {
      add(titles, tasks, R.string.last_copy, () -> tell(copyText(spoken)));
      add(titles, tasks, R.string.last_repeat, () -> tell(spoken));
      add(titles, tasks, R.string.last_spell, () -> tell(spell(spoken)));
    }
    String app = engine.app();
    if (!app.isEmpty() && !app.equals(service.getPackageName())) {
      add(titles, tasks, R.string.gestures_here,
          () -> open(GestureActivity.forApp(service, app)));
      Settings own = Settings.get(service);
      add(titles, tasks, own.hasOwn(app) ? R.string.own_off : R.string.own_on,
          () -> tell(service.getString(own.toggleOwn(app) ? R.string.own_is_on : R.string.own_is_off)));
    }
    if (!app.isEmpty() && !app.equals(service.getPackageName())) {
      add(titles, tasks, R.string.rotor_choose,
          () -> open(new Intent(service, RotorActivity.class)));
      add(titles, tasks, R.string.rotor_here, () -> chooseRotorStart(app));
    }
    add(titles, tasks, R.string.share_reader,
        () -> shareText(service.getString(R.string.app_name), READER));
    if (Gesture.CURTAIN.isSupported()) {
      add(titles, tasks, R.string.curtain, () -> main.postDelayed(service::turnCurtain, CLOSE_MS));
    }
    if (Gesture.WRITE.isSupported()) {
      add(titles, tasks, R.string.writing,
          () -> main.postDelayed(() -> service.perform(Gesture.WRITE), CLOSE_MS));
    }
    add(titles, tasks, R.string.braille,
        () -> main.postDelayed(() -> service.perform(Gesture.BRAILLE), CLOSE_MS));
    add(titles, tasks, R.string.history, this::showHistory);
    add(titles, tasks, R.string.timer, this::showTimers);
    if (service.canPass()) {
      String front = engine.front();
      Settings settings = Settings.get(service);
      titles.add(
          service.getString(
              settings.isDirect(front) ? R.string.direct_off : R.string.direct_on));
      tasks.add(
          () ->
              tell(
                  service.getString(
                      settings.toggleDirect(front)
                          ? R.string.direct_is_on : R.string.direct_is_off)));
      if (settings.hasDirect()) {
        // In the app itself the menu is out of reach, so this is offered everywhere.
        add(titles, tasks, R.string.direct_end_all,
            () -> {
              settings.endDirect();
              tell(service.getString(R.string.direct_is_off));
            });
      }
      add(titles, tasks, R.string.pass,
          () -> main.postDelayed(() -> service.perform(Gesture.PASS), CLOSE_MS));
    }
    add(titles, tasks, R.string.settings, this::openSettings);
    show(
        builder(R.string.menu)
            .setItems(
                titles.toArray(new String[0]), (window, which) -> main.post(tasks.get(which)))
            .setNegativeButton(R.string.close, null));
  }

  // ---------------------------------------------------------------- writing

  /** All that can be done with the text of the box, in one list. */
  private void showEditing(AccessibilityNodeInfo box) {
    box.refresh();
    List<Actions.Action> all = Actions.toEdit(service, box, engine.typing());
    List<String> titles = new ArrayList<>();
    List<Actions.Action> used = new ArrayList<>();
    for (int i = 1; i < all.size(); i++) {
      if (all.get(i).id != Actions.SELECT) {
        titles.add(all.get(i).title);
        used.add(all.get(i));
      }
    }
    show(
        builder(R.string.rotor_edit)
            .setItems(
                titles.toArray(new String[0]),
                (window, which) ->
                    main.postDelayed(
                        () ->
                            engine.onGesture(
                                () -> {
                                  box.refresh();
                                  String said = used.get(which).run(service, box);
                                  speaker.say(
                                      said == null
                                          ? service.getString(R.string.act_failed) : said,
                                      true);
                                }),
                        CLOSE_MS))
            .setNegativeButton(R.string.close, null));
  }

  /** The phone was shaken while the user writes. */
  void askUndo() {
    if (isShowing()) {
      return;
    }
    show(
        builder(R.string.undo_ask)
            .setItems(
                new String[] {
                  service.getString(R.string.act_undo), service.getString(R.string.act_redo)
                },
                (window, which) ->
                    main.postDelayed(
                        () -> service.perform(which == 0 ? Gesture.UNDO : Gesture.REDO), CLOSE_MS))
            .setNegativeButton(R.string.close, null));
  }

  /** What can be done with a line, a word or a letter of an item. */
  void showPart(Pieces.Part part) {
    List<String> titles = new ArrayList<>();
    List<Runnable> tasks = new ArrayList<>();
    String text = part.text();
    if (part.editable) {
      add(titles, tasks, R.string.part_edit,
          () -> askText(part, R.string.part_edit, text,
              with -> part.write(part.from, part.to, with, R.string.part_changed)));
      add(titles, tasks, R.string.part_before,
          () -> askText(part, R.string.part_before, "",
              with -> part.write(part.from, part.from, with + gap(part), R.string.part_added)));
      add(titles, tasks, R.string.part_after,
          () -> askText(part, R.string.part_after, "",
              with -> part.write(part.to, part.to, gap(part) + with, R.string.part_added)));
      add(titles, tasks, R.string.part_delete,
          () -> later(() -> part.write(part.from, endWithGap(part), "", R.string.deleted_one)));
    }
    add(titles, tasks, R.string.act_copy,
        () -> later(() -> {
          boolean copied = clips.copy(text);
          engine.onGesture(part::back);
          speaker.say(service.getString(copied ? R.string.copied : R.string.no_text), true);
        }));
    if (part.begun >= 0) {
      add(titles, tasks, R.string.part_copy_marked,
          () -> later(() -> {
            clips.copy(part.marked());
            engine.onGesture(part::back);
            speaker.say(service.getString(R.string.copied) + ": " + part.marked(), true);
          }));
      if (part.editable) {
        add(titles, tasks, R.string.part_delete_marked,
            () -> later(
                () -> part.write(
                    Math.min(part.begun, part.from), Math.max(part.begun, part.to), "",
                    R.string.deleted_one)));
      }
    }
    add(titles, tasks, R.string.part_begin, () -> later(part::begin));
    add(titles, tasks, R.string.part_spell,
        () -> later(() -> {
          engine.onGesture(part::back);
          speaker.say(spell(text), true);
        }));
    add(titles, tasks, R.string.translate, () -> {
      later(() -> engine.onGesture(part::back));
      main.postDelayed(() -> translate(text), 2 * CLOSE_MS);
    });
    AlertDialog shown =
        show(
            builder(R.string.pieces)
                .setItems(
                    titles.toArray(new String[0]), (window, which) -> main.post(tasks.get(which)))
                .setNegativeButton(
                    R.string.close, (window, which) -> later(() -> engine.onGesture(part::back))));
    if (shown != null) {
      shown.setOnCancelListener(window -> later(() -> engine.onGesture(part::back)));
    }
  }

  private void later(Runnable task) {
    engine.expectReturn();
    main.postDelayed(task, CLOSE_MS);
  }

  /** Between two lines comes a new line, between two words a space. */
  private static String gap(Pieces.Part part) {
    return part.used == 0 ? "" : part.used == 1 || part.used == 3 ? " " : "\n";
  }

  private static int endWithGap(Pieces.Part part) {
    return part.used != 0 && part.to < part.all.length()
            && Character.isWhitespace(part.all.charAt(part.to))
        ? part.to + 1 : part.to;
  }

  private interface OnText {
    void onText(String text);
  }

  private void askText(Pieces.Part part, int title, String old, OnText answer) {
    AlertDialog.Builder builder = builder(title);
    EditText box = new EditText(builder.getContext());
    box.setText(old);
    box.setSelection(old.length());
    show(
        builder
            .setView(box)
            .setPositiveButton(
                android.R.string.ok,
                (window, which) -> later(() -> answer.onText(box.getText().toString())))
            .setNegativeButton(
                R.string.close, (window, which) -> later(() -> engine.onGesture(part::back))));
  }

  // ---------------------------------------------------------------- the camera

  void openCamera() {
    open(new Intent(service, CameraActivity.class));
  }

  /** A question about the picture of an item. */
  void askAbout(Rect place) {
    if (isLocked()) {
      return;
    }
    if (Describer.key(service).isEmpty()) {
      describe(place);
      return;
    }
    AlertDialog.Builder builder = builder(R.string.act_ask);
    EditText box = new EditText(builder.getContext());
    box.setHint(R.string.ask_hint);
    show(
        builder
            .setView(box)
            .setPositiveButton(
                android.R.string.ok,
                (window, which) -> {
                  String question = box.getText().toString().trim();
                  if (!question.isEmpty()) {
                    main.postDelayed(
                        () -> describer().ask(place, Describer.Wish.QUESTION, question),
                        2 * CLOSE_MS);
                  }
                })
            .setNegativeButton(R.string.close, null));
  }

  private static final String PLAY = "https://play.google.com/store/apps/details?id=";
  private static final String READER =
      "https://github.com/Ibrahim053/talk-access-releases/releases/latest";

  private String appName(String app) {
    try {
      android.content.pm.PackageManager apps = service.getPackageManager();
      return String.valueOf(apps.getApplicationLabel(apps.getApplicationInfo(app, 0)));
    } catch (android.content.pm.PackageManager.NameNotFoundException e) {
      return app;
    }
  }

  /** The link of the store works for everybody. The file also works without the store. */
  private void chooseSharing(String app) {
    show(
        builder(R.string.share_link)
            .setItems(
                new String[] {
                  service.getString(R.string.share_link), service.getString(R.string.share_file)
                },
                (window, which) -> main.postDelayed(() -> shareApp(app, which == 1), CLOSE_MS))
            .setNegativeButton(R.string.close, null));
  }

  void shareApp(String app, boolean asFile) {
    String title = appName(app);
    if (!asFile) {
      shareText(title, PLAY + app);
      return;
    }
    if (isLocked()) {
      return;
    }
    android.content.pm.ApplicationInfo info;
    try {
      info = service.getPackageManager().getApplicationInfo(app, 0);
    } catch (android.content.pm.PackageManager.NameNotFoundException e) {
      tell(service.getString(R.string.app_gone));
      return;
    }
    if (info.splitSourceDirs != null && info.splitSourceDirs.length > 0) {
      // Such an app is made of many files, and one of them alone cannot be installed.
      tell(service.getString(R.string.share_parts));
      return;
    }
    speaker.say(service.getString(R.string.share_wait), true);
    new Thread(
            () -> {
              java.io.File folder = new java.io.File(service.getCacheDir(), "shared");
              folder.mkdirs();
              java.io.File file = new java.io.File(folder, app + ".apk");
              try {
                for (java.io.File old : folder.listFiles()) {
                  if (old.getName().endsWith(".apk")) {
                    old.delete();
                  }
                }
                java.nio.file.Files.copy(new java.io.File(info.sourceDir).toPath(), file.toPath());
              } catch (java.io.IOException | RuntimeException e) {
                tell(service.getString(R.string.act_failed));
                return;
              }
              android.net.Uri address =
                  SharedFiles.address(service, file);
              Intent send =
                  new Intent(Intent.ACTION_SEND)
                      .setType("application/vnd.android.package-archive")
                      .putExtra(Intent.EXTRA_STREAM, address)
                      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
              send.setClipData(android.content.ClipData.newRawUri("", address));
              main.post(
                  () -> open(Intent.createChooser(
                          send, service.getString(R.string.share_app, title))
                      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
            })
        .start();
  }

  private void shareText(String title, String address) {
    if (isLocked()) {
      return;
    }
    open(
        Intent.createChooser(
            new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, title)
                .putExtra(Intent.EXTRA_TEXT, title + "\n" + address),
            service.getString(R.string.share_app, title)));
  }

  private void chooseRotorStart(String app) {
    Settings settings = Settings.get(service);
    String[] choices = new String[MainActivity.STARTS.length];
    for (int i = 0; i < choices.length; i++) {
      choices[i] = service.getString(MainActivity.STARTS[i]);
    }
    show(
        builder(R.string.rotor_here)
            .setItems(
                choices,
                (window, which) -> {
                  settings.setRotorStart(app, which);
                  tell(choices[which]);
                })
            .setNegativeButton(R.string.close, null));
  }

  private void add(List<String> titles, List<Runnable> tasks, int title, Runnable task) {
    titles.add(service.getString(title));
    tasks.add(task);
  }

  // ---------------------------------------------------------------- the items of the screen

  void collectItems() {
    engine.collect(
        (nodes, texts) ->
            main.post(
                () -> {
                  if (nodes.isEmpty()) {
                    speaker.say(service.getString(R.string.no_text), true);
                  } else {
                    showItems(nodes, texts);
                  }
                }));
  }

  /** A box to search, and under it the items that have the text. */
  private void showItems(List<AccessibilityNodeInfo> nodes, List<String> texts) {
    AlertDialog.Builder builder = builder(R.string.items);
    Context context = builder.getContext();
    List<Integer> places = new ArrayList<>();
    ArrayAdapter<String> rows =
        new ArrayAdapter<>(
            context, android.R.layout.simple_list_item_1, new ArrayList<String>());
    EditText search = new EditText(context);
    search.setHint(R.string.items_search);
    search.setSingleLine(true);
    ListView list = new ListView(context);
    list.setAdapter(rows);
    LinearLayout content = new LinearLayout(context);
    content.setOrientation(LinearLayout.VERTICAL);
    content.addView(search);
    content.addView(list);
    filter(rows, places, texts, "");
    search.addTextChangedListener(
        new TextWatcher() {
          @Override
          public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

          @Override
          public void onTextChanged(CharSequence text, int start, int before, int count) {}

          @Override
          public void afterTextChanged(Editable text) {
            filter(rows, places, texts, text.toString());
            // The count comes after the letter that was typed.
            speaker.say(service.getString(R.string.items_count, places.size()), false);
          }
        });
    AlertDialog shown =
        show(builder.setView(content).setNegativeButton(R.string.close, null));
    list.setOnItemClickListener(
        (parent, view, which, id) -> {
          AccessibilityNodeInfo node = nodes.get(places.get(which));
          if (shown != null) {
            shown.dismiss();
          }
          main.postDelayed(() -> engine.goTo(node), CLOSE_MS);
        });
  }

  // ---------------------------------------------------------------- notifications and timers

  private void showHistory() {
    if (isLocked()) {
      return;
    }
    List<String> texts = engine.history.all();
    if (texts.isEmpty()) {
      tell(service.getString(R.string.history_empty));
      return;
    }
    show(
        builder(R.string.history)
            .setItems(
                texts.toArray(new String[0]),
                (window, which) -> {
                  clips.copy(texts.get(which));
                  tell(service.getString(R.string.copied));
                })
            .setPositiveButton(
                R.string.clear,
                (window, which) -> {
                  engine.history.clear();
                  tell(service.getString(R.string.cleared));
                })
            .setNegativeButton(R.string.close, null));
  }

  private static final int[] MINUTES = {1, 3, 5, 10, 15, 20, 30, 45, 60, 90};

  private void showTimers() {
    Timers timers = service.timers();
    List<String> titles = new ArrayList<>();
    List<Runnable> tasks = new ArrayList<>();
    if (timers.isRunning()) {
      titles.add(service.getString(R.string.timer_stop, timers.left()));
      tasks.add(
          () -> {
            timers.stop();
            tell(service.getString(R.string.timer_stopped));
          });
    }
    titles.add(service.getString(R.string.timer_tell));
    tasks.add(() -> main.post(() -> chooseMinutes(R.string.timer_tell, timers::tellAfter)));
    titles.add(service.getString(R.string.timer_sleep));
    tasks.add(() -> main.post(() -> chooseMinutes(R.string.timer_sleep, timers::sleepAfter)));
    show(
        builder(R.string.timer)
            .setItems(titles.toArray(new String[0]), (window, which) -> tasks.get(which).run())
            .setNegativeButton(R.string.close, null));
  }

  private interface OnMinutes {
    void onMinutes(int minutes);
  }

  private void chooseMinutes(int title, OnMinutes answer) {
    String[] titles = new String[MINUTES.length];
    for (int i = 0; i < titles.length; i++) {
      titles[i] = service.getString(R.string.minutes, MINUTES[i]);
    }
    show(
        builder(title)
            .setItems(
                titles,
                (window, which) -> {
                  answer.onMinutes(MINUTES[which]);
                  tell(service.getString(R.string.timer_set, MINUTES[which]));
                })
            .setNegativeButton(R.string.close, null));
  }

  // ---------------------------------------------------------------- the name of an item

  void askName(String key) {
    if (key.isEmpty()) {
      tell(service.getString(R.string.no_text));
      return;
    }
    if (isLocked()) {
      return;
    }
    String old = Labels.get(key);
    AlertDialog.Builder builder = builder(R.string.label);
    EditText box = new EditText(builder.getContext());
    box.setHint(R.string.label_name);
    box.setSingleLine(true);
    box.setText(old);
    builder
        .setView(box)
        .setPositiveButton(
            android.R.string.ok, (window, which) -> saveName(key, box.getText().toString().trim()))
        .setNegativeButton(R.string.close, null);
    if (!old.isEmpty()) {
      builder.setNeutralButton(R.string.delete, (window, which) -> saveName(key, ""));
    }
    show(builder);
  }

  private void saveName(String key, String name) {
    Labels.save(service, key, name);
    tell(name.isEmpty()
        ? service.getString(R.string.deleted_one)
        : service.getString(R.string.label_saved, name));
  }

  private static void filter(
      ArrayAdapter<String> rows, List<Integer> places, List<String> texts, String search) {
    String wanted = simple(search);
    places.clear();
    rows.setNotifyOnChange(false);
    rows.clear();
    for (int i = 0; i < texts.size(); i++) {
      if (simple(texts.get(i)).contains(wanted)) {
        places.add(i);
        rows.add(texts.get(i));
      }
    }
    rows.notifyDataSetChanged();
  }

  /** Arabic is written with and without its marks and hamzas, so a search does not look at them. */
  static String simple(String text) {
    StringBuilder result = new StringBuilder(text.length());
    for (char c : text.toLowerCase(Locale.ROOT).toCharArray()) {
      if (c >= '\u064B' && c <= '\u0652' || c == '\u0640') {
        continue;
      }
      if (c == '\u0623' || c == '\u0625' || c == '\u0622') {
        c = '\u0627';
      } else if (c == '\u0629') {
        c = '\u0647';
      } else if (c == '\u0649') {
        c = '\u064A';
      }
      result.append(c);
    }
    return result.toString().trim();
  }

  // ---------------------------------------------------------------- marks in long pages

  /** The place of the reader comes first, and then what was marked, in this app first. */
  void showMarks(Bookmarks marks, Bookmarks.Mark here) {
    if (isLocked()) {
      return;
    }
    List<String> titles = new ArrayList<>();
    List<Runnable> tasks = new ArrayList<>();
    if (here != null) {
      titles.add(service.getString(R.string.mark_here, here.text));
      tasks.add(
          () -> {
            Bookmarks.add(service, here);
            tell(service.getString(R.string.mark_saved));
          });
    }
    List<Bookmarks.Mark> all = Bookmarks.all(service);
    String app = here == null ? "" : here.app;
    for (boolean own : new boolean[] {true, false}) {
      for (Bookmarks.Mark mark : all) {
        if (mark.app.equals(app) == own) {
          titles.add(
              mark.text + ", " + (mark.title.isEmpty() ? appName(mark.app) : mark.title));
          tasks.add(() -> showMark(marks, mark));
        }
      }
    }
    if (titles.isEmpty()) {
      tell(service.getString(R.string.marks_none));
      return;
    }
    show(
        builder(R.string.bookmarks)
            .setItems(
                titles.toArray(new String[0]), (window, which) -> main.post(tasks.get(which)))
            .setNegativeButton(R.string.close, null));
  }

  private void showMark(Bookmarks marks, Bookmarks.Mark mark) {
    show(
        builder(R.string.bookmarks)
            .setItems(
                new String[] {
                  service.getString(R.string.mark_go), service.getString(R.string.delete)
                },
                (window, which) -> {
                  if (which == 0) {
                    main.postDelayed(() -> marks.goTo(mark), 2 * CLOSE_MS);
                  } else {
                    Bookmarks.delete(service, mark);
                    tell(service.getString(R.string.deleted_one));
                  }
                })
            .setNegativeButton(R.string.close, null));
  }

  // ---------------------------------------------------------------- text in pictures

  private void showOcr() {
    String[] choices = {
      service.getString(R.string.ocr_item), service.getString(R.string.ocr_screen)
    };
    show(
        builder(R.string.ocr)
            .setItems(
                choices,
                (window, which) ->
                    main.postDelayed(
                        () ->
                            service.perform(which == 0 ? Gesture.OCR_ITEM : Gesture.OCR_SCREEN),
                        2 * CLOSE_MS))
            .setNegativeButton(R.string.close, null));
  }

  void chooseLink(List<Links.Link> links) {
    String[] names = new String[links.size()];
    for (int i = 0; i < names.length; i++) {
      names[i] = links.get(i).text;
    }
    show(
        builder(R.string.links_choose)
            .setItems(
                names,
                (window, which) ->
                    main.postDelayed(
                        () -> engine.onGesture(() -> links.get(which).open()), CLOSE_MS))
            .setNegativeButton(R.string.close, null));
  }

  private void showDescribe() {
    if (isLocked()) {
      return;
    }
    int[] texts = {
      R.string.describe_item, R.string.describe_screen, R.string.describe_eyes_item,
      R.string.describe_eyes_screen, R.string.describe_send, R.string.act_ask_screen,
      R.string.act_explore_screen
    };
    String[] choices = new String[texts.length];
    for (int i = 0; i < texts.length; i++) {
      choices[i] = service.getString(texts[i]);
    }
    show(
        builder(R.string.describe)
            .setItems(
                choices,
                (window, which) -> main.postDelayed(() -> describe(which), 2 * CLOSE_MS))
            .setNegativeButton(R.string.close, null));
  }

  private void describe(int which) {
    if (which == 1) {
      describe(null);
      return;
    }
    if (which == 5) {
      askAbout(null);
      return;
    }
    if (which == 6) {
      explore(null);
      return;
    }
    if (which == 3) {
      describer().send(null, Describer.BE_MY_EYES);
      return;
    }
    engine.onGesture(
        () -> {
          Rect place = engine.itemPlace();
          main.post(
              () -> {
                if (place == null) {
                  tell(service.getString(R.string.no_text));
                } else if (which == 0) {
                  describe(place);
                } else {
                  describer().send(place, which == 4 ? "" : Describer.BE_MY_EYES);
                }
              });
        });
  }

  private Describer describer;

  private Describer describer() {
    if (describer == null) {
      describer = new Describer(service, service.curtain(), this::tell);
    }
    return describer;
  }

  /** Says what the picture of the area shows, or of the whole screen when it is null. */
  void describe(Rect area) {
    if (isLocked()) {
      return;
    }
    if (Describer.key(service).isEmpty()) {
      tell(service.getString(R.string.describe_no_key));
      open(new Intent(service, MainActivity.class).putExtra(MainActivity.SECTION, 6));
      return;
    }
    describer().ask(area);
  }

  void explore(Rect area) {
    if (isLocked()) {
      return;
    }
    if (Describer.key(service).isEmpty() && !Describer.isTest()) {
      describe(area);
      return;
    }
    describer().explore(area);
  }

  /** Reads the area, or the whole screen when it is null. */
  void readPicture(Rect area) {
    if (!textReader.isSupported()) {
      tell(service.getString(R.string.ocr_old));
      return;
    }
    if (textReader.isLoading()) {
      tell(service.getString(R.string.ocr_loading, 0));
      return;
    }
    if (!textReader.isReady()) {
      if (!isLocked()) {
        askForTextReader(area);
      }
      return;
    }
    speaker.say(service.getString(R.string.ocr_wait), true);
    textReader.read(
        area,
        (lines, error) -> {
          if (lines == null) {
            speaker.say(service.getString(R.string.ocr_failed, error), true);
          } else if (lines.isEmpty()) {
            speaker.say(service.getString(R.string.ocr_nothing), true);
          } else if (area != null) {
            StringBuilder text = new StringBuilder();
            for (TextReader.Line line : lines) {
              text.append(line.text).append("\n");
            }
            speaker.say(text.toString().trim(), true);
          } else {
            showLines(lines);
          }
        });
  }

  private void askForTextReader(Rect area) {
    show(
        builder(R.string.ocr)
            .setMessage(service.getString(R.string.ocr_ask, textReader.megabytes()))
            .setPositiveButton(
                R.string.ocr_yes,
                (window, which) -> {
                  tell(service.getString(R.string.ocr_loading, 0));
                  textReader.download(
                      new TextReader.Progress() {
                        @Override
                        public void onProgress(int percent) {
                          speaker.say(service.getString(R.string.ocr_loading, percent), false);
                        }

                        @Override
                        public void onEnd(String error) {
                          if (error == null) {
                            readPicture(area);
                          } else {
                            speaker.say(service.getString(R.string.ocr_failed, error), true);
                          }
                        }
                      });
                })
            .setNegativeButton(R.string.close, null));
  }

  /** Pressing a line touches the screen at its place. */
  private void showLines(List<TextReader.Line> lines) {
    String[] texts = new String[lines.size()];
    for (int i = 0; i < texts.length; i++) {
      texts[i] = lines.get(i).text;
    }
    show(
        builder(R.string.ocr_found)
            .setItems(
                texts,
                (window, which) ->
                    main.postDelayed(() -> engine.touch(lines.get(which).place), 2 * CLOSE_MS))
            .setNegativeButton(R.string.close, null));
  }

  // ---------------------------------------------------------------- the translation

  void translate(String text) {
    if (text.isEmpty()) {
      tell(service.getString(R.string.no_text));
      return;
    }
    SharedPreferences stored = Settings.get(service).stored;
    if (stored.getBoolean(TRANSLATE_ALLOWED, false)) {
      askTranslator(text);
      return;
    }
    if (isLocked()) {
      return;
    }
    show(
        builder(R.string.translate)
            .setMessage(R.string.translate_ask)
            .setPositiveButton(
                R.string.translate_yes,
                (window, which) -> {
                  stored.edit().putBoolean(TRANSLATE_ALLOWED, true).apply();
                  askTranslator(text);
                })
            .setNegativeButton(R.string.close, null));
  }

  private void askTranslator(String text) {
    if (translator == null) {
      translator = new Translator();
    }
    tell(service.getString(R.string.translate_wait));
    translator.translate(
        text,
        (result, error) ->
            tell(result == null ? service.getString(R.string.translate_failed, error) : result));
  }

  // ---------------------------------------------------------------- the clipboard

  void openClips(AccessibilityNodeInfo editor) {
    this.editor = editor;
    showClips(Clips.RECENT);
  }

  private void showClips(String list) {
    if (isLocked()) {
      return;
    }
    boolean recent = list.equals(Clips.RECENT);
    List<String> texts = new ArrayList<>();
    AlertDialog.Builder builder = builder(recent ? R.string.clipboard : R.string.favorites);
    ArrayAdapter<String> rows =
        new ArrayAdapter<>(
            builder.getContext(), android.R.layout.simple_list_item_1, new ArrayList<String>());
    fill(rows, texts, list);
    builder
        .setAdapter(rows, (window, which) -> use(texts.get(which)))
        .setNegativeButton(R.string.close, null)
        .setNeutralButton(
            recent ? R.string.favorites : R.string.clipboard,
            (window, which) ->
                main.post(() -> showClips(recent ? Clips.FAVORITES : Clips.RECENT)));
    if (recent) {
      builder.setPositiveButton(R.string.clear, (window, which) -> clearClips());
    }
    AlertDialog shown = show(builder);
    if (shown == null) {
      return;
    }
    shown
        .getListView()
        .setOnItemLongClickListener(
            (parent, view, which, id) -> {
              shown.dismiss();
              showChoices(list, texts.get(which));
              return true;
            });
    shown
        .getWindow()
        .getDecorView()
        .getViewTreeObserver()
        .addOnWindowFocusChangeListener(
            focused -> {
              // Android lets the reader see the clipboard while its own window is in front.
              if (focused && recent) {
                clips.readBoard();
                fill(rows, texts, list);
              }
              if (focused && texts.isEmpty()) {
                speaker.say(service.getString(R.string.clipboard_empty), true);
              }
            });
  }

  private void fill(ArrayAdapter<String> rows, List<String> texts, String list) {
    List<String> now = clips.list(list);
    if (now.equals(texts) && !texts.isEmpty()) {
      return;
    }
    texts.clear();
    texts.addAll(now);
    rows.setNotifyOnChange(false);
    rows.clear();
    for (String text : texts) {
      rows.add(text.length() > SHOWN ? text.substring(0, SHOWN) : text);
    }
    rows.notifyDataSetChanged();
  }

  private void clearClips() {
    clips.clear(Clips.RECENT);
    tell(service.getString(R.string.cleared));
  }

  private void showChoices(String list, String text) {
    boolean recent = list.equals(Clips.RECENT);
    String[] titles = {
      service.getString(recent ? R.string.favorite_add : R.string.act_copy),
      service.getString(R.string.delete)
    };
    show(
        builder(R.string.choices)
            .setItems(
                titles,
                (window, which) -> {
                  if (which == 1) {
                    clips.remove(list, text);
                    tell(service.getString(R.string.deleted_one));
                  } else if (recent) {
                    clips.add(Clips.FAVORITES, text);
                    tell(service.getString(R.string.favorite_added));
                  } else {
                    tell(copyText(text));
                  }
                })
            .setNegativeButton(R.string.close, null));
  }

  /** Puts the text into the box where the user was writing, or only copies it. */
  private void use(String text) {
    String copied = copyText(text);
    AccessibilityNodeInfo box = editor;
    main.postDelayed(
        () -> {
          boolean pasted =
              box != null && box.refresh()
                  && (box.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                      || engine.typing().edits.insertCopied(box));
          speaker.say(pasted ? service.getString(R.string.pasted) : copied, true);
        },
        CLOSE_MS);
  }

  private String copyText(String text) {
    return service.getString(clips.copy(text) ? R.string.copied : R.string.no_text);
  }

  // ---------------------------------------------------------------- small things

  private String spell(String text) {
    String[] names = service.getResources().getStringArray(R.array.symbol_names);
    StringBuilder letters = new StringBuilder();
    for (int i = 0; i < text.length() && i < SHOWN; i++) {
      if (!Character.isWhitespace(text.charAt(i))) {
        letters.append(Rotor.spell(text.substring(i, i + 1), names)).append(", ");
      }
    }
    return letters.toString();
  }

  void openSettings() {
    open(new Intent(service, MainActivity.class));
  }

  private void open(Intent intent) {
    if (!isLocked()) {
      service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
  }

  /** Whoever holds a locked phone must not see what its owner has copied. */
  private boolean isLocked() {
    KeyguardManager lock = (KeyguardManager) service.getSystemService(Context.KEYGUARD_SERVICE);
    if (lock == null || !lock.isKeyguardLocked()) {
      return false;
    }
    tell(service.getString(R.string.unlock_first));
    return true;
  }

  private void tell(String text) {
    main.postDelayed(() -> speaker.say(text, true), CLOSE_MS);
  }

  private AlertDialog.Builder builder(int title) {
    return new AlertDialog.Builder(service, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(title);
  }

  private AlertDialog show(AlertDialog.Builder builder) {
    if (dialog != null) {
      dialog.dismiss();
    }
    AlertDialog created = builder.create();
    created
        .getWindow()
        .setType(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1
                ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                : WindowManager.LayoutParams.TYPE_TOAST);
    try {
      created.show();
    } catch (RuntimeException e) {
      Errors.save(service, e, "skipped");
      speaker.play(Sounds.ERROR);
      speaker.say(service.getString(R.string.act_failed), true);
      return null;
    }
    dialog = created;
    created.setOnDismissListener(
        window -> {
          int did = service.gestureCount;
          main.postDelayed(
              () -> {
                if (!isShowing() && service.gestureCount == did) {
                  service.backToItem(null);
                }
              },
              900);
        });
    return created;
  }
}
