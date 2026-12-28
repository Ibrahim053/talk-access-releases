/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.AlertDialog;
import android.app.ListActivity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import android.view.View;
import com.talkaccess.ext.ExtensionStore;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * Changes what the gestures do. Without an app it shows the apps and the packs, and with one it
 * shows the gestures of this app.
 */
public final class GestureActivity extends ListActivity {

  private static final String APP = "app";

  private final List<Runnable> tasks = new ArrayList<>();
  private ArrayAdapter<String> rows;
  private Schemes schemes;

  /** Null for the first screen. */
  private String app;

  /** An empty name means all apps. */
  static Intent forApp(Context context, String app) {
    return new Intent(context, GestureActivity.class).putExtra(APP, app);
  }

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    schemes = Schemes.get(this);
    app = getIntent().getStringExtra(APP);
    if (app == null) {
      setTitle(R.string.gestures_change);
    } else {
      setTitle(getString(R.string.gestures_of, appName(app)));
    }
    getListView().setFitsSystemWindows(true);
    rows =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
    setListAdapter(rows);
  }

  @Override
  protected void onResume() {
    super.onResume();
    fill();
  }

  private void fill() {
    rows.setNotifyOnChange(false);
    rows.clear();
    tasks.clear();
    if (app == null) {
      fillStart();
    } else {
      fillGestures();
    }
    rows.notifyDataSetChanged();
  }

  @Override
  protected void onListItemClick(ListView list, View view, int place, long id) {
    tasks.get(place).run();
  }

  private void add(String text, Runnable task) {
    rows.add(text);
    tasks.add(task);
  }

  // ---------------------------------------------------------------- the first screen

  private void fillStart() {
    add(
        getString(R.string.gestures_count, appName(Schemes.ALL), schemes.count(Schemes.ALL)),
        () -> startActivity(forApp(this, Schemes.ALL)));
    for (String name : schemes.apps()) {
      add(
          getString(R.string.gestures_count, appName(name), schemes.count(name)),
          () -> startActivity(forApp(this, name)));
    }
    add(
        getString(R.string.gestures_app),
        () -> chooseApp(name -> startActivity(forApp(this, name))));
    add(getString(R.string.pack_keep), this::keepPack);
    for (String pack : schemes.packs()) {
      add(getString(R.string.pack, pack), () -> showPack(pack));
    }
    add(getString(R.string.pack_take), this::takePack);
  }

  private void keepPack() {
    EditText name = new EditText(this);
    name.setHint(R.string.pack_name);
    name.setSingleLine(true);
    new AlertDialog.Builder(this)
        .setTitle(R.string.pack_keep)
        .setView(name)
        .setPositiveButton(
            android.R.string.ok,
            (dialog, which) -> {
              String text = name.getText().toString().trim();
              if (!text.isEmpty()) {
                schemes.keep(text);
                fill();
              }
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void showPack(String pack) {
    String[] choices = {
      getString(R.string.pack_use), getString(R.string.pack_share), getString(R.string.delete)
    };
    new AlertDialog.Builder(this)
        .setTitle(pack)
        .setItems(
            choices,
            (dialog, which) -> {
              if (which == 0) {
                schemes.use(pack);
                tell(getString(R.string.pack_used, pack));
              } else if (which == 1) {
                startActivity(
                    Intent.createChooser(
                        new Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, schemes.share(pack)),
                        null));
              } else {
                schemes.delete(pack);
                tell(getString(R.string.deleted_one));
              }
              fill();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  /** A pack comes as a text, so it can be sent with any app. */
  private void takePack() {
    android.content.ClipboardManager board =
        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
    android.content.ClipData copied = board.getPrimaryClip();
    CharSequence text =
        copied == null || copied.getItemCount() == 0 ? null : copied.getItemAt(0).coerceToText(this);
    String name = schemes.take(text);
    tell(name == null ? getString(R.string.pack_wrong) : getString(R.string.pack_taken, name));
    fill();
  }

  // ---------------------------------------------------------------- the gestures of an app

  private void fillGestures() {
    String[] names = getResources().getStringArray(R.array.gesture_names);
    int[] ids = Schemes.ids();
    for (int i = 0; i < ids.length; i++) {
      int gesture = ids[i];
      String name = names[i];
      add(
          getString(R.string.gesture_does, name, describe(gesture)),
          () -> chooseAction(name, gesture));
    }
    if (schemes.count(app) > 0) {
      add(
          getString(R.string.gestures_clear),
          () -> {
            schemes.clear(app);
            tell(getString(R.string.gestures_cleared));
            fill();
          });
    }
  }

  private String describe(int gesture) {
    String action = schemes.action(app, gesture);
    return action == null
        ? getString(R.string.gesture_usual, actionName(usual(gesture)))
        : actionName(action);
  }

  /** What the gesture does when it is not changed here. */
  private String usual(int gesture) {
    String all = app.isEmpty() ? null : schemes.action(Schemes.ALL, gesture);
    if (all != null) {
      return all;
    }
    Settings settings = Settings.get(this);
    Gesture usual = Gesture.of(gesture, settings.movement, settings.layout);
    return usual == null ? Gesture.NOTHING.name() : usual.name();
  }

  private String actionName(String action) {
    if (action.startsWith(Schemes.APP)) {
      return getString(R.string.gesture_opens, appName(action.substring(Schemes.APP.length())));
    }
    if (action.startsWith(Schemes.RUN)) {
      return getString(R.string.gesture_runs, action.substring(action.indexOf('/') + 1));
    }
    Gesture known = Gesture.named(action);
    return getResources()
        .getStringArray(R.array.action_names)[(known == null ? Gesture.NOTHING : known).ordinal()];
  }

  private void chooseAction(String name, int gesture) {
    List<String> labels = new ArrayList<>();
    List<String> actions = new ArrayList<>();
    labels.add(getString(R.string.gesture_usual, actionName(usual(gesture))));
    actions.add(null);
    for (Gesture action : Gesture.values()) {
      if (action.isSupported()) {
        labels.add(actionName(action.name()));
        actions.add(action.name());
      }
    }
    ExtensionStore store = new ExtensionStore(this);
    for (ExtensionStore.Kind kind : ExtensionStore.Kind.values()) {
      for (String extension :
          kind == ExtensionStore.Kind.VOICE ? new ArrayList<String>() : store.list(kind)) {
        String action = Schemes.RUN + kind.name() + "/" + extension;
        labels.add(actionName(action));
        actions.add(action);
      }
    }
    labels.add(getString(R.string.gesture_open_app));
    new AlertDialog.Builder(this)
        .setTitle(name)
        .setItems(
            labels.toArray(new String[0]),
            (dialog, which) -> {
              if (which < actions.size()) {
                change(gesture, actions.get(which));
              } else {
                chooseApp(chosen -> change(gesture, Schemes.APP + chosen));
              }
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void change(int gesture, String action) {
    schemes.set(app, gesture, action);
    fill();
  }

  // ---------------------------------------------------------------- apps

  private interface OnApp {
    void onApp(String name);
  }

  private void chooseApp(OnApp answer) {
    PackageManager manager = getPackageManager();
    TreeMap<String, String> found = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    for (ResolveInfo info :
        manager.queryIntentActivities(
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
      String label = String.valueOf(info.loadLabel(manager));
      String name = info.activityInfo.packageName;
      found.put(found.containsKey(label) ? label + ", " + name : label, name);
    }
    List<String> names = new ArrayList<>(found.values());
    new AlertDialog.Builder(this)
        .setTitle(R.string.gesture_open_app)
        .setItems(
            found.keySet().toArray(new String[0]),
            (dialog, which) -> answer.onApp(names.get(which)))
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private String appName(String name) {
    if (name.isEmpty()) {
      return getString(R.string.gestures_all);
    }
    PackageManager manager = getPackageManager();
    try {
      return String.valueOf(manager.getApplicationLabel(manager.getApplicationInfo(name, 0)));
    } catch (PackageManager.NameNotFoundException e) {
      return name;
    }
  }

  private void tell(String text) {
    Toast.makeText(this, text, Toast.LENGTH_LONG).show();
  }
}
