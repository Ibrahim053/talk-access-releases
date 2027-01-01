/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.talkaccess.reader.R;
import com.talkaccess.ext.ExtensionManager;
import com.talkaccess.ext.ExtensionStore;
import com.talkaccess.ext.ExtensionStore.ImportException;
import com.talkaccess.ext.ExtensionStore.Imported;
import com.talkaccess.ext.ExtensionStore.Kind;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Adds, runs and removes extensions, tools and commands. */
public final class ExtensionsActivity extends Activity {

  private static final int PICK = 1;
  /** Time for the app behind this screen to come back. */
  private static final long BACK_MS = 900;

  private ExtensionStore store;
  private LinearLayout content;

  /** The extension that the user worked on. The reader goes back to it. */
  private String last;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.ta_extensions);
    store = new ExtensionStore(this);

    int padding = Math.round(16 * getResources().getDisplayMetrics().density);
    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    layout.setPadding(padding, padding, padding, padding);
    layout.setFitsSystemWindows(true);
    addText(layout, getString(R.string.ta_ext_help), false);
    addButton(layout, getString(R.string.ta_ext_add), view -> pick());
    addButton(layout, getString(R.string.ta_command_new), view -> edit(null));
    addButton(layout, getString(R.string.ta_voice_project_new), view -> editVoice(null));
    Button sort = new Button(this);
    sort.setAllCaps(false);
    sort.setText(getString(R.string.sort_by, getString(ORDERS[store.order()])));
    sort.setOnClickListener(view -> chooseOrder(sort));
    layout.addView(sort, matchWidth());
    content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    layout.addView(content);
    ScrollView scroll = new ScrollView(this);
    scroll.addView(layout);
    setContentView(scroll);

    if (state == null) {
      openFrom(getIntent());
    }
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    openFrom(intent);
  }

  @Override
  protected void onResume() {
    super.onResume();
    refresh();
  }

  private static final int[] ORDERS = {R.string.sort_used, R.string.sort_added, R.string.sort_name};

  private void chooseOrder(Button button) {
    String[] names = new String[ORDERS.length];
    for (int i = 0; i < names.length; i++) {
      names[i] = getString(ORDERS[i]);
    }
    new AlertDialog.Builder(this)
        .setTitle(getString(R.string.sort_by, "").replace(":", "").trim())
        .setSingleChoiceItems(
            names,
            store.order(),
            (dialog, which) -> {
              store.setOrder(which);
              button.setText(getString(R.string.sort_by, names[which]));
              dialog.dismiss();
              refresh();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void refresh() {
    content.removeAllViews();
    addKind(Kind.PLUGIN, R.string.ta_plugins);
    addKind(Kind.TOOL, R.string.ta_tools);
    addKind(Kind.COMMAND, R.string.ta_commands);
    addKind(Kind.VOICE, R.string.ta_voice_projects);
    String error = ExtensionManager.LastError.get();
    if (error != null) {
      addText(content, getString(R.string.ta_ext_last_error), true);
      addButton(content, getString(R.string.ta_crash_copy), view -> copy(error));
    }
    if (last != null) {
      ScreenFocus.moveTo(content, last);
    }
  }

  private void addKind(Kind kind, int title) {
    List<String> names = store.list(kind);
    addText(content, getString(title), true);
    if (names.isEmpty()) {
      addText(content, getString(R.string.ta_ext_none), false);
    }
    for (String name : names) {
      addButton(content, name, view -> showOptions(kind, name));
    }
  }

  // ---------------------------------------------------------------- one extension

  private void showOptions(Kind kind, String name) {
    last = name;
    List<String> labels = new ArrayList<>();
    List<Runnable> tasks = new ArrayList<>();
    boolean runs = kind != Kind.VOICE;
    if (runs && (ExtensionManager.get() != null || kind == Kind.TOOL)) {
      labels.add(getString(R.string.ta_ext_run));
      tasks.add(() -> run(kind, name));
    }
    if (kind == Kind.COMMAND) {
      labels.add(getString(R.string.ta_edit));
      tasks.add(() -> edit(name));
    }
    if (kind == Kind.VOICE) {
      labels.add(getString(R.string.ta_edit));
      tasks.add(() -> editVoice(name));
    }
    labels.add(getString(R.string.ta_rename));
    tasks.add(() -> rename(kind, name));
    labels.add(getString(R.string.ta_share));
    tasks.add(() -> share(kind, name));
    labels.add(getString(R.string.ta_delete));
    tasks.add(() -> delete(kind, name));
    new AlertDialog.Builder(this)
        .setTitle(name)
        .setItems(labels.toArray(new String[0]), (dialog, which) -> tasks.get(which).run())
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void run(Kind kind, String name) {
    ExtensionManager manager = ExtensionManager.get();
    if (kind == Kind.TOOL) {
      if (manager != null) {
        manager.run(kind, name, null);
      } else {
        com.talkaccess.ext.compat.LuaActivity.open(this, store.file(kind, name), new String[0]);
      }
      return;
    }
    if (manager == null) {
      return;
    }
    // Extensions work on the app behind this screen.
    moveTaskToBack(true);
    new Handler(Looper.getMainLooper())
        .postDelayed(() -> manager.run(kind, name, manager.host().focus()), BACK_MS);
  }

  private void rename(Kind kind, String name) {
    EditText box = new EditText(this);
    box.setHint(R.string.ta_name);
    box.setText(name);
    box.setSingleLine(true);
    new AlertDialog.Builder(this)
        .setTitle(R.string.ta_rename)
        .setView(box)
        .setPositiveButton(
            android.R.string.ok,
            (dialog, which) -> {
              String renamed = store.rename(kind, name, box.getText().toString());
              if (renamed == null) {
                toast(getString(R.string.ta_rename_failed));
              } else {
                ExtensionManager.renamed(this, kind, name, renamed);
                last = renamed;
              }
              refresh();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void share(Kind kind, String name) {
    try {
      File file = store.export(kind, name);
      Uri uri = SharedFiles.address(this, file);
      Intent send =
          new Intent(Intent.ACTION_SEND)
              .setType("application/octet-stream")
              .putExtra(Intent.EXTRA_STREAM, uri)
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      send.setClipData(ClipData.newRawUri(null, uri));
      startActivity(Intent.createChooser(send, name));
    } catch (IOException | IllegalArgumentException e) {
      toast(getString(R.string.ta_ext_failed, name));
    }
  }

  private void delete(Kind kind, String name) {
    new AlertDialog.Builder(this)
        .setTitle(getString(R.string.ta_delete_question, name))
        .setPositiveButton(
            R.string.ta_delete,
            (dialog, which) -> {
              store.delete(kind, name);
              ExtensionManager.renamed(this, kind, name, null);
              toast(getString(R.string.ta_deleted));
              refresh();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  /** Writes the code of a project for sentences. A new one starts with a small example. */
  private void editVoice(String name) {
    String code;
    try {
      code = name == null ? getString(R.string.ta_voice_project_example) : store.readVoice(name);
    } catch (IOException e) {
      toast(getString(R.string.ta_ext_failed, name));
      return;
    }
    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    EditText nameBox = new EditText(this);
    nameBox.setHint(R.string.ta_name);
    nameBox.setSingleLine(true);
    nameBox.setText(name);
    // Another name belongs to the rename option.
    nameBox.setEnabled(name == null);
    EditText codeBox = new EditText(this);
    codeBox.setHint(R.string.ta_voice_project_code);
    codeBox.setInputType(
        InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    codeBox.setMinLines(4);
    codeBox.setText(code);
    layout.addView(nameBox, matchWidth());
    layout.addView(codeBox, matchWidth());
    ScrollView scroll = new ScrollView(this);
    scroll.addView(layout);
    new AlertDialog.Builder(this)
        .setTitle(name == null ? R.string.ta_voice_project_new : R.string.ta_edit)
        .setView(scroll)
        .setPositiveButton(
            android.R.string.ok,
            (dialog, which) -> {
              String chosen = nameBox.getText().toString();
              if (name == null && store.exists(Kind.VOICE, ExtensionStore.cleanName(chosen))) {
                toast(getString(R.string.ta_rename_failed));
                return;
              }
              try {
                store.saveVoice(chosen, codeBox.getText().toString());
                toast(getString(R.string.ta_saved));
              } catch (IOException e) {
                toast(getString(R.string.ta_record_not_saved));
              }
              refresh();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void edit(String name) {
    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    EditText nameBox = new EditText(this);
    nameBox.setHint(R.string.ta_name);
    nameBox.setSingleLine(true);
    EditText textBox = new EditText(this);
    textBox.setHint(R.string.ta_command_steps);
    textBox.setInputType(
        InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    textBox.setMinLines(4);
    if (name != null) {
      nameBox.setText(name);
      try {
        textBox.setText(store.readCommand(name));
      } catch (IOException e) {
        toast(getString(R.string.ta_ext_failed, name));
        return;
      }
    }
    layout.addView(nameBox, matchWidth());
    layout.addView(textBox, matchWidth());
    new AlertDialog.Builder(this)
        .setTitle(name == null ? R.string.ta_command_new : R.string.ta_edit)
        .setView(layout)
        .setPositiveButton(
            android.R.string.ok,
            (dialog, which) -> {
              try {
                String newName = nameBox.getText().toString();
                String text = textBox.getText().toString();
                boolean same = name != null && ExtensionStore.cleanName(newName).equals(name);
                String saved =
                    same ? store.saveCommand(newName, text) : store.saveNewCommand(newName, text);
                if (name != null && !same) {
                  store.delete(Kind.COMMAND, name);
                  ExtensionManager.renamed(this, Kind.COMMAND, name, saved);
                }
                last = saved;
                toast(getString(R.string.ta_saved));
              } catch (IOException e) {
                toast(getString(R.string.ta_record_not_saved));
              }
              refresh();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  // ---------------------------------------------------------------- import

  private void pick() {
    try {
      startActivityForResult(
          new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .addCategory(Intent.CATEGORY_OPENABLE)
              .setType("*/*")
              .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true),
          PICK);
    } catch (ActivityNotFoundException e) {
      toast(getString(R.string.ta_ext_no_picker));
    }
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request != PICK || result != RESULT_OK || data == null) {
      return;
    }
    List<Uri> files = new ArrayList<>();
    if (data.getClipData() != null) {
      for (int i = 0; i < data.getClipData().getItemCount(); i++) {
        files.add(data.getClipData().getItemAt(i).getUri());
      }
    } else if (data.getData() != null) {
      files.add(data.getData());
    }
    confirm(files);
  }

  private void openFrom(Intent intent) {
    if (intent == null) {
      return;
    }
    Uri uri = null;
    if (Intent.ACTION_VIEW.equals(intent.getAction())) {
      uri = intent.getData();
    } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
      uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
    }
    if (uri != null) {
      List<Uri> files = new ArrayList<>();
      files.add(uri);
      confirm(files);
    }
  }

  /** An extension can read the screen and tap, so the user decides each time. */
  private void confirm(List<Uri> files) {
    if (files.isEmpty()) {
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle(getString(R.string.ta_ext_confirm, files.size()))
        .setMessage(R.string.ta_ext_warning)
        .setPositiveButton(R.string.ta_ext_install, (dialog, which) -> importFiles(files))
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void importFiles(List<Uri> files) {
    new Thread(
            () -> {
              StringBuilder report = new StringBuilder();
              for (Uri file : files) {
                report.append(report.length() > 0 ? "\n" : "").append(importFile(file));
              }
              runOnUiThread(
                  () -> {
                    if (isDestroyed()) {
                      return;
                    }
                    refresh();
                    new AlertDialog.Builder(this)
                        .setMessage(report)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                  });
            },
            "import")
        .start();
  }

  private String importFile(Uri file) {
    try {
      Imported imported = store.importFile(file);
      return getString(R.string.ta_ext_imported, imported.name);
    } catch (ImportException e) {
      String name = String.valueOf(file.getLastPathSegment());
      name = name.substring(name.lastIndexOf('/') + 1);
      switch (e.problem) {
        case LOCKED:
          return getString(R.string.ta_ext_locked, name);
        case NOT_EXTENSION:
          return getString(R.string.ta_ext_unknown, name);
        case TOO_LARGE:
          return getString(R.string.ta_ext_large, name);
        default:
          return getString(R.string.ta_ext_failed, name);
      }
    }
  }

  // ---------------------------------------------------------------- views

  private void copy(String text) {
    ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(null, text));
    toast(getString(R.string.ta_copied));
  }

  private void toast(String text) {
    Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
  }

  private void addText(LinearLayout parent, String text, boolean heading) {
    TextView view = new TextView(this);
    view.setText(text);
    view.setTextSize(heading ? 20 : 16);
    int space = Math.round(8 * getResources().getDisplayMetrics().density);
    view.setPadding(0, space, 0, space);
    if (heading && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      view.setAccessibilityHeading(true);
    }
    parent.addView(view, matchWidth());
  }

  private void addButton(LinearLayout parent, String text, View.OnClickListener listener) {
    Button button = new Button(this);
    button.setText(text);
    button.setAllCaps(false);
    button.setOnClickListener(listener);
    parent.addView(button, matchWidth());
  }

  private static LinearLayout.LayoutParams matchWidth() {
    return new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
  }
}
