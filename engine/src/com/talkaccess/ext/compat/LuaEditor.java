/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;

/** A box for long texts. */
public class LuaEditor extends EditText {

  public LuaEditor(Context context) {
    super(context);
    setGravity(Gravity.TOP | Gravity.START);
    setInputType(
        InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    setSingleLine(false);
    setWordWrap(true);
  }

  public void setWordWrap(boolean wrap) {
    setHorizontallyScrolling(!wrap);
  }

  public void paste(CharSequence text) {
    int start = Math.max(0, Math.min(getSelectionStart(), getSelectionEnd()));
    int end = Math.max(0, Math.max(getSelectionStart(), getSelectionEnd()));
    getText().replace(start, end, text);
  }
}
