/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.AlertDialog;
import android.app.ListActivity;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The words that the reader says in another way. */
public final class WordActivity extends ListActivity {

  private final List<String> keys = new ArrayList<>();
  private ArrayAdapter<String> rows;
  private Words words;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.words);
    words = Words.get(this);
    getListView().setFitsSystemWindows(true);
    rows =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
    setListAdapter(rows);
    fill();
  }

  @Override
  protected void onResume() {
    super.onResume();
    words.pause(true);
  }

  @Override
  public void onWindowFocusChanged(boolean focused) {
    super.onWindowFocusChanged(focused);
    if (focused) {
      words.pause(true);
    }
  }

  @Override
  protected void onPause() {
    words.pause(false);
    super.onPause();
  }

  private void fill() {
    rows.setNotifyOnChange(false);
    rows.clear();
    keys.clear();
    rows.add(getString(R.string.words_add));
    keys.add("");
    for (Map.Entry<String, String> word : words.all().entrySet()) {
      rows.add(getString(R.string.words_row, word.getKey(), word.getValue()));
      keys.add(word.getKey());
    }
    rows.notifyDataSetChanged();
  }

  @Override
  protected void onListItemClick(ListView list, View view, int place, long id) {
    edit(keys.get(place));
  }

  private void edit(String old) {
    EditText word = addBox(R.string.words_word, old);
    EditText spoken = addBox(R.string.words_spoken, old.isEmpty() ? "" : words.all().get(old));
    LinearLayout content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    content.addView(word);
    content.addView(spoken);
    AlertDialog.Builder builder =
        new AlertDialog.Builder(this)
            .setTitle(old.isEmpty() ? R.string.words_add : R.string.words_change)
            .setView(content)
            .setPositiveButton(
                android.R.string.ok,
                (dialog, which) -> {
                  String text = word.getText().toString().trim();
                  if (!text.isEmpty()) {
                    words.remove(old);
                    words.put(text, spoken.getText().toString().trim());
                    fill();
                  }
                })
            .setNegativeButton(android.R.string.cancel, null);
    if (!old.isEmpty()) {
      builder.setNeutralButton(
          R.string.delete,
          (dialog, which) -> {
            words.remove(old);
            fill();
          });
    }
    builder.show();
  }

  private EditText addBox(int hint, String text) {
    EditText box = new EditText(this);
    box.setHint(hint);
    box.setSingleLine(true);
    box.setText(text);
    return box;
  }
}
