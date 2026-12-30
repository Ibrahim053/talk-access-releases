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

/** Chooses what is in the rotor, and in which order. */
public final class RotorActivity extends ListActivity {

  private final List<Rotor.Setting> on = new ArrayList<>();
  private final List<Rotor.Setting> off = new ArrayList<>();
  private Settings settings;
  private ArrayAdapter<String> rows;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.rotor_choose);
    settings = Settings.get(this);
    getListView().setFitsSystemWindows(true);
    rows =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
    setListAdapter(rows);
    on.addAll(Rotor.chosen(settings.rotor));
    for (Rotor.Setting setting : Rotor.Setting.values()) {
      if (!on.contains(setting)) {
        off.add(setting);
      }
    }
    fill();
  }

  private void fill() {
    rows.setNotifyOnChange(false);
    rows.clear();
    for (int i = 0; i < on.size(); i++) {
      rows.add(getString(R.string.rotor_in, getString(on.get(i).title), i + 1));
    }
    for (Rotor.Setting setting : off) {
      rows.add(getString(R.string.rotor_out, getString(setting.title)));
    }
    rows.add(getString(R.string.rotor_reset));
    rows.notifyDataSetChanged();
  }

  @Override
  protected void onListItemClick(ListView list, View view, int place, long id) {
    if (place == on.size() + off.size()) {
      on.clear();
      on.addAll(Rotor.chosen(""));
      off.clear();
      for (Rotor.Setting setting : Rotor.Setting.values()) {
        if (!on.contains(setting)) {
          off.add(setting);
        }
      }
      save(on.get(0));
      return;
    }
    if (place >= on.size()) {
      Rotor.Setting setting = off.remove(place - on.size());
      on.add(setting);
      save(setting);
      return;
    }
    Rotor.Setting setting = on.get(place);
    String[] choices = {
      getString(R.string.rotor_remove), getString(R.string.rotor_earlier),
      getString(R.string.rotor_later)
    };
    new AlertDialog.Builder(this)
        .setTitle(setting.title)
        .setItems(
            choices,
            (dialog, which) -> {
              if (which == 0 && on.size() == 1) {
                // The rotor cannot be empty.
                return;
              }
              on.remove(setting);
              if (which == 0) {
                off.add(setting);
              } else {
                int next = which == 1 ? place - 1 : place + 1;
                on.add(Math.max(0, Math.min(on.size(), next)), setting);
              }
              save(setting);
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void save(Rotor.Setting changed) {
    StringBuilder names = new StringBuilder();
    for (Rotor.Setting setting : on) {
      names.append(names.length() > 0 ? "," : "").append(setting.name());
    }
    settings.stored.edit().putString(Settings.ROTOR, names.toString()).apply();
    fill();
    int place = on.indexOf(changed);
    getListView()
        .announceForAccessibility(
            place < 0
                ? getString(R.string.rotor_out, getString(changed.title))
                : getString(R.string.rotor_in, getString(changed.title), place + 1));
  }
}
