/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.AlertDialog;
import android.app.ListActivity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import com.talkaccess.ext.ui.SharedFiles;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Says what each sound means and plays it. In a pack of the user each sound can be another one. */
public final class SoundActivity extends ListActivity {

  private static final int ONE_SOUND = 1;
  private static final int WHOLE_PACK = 2;

  private Settings settings;
  private Sounds sounds;
  private ArrayAdapter<String> rows;
  private String[] titles;

  /** The rows above the sounds. */
  private final List<Runnable> tasks = new ArrayList<>();

  private int chosen;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.sounds_hear);
    settings = Settings.get(this);
    sounds = new Sounds(this);
    titles = getResources().getStringArray(R.array.sound_names);
    chosen = state == null ? 0 : state.getInt("chosen");
    getListView().setFitsSystemWindows(true);
    rows = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
    setListAdapter(rows);
    fill();
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putInt("chosen", chosen);
  }

  private void fill() {
    String pack = settings.soundPack;
    rows.setNotifyOnChange(false);
    rows.clear();
    tasks.clear();
    add(
        getString(R.string.spack_now, pack.isEmpty() ? getString(R.string.spack_usual) : pack),
        this::choosePack);
    add(getString(R.string.spack_new), this::askForName);
    add(getString(R.string.spack_take), () -> pick("*/*", WHOLE_PACK));
    if (!pack.isEmpty()) {
      add(getString(R.string.spack_share), this::share);
      add(getString(R.string.spack_delete), this::askToDelete);
    }
    for (int i = 0; i < Sounds.NAMES.length; i++) {
      boolean own = SoundPacks.find(this, pack, Sounds.NAMES[i]) != null;
      rows.add(own ? getString(R.string.spack_own, titles[i]) : titles[i]);
    }
    rows.notifyDataSetChanged();
  }

  private void add(String title, Runnable task) {
    rows.add(title);
    tasks.add(task);
  }

  @Override
  protected void onListItemClick(ListView list, View view, int place, long id) {
    if (place < tasks.size()) {
      tasks.get(place).run();
      return;
    }
    int sound = place - tasks.size();
    if (settings.soundPack.isEmpty()) {
      play(sound);
      return;
    }
    String[] choices = {
      getString(R.string.spack_hear), getString(R.string.spack_choose),
      getString(R.string.spack_reset)
    };
    new AlertDialog.Builder(this)
        .setTitle(titles[sound])
        .setItems(
            choices,
            (dialog, which) -> {
              if (which == 0) {
                play(sound);
              } else if (which == 1) {
                chosen = sound;
                pick("audio/*", ONE_SOUND);
              } else {
                SoundPacks.remove(this, settings.soundPack, Sounds.NAMES[sound]);
                changed();
              }
            })
        .setNegativeButton(R.string.close, null)
        .show();
  }

  private void play(int sound) {
    // After the sound of the press itself.
    getListView()
        .postDelayed(
            () -> {
              if (!isDestroyed()) {
                sounds.play(sound);
              }
            },
            250);
  }

  // ---------------------------------------------------------------- the packs

  private void use(String pack) {
    settings.stored.edit().putString(Settings.SOUND_PACK, pack).commit();
    changed();
  }

  /** The reader loads its sounds again, and so does this screen. */
  private void changed() {
    settings.stored.edit()
        .putInt(Settings.SOUND_PACK_CHANGE, settings.soundPackChange + 1).commit();
    settings.reload();
    sounds.usePack();
    fill();
  }

  private void choosePack() {
    List<String> packs = SoundPacks.all(this);
    String[] choices = new String[packs.size() + 1];
    choices[0] = getString(R.string.spack_usual);
    for (int i = 0; i < packs.size(); i++) {
      choices[i + 1] = packs.get(i);
    }
    new AlertDialog.Builder(this)
        .setItems(choices, (dialog, which) -> use(which == 0 ? "" : packs.get(which - 1)))
        .setNegativeButton(R.string.close, null)
        .show();
  }

  private void askForName() {
    EditText box = new EditText(this);
    box.setHint(R.string.spack_name);
    box.setSingleLine(true);
    new AlertDialog.Builder(this)
        .setTitle(R.string.spack_new)
        .setView(box)
        .setPositiveButton(
            android.R.string.ok,
            (dialog, which) -> {
              use(SoundPacks.create(this, box.getText().toString()));
              tell(getString(R.string.spack_made));
            })
        .setNegativeButton(R.string.close, null)
        .show();
  }

  private void askToDelete() {
    String pack = settings.soundPack;
    new AlertDialog.Builder(this)
        .setTitle(getString(R.string.spack_sure, pack))
        .setPositiveButton(
            R.string.delete,
            (dialog, which) -> {
              SoundPacks.delete(this, pack);
              use("");
            })
        .setNegativeButton(R.string.close, null)
        .show();
  }

  private void share() {
    try {
      File file = SoundPacks.share(this, settings.soundPack);
      Uri address = SharedFiles.address(this, file);
      Intent send =
          new Intent(Intent.ACTION_SEND)
              .setType("application/zip")
              .putExtra(Intent.EXTRA_STREAM, address)
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      send.setClipData(ClipData.newRawUri("", address));
      startActivity(Intent.createChooser(send, getString(R.string.spack_share)));
    } catch (IOException | ActivityNotFoundException e) {
      tell(getString(R.string.act_failed));
    }
  }

  private void pick(String type, int request) {
    try {
      startActivityForResult(
          new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .addCategory(Intent.CATEGORY_OPENABLE)
              .setType(type),
          request);
    } catch (ActivityNotFoundException e) {
      tell(getString(R.string.act_failed));
    }
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (result != RESULT_OK || data == null || data.getData() == null) {
      return;
    }
    Uri file = data.getData();
    try (InputStream in = getContentResolver().openInputStream(file)) {
      if (in == null) {
        throw new IOException();
      }
      if (request == WHOLE_PACK) {
        String pack = SoundPacks.take(this, nameOf(file), in);
        if (pack == null) {
          tell(getString(R.string.spack_empty));
          return;
        }
        use(pack);
        tell(getString(R.string.spack_taken, pack, SoundPacks.count(this, pack)));
      } else {
        SoundPacks.put(this, settings.soundPack, Sounds.NAMES[chosen], nameOf(file), in);
        changed();
        play(chosen);
      }
    } catch (IOException | SecurityException e) {
      tell(getString(R.string.spack_bad));
    }
  }

  private String nameOf(Uri file) {
    try (Cursor found = getContentResolver().query(file, null, null, null, null)) {
      int place = found == null ? -1 : found.getColumnIndex(OpenableColumns.DISPLAY_NAME);
      if (place >= 0 && found.moveToFirst()) {
        return String.valueOf(found.getString(place));
      }
    } catch (RuntimeException e) {
      // Some file apps do not answer. The end of the address does it too.
    }
    return String.valueOf(file.getLastPathSegment());
  }

  private void tell(String text) {
    Toast.makeText(this, text, Toast.LENGTH_LONG).show();
  }

  @Override
  protected void onDestroy() {
    sounds.close();
    super.onDestroy();
  }
}
