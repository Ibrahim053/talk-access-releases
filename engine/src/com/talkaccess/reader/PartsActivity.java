/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.AlertDialog;
import android.app.ListActivity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** One text, for example a long message, in parts as large as the user wants them. */
public final class PartsActivity extends ListActivity {

  private static final int[] NAMES = {
    R.string.rotor_chars, R.string.rotor_words, R.string.rotor_lines, R.string.rotor_sentences,
    R.string.rotor_paragraphs, R.string.parts_custom
  };

  private static String text = "";
  private static List<int[]> lines = new ArrayList<>();

  private Settings settings;
  private Button by;
  private ArrayAdapter<String> rows;
  private List<int[]> parts = new ArrayList<>();

  /** Opens the text. The lines are the ones of the screen. */
  static Intent of(Context context, String shown, List<int[]> itsLines) {
    text = shown;
    lines = new ArrayList<>(itsLines);
    return new Intent(context, PartsActivity.class)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
            | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
  }

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    settings = Settings.get(this);
    setTitle(R.string.pieces);
    LinearLayout all = new LinearLayout(this);
    all.setOrientation(LinearLayout.VERTICAL);
    all.setFitsSystemWindows(true);
    // It stays above the list, so it is never far away in a long text.
    by = new Button(this);
    by.setAllCaps(false);
    by.setOnClickListener(view -> chooseSize());
    all.addView(by);
    ListView list = new ListView(this);
    list.setId(android.R.id.list);
    all.addView(
        list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    setContentView(all);
    rows =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
    setListAdapter(rows);
    fill();
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    fill();
  }

  private String sizeName() {
    String name = getString(NAMES[settings.partSize]);
    return settings.partSize == Pieces.CUSTOM ? name + ", " + markName(settings.partMark) : name;
  }

  private String markName(String mark) {
    return mark.equals("\n") ? getString(R.string.parts_new_line)
        : Rotor.spell(mark, getResources().getStringArray(R.array.symbol_names));
  }

  private void fill() {
    parts =
        settings.partSize == Pieces.LINES ? lines
            : Pieces.split(text, settings.partSize, settings.partMark);
    String[] names = getResources().getStringArray(R.array.symbol_names);
    List<String> all = new ArrayList<>();
    by.setText(getString(R.string.parts_by, sizeName()));
    for (int[] part : parts) {
      all.add(Rotor.spell(text.substring(part[0], part[1]), names));
    }
    rows.setNotifyOnChange(false);
    rows.clear();
    rows.addAll(all);
    rows.notifyDataSetChanged();
  }

  @Override
  protected void onListItemClick(ListView list, View view, int place, long id) {
    int[] part = parts.get(place);
    String chosen = text.substring(part[0], part[1]);
    String[] choices = {
      getString(R.string.parts_copy), getString(R.string.parts_copy_from),
      getString(R.string.parts_copy_all)
    };
    new AlertDialog.Builder(this)
        .setTitle(chosen.length() > 60 ? chosen.substring(0, 60) : chosen)
        .setItems(
            choices,
            (dialog, which) -> {
              String copied = which == 0 ? chosen : which == 1 ? text.substring(part[0]) : text;
              boolean done = Clips.get(this).copy(copied);
              Toast.makeText(this, done ? R.string.copied : R.string.act_failed, Toast.LENGTH_SHORT)
                  .show();
            })
        .setNegativeButton(R.string.close, null)
        .show();
  }

  private void chooseSize() {
    String[] names = new String[NAMES.length];
    for (int i = 0; i < names.length; i++) {
      names[i] = getString(NAMES[i]);
    }
    new AlertDialog.Builder(this)
        .setTitle(R.string.parts_choose)
        .setSingleChoiceItems(
            names,
            settings.partSize,
            (dialog, which) -> {
              dialog.dismiss();
              if (which == Pieces.CUSTOM) {
                askMark();
              } else {
                keep(which, settings.partMark);
              }
            })
        .setNegativeButton(R.string.close, null)
        .show();
  }

  private void askMark() {
    EditText box = new EditText(this);
    box.setHint(R.string.parts_mark);
    box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    box.setText(settings.partMark);
    box.setSelection(0, box.length());
    new AlertDialog.Builder(this)
        .setTitle(R.string.parts_custom)
        .setMessage(R.string.parts_help)
        .setView(box)
        .setPositiveButton(
            R.string.parts_done,
            (dialog, which) -> {
              String mark = box.getText().toString();
              // Nothing but line ends, or nothing at all, means a new line.
              String seen = mark.trim();
              keep(Pieces.CUSTOM, seen.isEmpty() ? mark.contains(" ") ? " " : "\n" : seen);
            })
        .setNegativeButton(R.string.close, null)
        .show();
  }

  private void keep(int size, String mark) {
    settings.stored.edit()
        .putInt(Settings.PART_SIZE, size).putString(Settings.PART_MARK, mark).apply();
    settings.reload();
    fill();
    getListView().setSelection(0);
    getListView().announceForAccessibility(
        getString(R.string.parts_by, sizeName()) + ", " + parts.size());
  }
}
