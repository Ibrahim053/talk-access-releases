/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** While this screen is open, the reader only says what each gesture would do. */
public final class PracticeActivity extends Activity {

  static volatile boolean open;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.practice);
    TextView text = new TextView(this);
    int space = Math.round(24 * getResources().getDisplayMetrics().density);
    text.setPadding(space, space, space, space);
    text.setTextSize(20);
    text.setFitsSystemWindows(true);
    text.setText(R.string.practice_text);
    setContentView(text);
  }

  @Override
  protected void onResume() {
    super.onResume();
    open = true;
  }

  @Override
  protected void onPause() {
    open = false;
    super.onPause();
  }
}
