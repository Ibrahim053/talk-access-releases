/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.ListActivity;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;

/** Says what each sound means. Pressing a row plays its sound. */
public final class SoundActivity extends ListActivity {

  private Sounds sounds;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.sounds_hear);
    sounds = new Sounds(this);
    getListView().setFitsSystemWindows(true);
    setListAdapter(
        new ArrayAdapter<>(
            this,
            android.R.layout.simple_list_item_1,
            getResources().getStringArray(R.array.sound_names)));
  }

  @Override
  protected void onListItemClick(ListView list, View view, int place, long id) {
    // After the sound of the press itself.
    list.postDelayed(
        () -> {
          if (!isDestroyed()) {
            sounds.play(place);
          }
        },
        250);
  }

  @Override
  protected void onDestroy() {
    sounds.close();
    super.onDestroy();
  }
}
