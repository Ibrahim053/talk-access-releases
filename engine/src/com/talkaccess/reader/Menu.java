/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ArrayAdapter;
import java.util.ArrayList;
import java.util.List;

/** The one menu of the reader. It lies over the app, so the app keeps its place. */
final class Menu {

  private static final int SHOWN = 200;

  /** The window of the menu needs a moment to go away before something is spoken or pasted. */
  private static final long CLOSE_MS = 350;

  private final ReaderService service;
  private final Speaker speaker;
  private final Clips clips;
  private final Handler main = new Handler(Looper.getMainLooper());
  private AlertDialog dialog;

  /** The box in which the user was writing when the menu opened. */
  private AccessibilityNodeInfo editor;

  /** What was spoken before the menu opened. */
  private String spoken = "";

  Menu(ReaderService service, Speaker speaker) {
    this.service = service;
    this.speaker = speaker;
    clips = Clips.get(service);
  }

  void close() {
    main.removeCallbacksAndMessages(null);
    if (dialog != null) {
      dialog.dismiss();
      dialog = null;
    }
  }

  void open(AccessibilityNodeInfo editor, String spoken) {
    this.editor = editor;
    this.spoken = spoken;
    List<String> titles = new ArrayList<>();
    List<Runnable> tasks = new ArrayList<>();
    add(titles, tasks, R.string.clipboard, () -> showClips(Clips.RECENT));
    if (!spoken.isEmpty()) {
      add(titles, tasks, R.string.last_copy, () -> tell(copyText(spoken)));
      add(titles, tasks, R.string.last_repeat, () -> tell(spoken));
      add(titles, tasks, R.string.last_spell, () -> tell(spell(spoken)));
    }
    add(titles, tasks, R.string.time_battery, () -> tell(service.time()));
    add(titles, tasks, R.string.settings, this::openSettings);
    show(
        builder(R.string.menu)
            .setItems(
                titles.toArray(new String[0]), (window, which) -> main.post(tasks.get(which)))
            .setNegativeButton(R.string.close, null));
  }

  private void add(List<String> titles, List<Runnable> tasks, int title, Runnable task) {
    titles.add(service.getString(title));
    tasks.add(task);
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
                  && box.performAction(AccessibilityNodeInfo.ACTION_PASTE);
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

  private void openSettings() {
    if (!isLocked()) {
      service.startActivity(
          new Intent(service, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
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
      speaker.say(service.getString(R.string.act_failed), true);
      return null;
    }
    dialog = created;
    return created;
  }
}
