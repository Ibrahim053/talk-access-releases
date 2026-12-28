/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseExpandableListAdapter;
import com.talkaccess.ext.lua.LuaRuntime;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/** Groups that open and close. */
public class LuaExpandableListAdapter extends BaseExpandableListAdapter {

  private final LuaRuntime runtime = LuaRuntime.current();
  private final Context context;
  private final LuaTable groups;
  private final LuaTable children;
  private final LuaTable groupLayout;
  private final LuaTable childLayout;

  public LuaExpandableListAdapter(
      Context context,
      LuaTable groups,
      LuaTable children,
      LuaTable groupLayout,
      LuaTable childLayout) {
    this.context = context;
    this.groups = groups;
    this.children = children;
    this.groupLayout = groupLayout;
    this.childLayout = childLayout;
  }

  @Override
  public int getGroupCount() {
    return groups.length();
  }

  @Override
  public int getChildrenCount(int group) {
    LuaValue list = children.get(group + 1);
    return list.istable() ? list.length() : 0;
  }

  @Override
  public Object getGroup(int group) {
    return groups.get(group + 1);
  }

  @Override
  public Object getChild(int group, int child) {
    return children.get(group + 1).get(child + 1);
  }

  @Override
  public long getGroupId(int group) {
    return group + 1;
  }

  @Override
  public long getChildId(int group, int child) {
    return child + 1;
  }

  @Override
  public boolean hasStableIds() {
    return false;
  }

  @Override
  public View getGroupView(int group, boolean expanded, View recycled, ViewGroup parent) {
    return LuaRow.show(runtime, context, groupLayout, groups.get(group + 1), recycled);
  }

  @Override
  public View getChildView(
      int group, int child, boolean last, View recycled, ViewGroup parent) {
    LuaValue row = children.get(group + 1).get(child + 1);
    return LuaRow.show(runtime, context, childLayout, row, recycled);
  }

  @Override
  public boolean isChildSelectable(int group, int child) {
    return true;
  }
}
