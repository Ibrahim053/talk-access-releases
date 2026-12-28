/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListAdapter;
import android.widget.ListView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A dialog that also works outside of an activity. */
public class LuaDialog extends AlertDialog {

  private final ListView list;
  private boolean listUsed = false;
  private DialogInterface.OnClickListener itemListener;

  public LuaDialog(Context context) {
    super(context);
    list = new ListView(context);
    list.setOnItemClickListener(
        (parent, view, position, id) -> {
          if (itemListener != null) {
            itemListener.onClick(this, position);
          }
        });
    if (!isActivity(context) && getWindow() != null) {
      getWindow()
          .setType(
              android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP_MR1
                  ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                  : WindowManager.LayoutParams.TYPE_TOAST);
    }
    // Text boxes in a dialog need the keyboard.
    if (getWindow() != null) {
      getWindow()
          .clearFlags(
              WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                  | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    }
  }

  private static boolean isActivity(Context context) {
    Context current = context;
    while (current instanceof ContextWrapper) {
      if (current instanceof Activity) {
        return true;
      }
      current = ((ContextWrapper) current).getBaseContext();
    }
    return false;
  }

  public void setMessage(Object message) {
    super.setMessage(String.valueOf(message));
  }

  public void setPositiveButton(CharSequence text, DialogInterface.OnClickListener listener) {
    setButton(BUTTON_POSITIVE, text, listener);
  }

  public void setNegativeButton(CharSequence text, DialogInterface.OnClickListener listener) {
    setButton(BUTTON_NEGATIVE, text, listener);
  }

  public void setNeutralButton(CharSequence text, DialogInterface.OnClickListener listener) {
    setButton(BUTTON_NEUTRAL, text, listener);
  }

  public void setButton(CharSequence text) {
    setButton(BUTTON_POSITIVE, text, (DialogInterface.OnClickListener) null);
  }

  public void setPosButton(CharSequence text, DialogInterface.OnClickListener listener) {
    setPositiveButton(text, listener);
  }

  public void setNegButton(CharSequence text, DialogInterface.OnClickListener listener) {
    setNegativeButton(text, listener);
  }

  public void setItems(String[] items) {
    setItems(Arrays.asList(items));
  }

  public void setItems(List<?> items) {
    show(items, android.R.layout.simple_list_item_1, ListView.CHOICE_MODE_NONE);
  }

  public void setItems(String[] items, DialogInterface.OnClickListener listener) {
    setItems(items);
    itemListener = listener;
  }

  public void setSingleChoiceItems(String[] items) {
    setSingleChoiceItems(items, -1);
  }

  public void setSingleChoiceItems(String[] items, int checked) {
    show(
        Arrays.asList(items),
        android.R.layout.simple_list_item_single_choice,
        ListView.CHOICE_MODE_SINGLE);
    if (checked >= 0) {
      list.setItemChecked(checked, true);
    }
  }

  public void setMultiChoiceItems(String[] items) {
    show(
        Arrays.asList(items),
        android.R.layout.simple_list_item_multiple_choice,
        ListView.CHOICE_MODE_MULTIPLE);
  }

  public void setMultiChoiceItems(String[] items, int[] checked) {
    setMultiChoiceItems(items);
    for (int position : checked) {
      list.setItemChecked(position, true);
    }
  }

  private void show(List<?> items, int row, int mode) {
    List<String> texts = new ArrayList<>();
    for (Object item : items) {
      texts.add(String.valueOf(item));
    }
    list.setChoiceMode(mode);
    setAdapter(new ArrayAdapter<>(getContext(), row, texts));
  }

  public void setAdapter(ListAdapter adapter) {
    list.setAdapter(adapter);
    if (!listUsed) {
      listUsed = true;
      setView(list);
    }
  }

  public void setOnItemClickListener(AdapterView.OnItemClickListener listener) {
    list.setOnItemClickListener(listener);
  }

  public void setOnItemLongClickListener(AdapterView.OnItemLongClickListener listener) {
    list.setOnItemLongClickListener(listener);
  }

  public void setOnItemSelectedListener(AdapterView.OnItemSelectedListener listener) {
    list.setOnItemSelectedListener(listener);
  }

  public ListView getListView() {
    return list;
  }

  @Override
  public void setView(View view) {
    super.setView(view);
  }

  public void close() {
    dismiss();
  }
}
