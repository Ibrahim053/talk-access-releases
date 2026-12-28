/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import java.io.IOException;

/** Android tells here how the installation of an update goes. */
public final class UpdateResult extends BroadcastReceiver {

  @Override
  @SuppressWarnings("deprecation")
  public void onReceive(Context context, Intent intent) {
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
}
