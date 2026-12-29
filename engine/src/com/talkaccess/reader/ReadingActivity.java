/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.ListActivity;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import java.util.ArrayList;

/** What the reader says about an item, and what it leaves out. */
public final class ReadingActivity extends ListActivity {

  private static final int[] MARKS = {R.string.marks_voice, R.string.marks_some, R.string.marks_all};

  private static final int[] TIMES = {
    R.string.time_never, R.string.time_hour, R.string.time_half, R.string.time_hour_always,
    R.string.time_half_always
  };

  private static final String[] KEYS = {
    Settings.KINDS, Settings.ROWS, Settings.HINTS, Settings.CAPITALS, Settings.PHONETIC,
    Settings.LOWER, Settings.COVER, Settings.SHAKE, Settings.VIBRATE, Settings.STATUS,
    Settings.BY_SCRIPT
  };
  private static final int[] TITLES = {
    R.string.say_kinds, R.string.say_rows, R.string.say_hints, R.string.say_capitals,
    R.string.say_phonetic, R.string.lower_others, R.string.cover_stops, R.string.shake_stops,
    R.string.vibrate, R.string.say_status, R.string.by_script
  };

  private Settings settings;
  private ArrayAdapter<String> rows;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.details);
    settings = Settings.get(this);
    getListView().setFitsSystemWindows(true);
    rows =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
    setListAdapter(rows);
    fill();
  }

  private void fill() {
    rows.setNotifyOnChange(false);
    rows.clear();
    rows.add(getString(R.string.marks, getString(MARKS[settings.marks])));
    for (int i = 0; i < KEYS.length; i++) {
      rows.add(getString(TITLES[i]) + ": "
          + getString(settings.isOn(KEYS[i]) ? R.string.on : R.string.off));
    }
    rows.add(getString(R.string.say_time, getString(TIMES[settings.sayTime])));
    rows.notifyDataSetChanged();
  }

  @Override
  protected void onListItemClick(ListView list, View view, int place, long id) {
    if (place == 0) {
      settings.stored.edit()
          .putInt(Settings.MARKS, (settings.marks + 1) % MARKS.length).apply();
    } else if (place > KEYS.length) {
      settings.stored.edit()
          .putInt(Settings.SAY_TIME, (settings.sayTime + 1) % TIMES.length).apply();
    } else {
      String key = KEYS[place - 1];
      settings.stored.edit().putBoolean(key, !settings.isOn(key)).apply();
    }
    fill();
    list.announceForAccessibility(rows.getItem(place));
  }
}
