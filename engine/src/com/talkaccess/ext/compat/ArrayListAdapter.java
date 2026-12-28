/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.content.Context;
import android.widget.ArrayAdapter;
import java.util.List;

/** A list of texts. */
public class ArrayListAdapter<T> extends ArrayAdapter<T> {

  public ArrayListAdapter(Context context) {
    super(context, android.R.layout.simple_list_item_1);
  }

  public ArrayListAdapter(Context context, T[] items) {
    super(context, android.R.layout.simple_list_item_1, new java.util.ArrayList<>(java.util.Arrays.asList(items)));
  }

  public ArrayListAdapter(Context context, List<T> items) {
    super(context, android.R.layout.simple_list_item_1, items);
  }

  public ArrayListAdapter(Context context, int row, List<T> items) {
    super(context, row, items);
  }
}
