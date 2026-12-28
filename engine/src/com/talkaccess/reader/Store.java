/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.UserManager;

/**
 * Where the choices of the user are kept. After a restart Android keeps the usual place closed until
 * the first unlock, and the reader must work before that, or nobody could type the PIN.
 */
final class Store {

  private Store() {}

  /** Whether the usual place can be used. Private things such as copied texts stay there. */
  static boolean isUnlocked(Context context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
      return true;
    }
    UserManager users = (UserManager) context.getSystemService(Context.USER_SERVICE);
    return users != null && users.isUserUnlocked();
  }

  /** The place that is open from the start. */
  static Context early(Context context) {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.N
        ? context
        : context.createDeviceProtectedStorageContext();
  }

  static SharedPreferences settings(Context context, String name) {
    Context early = early(context);
    if (early != context && isUnlocked(context)) {
      // Older versions kept them in the usual place. Without such a file this does nothing.
      early.moveSharedPreferencesFrom(context, name);
    }
    return early.getSharedPreferences(name, Context.MODE_PRIVATE);
  }
}
