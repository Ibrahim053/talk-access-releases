/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.ext.compat;

import android.graphics.Bitmap;

/** Gets a picture of the screen for an extension. */
public interface ScreenCaptureListener {

  void onScreenCaptureDone(Bitmap bitmap);

  void onScreenCaptureError(String message);
}
