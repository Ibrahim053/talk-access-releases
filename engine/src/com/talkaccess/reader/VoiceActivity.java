/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.AlertDialog;
import android.app.ListActivity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** Chooses the second voice, how it sounds, and what it reads. */
public final class VoiceActivity extends ListActivity {

  private static final int[] RATES = {50, 75, 100, 125, 150, 175, 200, 250, 300, 400};
  private static final int[] PITCHES = {50, 75, 100, 125, 150, 200};
  private static final int[] VOLUMES = {25, 50, 75, 100};

  private final List<Runnable> tasks = new ArrayList<>();
  private ArrayAdapter<String> rows;
  private SharedPreferences stored;
  private TextToSpeech speech;
  private boolean ready;
  private boolean sampleWaits;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.voice2);
    stored = Settings.get(this).stored;
    getListView().setFitsSystemWindows(true);
    rows =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
    setListAdapter(rows);
    connect();
    fill();
  }

  @Override
  protected void onDestroy() {
    Speaker.shut(speech);
    speech = null;
    super.onDestroy();
  }

  private void connect() {
    if (speech != null) {
      Speaker.shut(speech);
    }
    ready = false;
    TextToSpeech[] created = new TextToSpeech[1];
    created[0] =
        SecondVoice.connect(
            this,
            stored.getString(SecondVoice.ENGINE, ""),
            status ->
                getListView()
                    .post(
                        () -> {
                          if (speech == null || created[0] != speech) {
                            return;
                          }
                          ready = status == TextToSpeech.SUCCESS;
                          if (sampleWaits) {
                            sampleWaits = false;
                            playSample();
                          }
                        }));
    speech = created[0];
  }

  private void fill() {
    rows.setNotifyOnChange(false);
    rows.clear();
    tasks.clear();
    addSwitch(R.string.voice2_notifications, SecondVoice.FOR_NOTIFICATIONS);
    addSwitch(R.string.voice2_status, SecondVoice.FOR_STATUS);
    addSwitch(R.string.voice2_assistant, SecondVoice.FOR_ASSISTANT);
    add(
        getString(R.string.voice, engineName(stored.getString(SecondVoice.ENGINE, ""))),
        this::chooseEngine);
    String voice = stored.getString(SecondVoice.VOICE, "");
    add(
        getString(
            R.string.voice2_voice, voice.isEmpty() ? getString(R.string.voice2_usual) : voice),
        this::chooseVoice);
    addNumber(R.string.voice2_rate, SecondVoice.RATE, RATES);
    addNumber(R.string.voice2_pitch, SecondVoice.PITCH, PITCHES);
    addNumber(R.string.voice2_volume, SecondVoice.VOLUME, VOLUMES);
    add(getString(R.string.voice2_sample), this::playSample);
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

  private void addSwitch(int text, String key) {
    boolean on = stored.getBoolean(key, false);
    add(
        getString(text, getString(on ? R.string.on : R.string.off)),
        () -> {
          stored.edit().putBoolean(key, !on).apply();
          fill();
          getListView().announceForAccessibility(getString(on ? R.string.off : R.string.on));
        });
  }

  private void addNumber(int text, String key, int[] choices) {
    add(
        getString(text, percent(stored.getInt(key, SecondVoice.NORMAL))),
        () -> {
          String[] labels = new String[choices.length];
          for (int i = 0; i < choices.length; i++) {
            labels[i] = percent(choices[i]);
          }
          choose(
              labels,
              which -> {
                stored.edit().putInt(key, choices[which]).apply();
                playSample();
              });
        });
  }

  private String percent(int number) {
    return getString(R.string.percent, number);
  }

  // ---------------------------------------------------------------- choosing

  private interface OnChoice {
    void onChoice(int which);
  }

  private void choose(String[] labels, OnChoice answer) {
    new AlertDialog.Builder(this)
        .setItems(
            labels,
            (dialog, which) -> {
              answer.onChoice(which);
              fill();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private List<ResolveInfo> engines() {
    return getPackageManager()
        .queryIntentServices(new Intent("android.intent.action.TTS_SERVICE"), 0);
  }

  private String engineName(String name) {
    for (ResolveInfo engine : engines()) {
      if (engine.serviceInfo.packageName.equals(name)) {
        return String.valueOf(engine.loadLabel(getPackageManager()));
      }
    }
    return getString(R.string.voice_default);
  }

  private void chooseEngine() {
    List<String> labels = new ArrayList<>();
    List<String> names = new ArrayList<>();
    labels.add(getString(R.string.voice_default));
    names.add("");
    for (ResolveInfo engine : engines()) {
      labels.add(String.valueOf(engine.loadLabel(getPackageManager())));
      names.add(engine.serviceInfo.packageName);
    }
    choose(
        labels.toArray(new String[0]),
        which -> {
          stored
              .edit()
              .putString(SecondVoice.ENGINE, names.get(which))
              .remove(SecondVoice.VOICE)
              .apply();
          connect();
          playSample();
        });
  }

  /** The voices of the language of the phone come first. */
  private void chooseVoice() {
    TreeMap<String, String> found = new TreeMap<>();
    String own = Locale.getDefault().getLanguage();
    if (ready) {
      for (Voice voice : SecondVoice.voices(speech)) {
        Locale language = voice.getLocale();
        boolean here = language.getLanguage().equals(own);
        found.put(
            (here ? "0" : "1") + language.getDisplayName() + ", " + voice.getName(),
            voice.getName());
      }
    }
    List<String> labels = new ArrayList<>();
    List<String> names = new ArrayList<>();
    labels.add(getString(R.string.voice2_usual));
    names.add("");
    for (String label : found.keySet()) {
      labels.add(label.substring(1));
      names.add(found.get(label));
    }
    choose(
        labels.toArray(new String[0]),
        which -> {
          stored.edit().putString(SecondVoice.VOICE, names.get(which)).apply();
          playSample();
        });
  }

  private void playSample() {
    if (!ready) {
      sampleWaits = true;
      return;
    }
    SecondVoice.apply(speech, stored);
    SecondVoice.speak(speech, stored, getString(R.string.about), TextToSpeech.QUEUE_FLUSH);
  }
}
