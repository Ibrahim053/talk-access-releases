/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import com.talkaccess.ext.LayoutLoader;
import com.talkaccess.ext.lua.LuaRuntime;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/** Makes a row of a list from a layout table, and fills it by the ids in it. */
final class LuaRow {

  private LuaRow() {}

  static View show(
      LuaRuntime runtime, Context context, LuaTable layout, LuaValue row, View recycled) {
    if (runtime == null) {
      throw new LuaError("a list needs a running extension");
    }
    View view = recycled;
    LuaTable ids;
    if (view != null && view.getTag() instanceof LuaTable) {
      ids = (LuaTable) view.getTag();
    } else {
      ids = new LuaTable();
      view = LayoutLoader.load(runtime, context, layout, ids);
      view.setLayoutParams(
          new AbsListView.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
      view.setTag(ids);
    }
    if (row.istable()) {
      for (LuaValue key : ((LuaTable) row).keys()) {
        LuaValue target = ids.get(key);
        LuaValue value = row.get(key);
        if (target.isnil()) {
          continue;
        }
        if (value.istable()) {
          target.call(value);
        } else {
          target.set("text", LuaValue.valueOf(value.tojstring()));
        }
      }
    }
    return view;
  }
}
