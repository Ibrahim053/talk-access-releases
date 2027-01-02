/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.AlertDialog;
import android.app.ListActivity;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import java.util.ArrayList;
import java.util.List;

/** Here the user chooses what the keys of a connected keyboard do. */
public final class ShortcutActivity extends ListActivity {

  private final List<Runnable> tasks = new ArrayList<>();
  private ArrayAdapter<String> rows;
  private AlertDialog question;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.shortcuts);
    getListView().setFitsSystemWindows(true);
    rows =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
    setListAdapter(rows);
    fill();
  }

  @Override
  protected void onPause() {
    super.onPause();
    Shortcuts.taker = null;
    if (question != null) {
      question.dismiss();
    }
  }

  @Override
  protected void onListItemClick(ListView list, View view, int place, long id) {
    tasks.get(place).run();
  }

  private void add(String text, Runnable task) {
    rows.add(text);
    tasks.add(task);
  }

  private void fill() {
    rows.setNotifyOnChange(false);
    rows.clear();
    tasks.clear();
    add(getString(R.string.shortcut_add), this::askForKeys);
    boolean changed = false;
    for (String shortcut : Shortcuts.all(this)) {
      String own = Shortcuts.action(this, shortcut);
      changed |= own != null;
      add(
          getString(
              own == null ? R.string.gesture_does : R.string.shortcut_own,
              Shortcuts.name(this, shortcut), own == null ? usual(shortcut) : name(own)),
          () -> chooseAction(shortcut));
    }
    if (changed) {
      add(getString(R.string.shortcuts_clear), () -> {
        Shortcuts.clear(this);
        fill();
      });
    }
    rows.notifyDataSetChanged();
  }

  private String name(String action) {
    return action.equals(Gesture.NOTHING.name())
        ? getString(R.string.shortcut_app) : GestureActivity.actionName(this, action);
  }

  private String usual(String shortcut) {
    Gesture usual = Shortcuts.usual(shortcut);
    return name((usual == null ? Gesture.NOTHING : usual).name());
  }

  private void askForKeys() {
    question =
        new AlertDialog.Builder(this)
            .setTitle(R.string.shortcut_add)
            .setMessage(
                ReaderService.running ? R.string.shortcut_press : R.string.status_off)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener(window -> Shortcuts.taker = null)
            .show();
    AlertDialog shown = question;
    Shortcuts.taker =
        shortcut -> {
          if (shortcut == null) {
            shown.setMessage(getString(R.string.shortcut_wrong));
            shown.getWindow().getDecorView().announceForAccessibility(
                getString(R.string.shortcut_wrong));
            return;
          }
          shown.dismiss();
          chooseAction(shortcut);
        };
  }

  private void chooseAction(String shortcut) {
    List<String> labels = new ArrayList<>();
    List<String> actions = new ArrayList<>();
    labels.add(getString(R.string.gesture_usual, usual(shortcut)));
    actions.add(null);
    labels.add(getString(R.string.shortcut_app));
    actions.add(Gesture.NOTHING.name());
    for (Gesture action : Gesture.values()) {
      if (action.isSupported() && action != Gesture.NOTHING && action != Gesture.PASS) {
        labels.add(name(action.name()));
        actions.add(action.name());
      }
    }
    labels.add(getString(R.string.gesture_open_app));
    question =
        new AlertDialog.Builder(this)
            .setTitle(Shortcuts.name(this, shortcut))
            .setItems(
                labels.toArray(new String[0]),
                (dialog, which) -> {
                  if (which < actions.size()) {
                    change(shortcut, actions.get(which));
                  } else {
                    GestureActivity.chooseApp(
                        this, chosen -> change(shortcut, Schemes.APP + chosen));
                  }
                })
            .setNegativeButton(android.R.string.cancel, null)
            .show();
  }

  private void change(String shortcut, String action) {
    Shortcuts.set(this, shortcut, action);
    fill();
  }
}
