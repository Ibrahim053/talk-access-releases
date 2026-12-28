/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import com.talkaccess.ext.lua.LuaRuntime;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/**
 * A list whose rows are a layout table, filled from a table of tables. A key of a row is the id of a
 * view in the layout. A text or a number becomes the text of the view, and a table sets several of
 * its properties: {title="a"} or {title={text="a", textSize=20}}.
 */
public class LuaAdapter extends BaseAdapter {

  private final Context context;
  private final LuaTable layout;
  private final LuaRuntime runtime = LuaRuntime.current();
  private LuaTable data;

  public LuaAdapter(Context context, LuaTable layout) {
    this(context, new LuaTable(), layout);
  }

  public LuaAdapter(Context context, LuaTable data, LuaTable layout) {
    this.context = context;
    this.data = data;
    this.layout = layout;
  }

  public LuaTable getData() {
    return data;
  }

  public void setData(LuaTable data) {
    this.data = data;
    notifyDataSetChanged();
  }

  public void add(LuaTable row) {
    data.set(data.length() + 1, row);
    notifyDataSetChanged();
  }

  public void insert(int position, LuaTable row) {
    data.insert(position + 1, row);
    notifyDataSetChanged();
  }

  public void remove(int position) {
    data.remove(position + 1);
    notifyDataSetChanged();
  }

  public void clear() {
    for (LuaValue key : data.keys()) {
      data.set(key, LuaValue.NIL);
    }
    notifyDataSetChanged();
  }

  @Override
  public int getCount() {
    return data.length();
  }

  @Override
  public Object getItem(int position) {
    return data.get(position + 1);
  }

  @Override
  public long getItemId(int position) {
    return position + 1;
  }

  @Override
  public View getView(int position, View recycled, ViewGroup parent) {
    return LuaRow.show(runtime, context, layout, data.get(position + 1), recycled);
  }
}
