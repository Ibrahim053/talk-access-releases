/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import java.io.IOException;

/** Android tells here how the installation of an update goes. */
public final class UpdateResult extends BroadcastReceiver {

  private static final long WAIT_MS = 6000;

  @Override
  @SuppressWarnings("deprecation")
  public void onReceive(Context context, Intent intent) {
    if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
      lookForReader(context, goAsync());
      return;
    }
    int status =
        intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
      Intent question = intent.getParcelableExtra(Intent.EXTRA_INTENT);
      if (question != null) {
        Updater.get(context).onQuestion(question);
      }
    } else if (status != PackageInstaller.STATUS_SUCCESS) {
      String text = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
      Updater.get(context).fail(new IOException(text == null ? "status " + status : text));
    }
  }

  /** Android starts the reader again after an update. When it forgets that, the user must know. */
  private static void lookForReader(Context context, PendingResult result) {
    String on =
        Settings.Secure.getString(
            context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
    if (on == null || !on.contains(context.getPackageName())) {
      result.finish();
      return;
    }
    Handler main = new Handler(Looper.getMainLooper());
    main.postDelayed(
        () -> {
          if (ReaderService.running) {
            result.finish();
            return;
          }
          TextToSpeech[] voice = new TextToSpeech[1];
          voice[0] =
              new TextToSpeech(
                  context.getApplicationContext(),
                  status ->
                      main.post(
                          () -> {
                            if (status == TextToSpeech.SUCCESS && !ReaderService.running) {
                              voice[0].speak(
                                  context.getString(R.string.update_restart),
                                  TextToSpeech.QUEUE_FLUSH, null, "update");
                            }
                          }));
          main.postDelayed(result::finish, 3000);
        },
        WAIT_MS);
  }
}
