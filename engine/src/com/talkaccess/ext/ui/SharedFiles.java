/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.ext.ui;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Lets another app read the one file that the user shares with it, and nothing else. */
public final class SharedFiles extends ContentProvider {

  public static Uri address(Context context, File file) {
    return new Uri.Builder()
        .scheme("content")
        .authority(context.getPackageName() + ".files")
        .appendPath(file.getName())
        .build();
  }

  private File file(Uri uri) throws FileNotFoundException {
    String name = uri.getLastPathSegment();
    // A name with a path in it could reach other files of the app.
    if (name == null || name.contains("/") || name.startsWith(".")) {
      throw new FileNotFoundException();
    }
    File file = new File(new File(getContext().getCacheDir(), "shared"), name);
    if (!file.isFile()) {
      throw new FileNotFoundException();
    }
    return file;
  }

  @Override
  public boolean onCreate() {
    return true;
  }

  @Override
  public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
    return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
  }

  @Override
  public Cursor query(Uri uri, String[] columns, String where, String[] values, String order) {
    MatrixCursor answer =
        new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
    try {
      File file = file(uri);
      answer.addRow(new Object[] {file.getName(), file.length()});
    } catch (FileNotFoundException e) {
      // The answer stays empty.
    }
    return answer;
  }

  @Override
  public String getType(Uri uri) {
    String name = String.valueOf(uri.getLastPathSegment());
    return name.endsWith(".jpg") ? "image/jpeg"
        : name.endsWith(".apk") ? "application/vnd.android.package-archive"
        : name.endsWith(".zip") ? "application/zip" : "application/octet-stream";
  }

  @Override
  public Uri insert(Uri uri, ContentValues values) {
    return null;
  }

  @Override
  public int delete(Uri uri, String where, String[] values) {
    return 0;
  }

  @Override
  public int update(Uri uri, ContentValues changes, String where, String[] values) {
    return 0;
  }
}
