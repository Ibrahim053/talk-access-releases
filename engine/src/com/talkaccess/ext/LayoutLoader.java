/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RelativeLayout;
import android.widget.Spinner;
import android.widget.TextView;
import com.talkaccess.ext.lua.JavaClass;
import com.talkaccess.ext.lua.LuaRuntime;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/** Builds views from a Lua table: {LinearLayout, orientation="vertical", {TextView, text="a"}}. */
public final class LayoutLoader {

  private static final Map<String, Integer> RULES = new HashMap<>();

  static {
    RULES.put("layout_alignParentLeft", RelativeLayout.ALIGN_PARENT_LEFT);
    RULES.put("layout_alignParentRight", RelativeLayout.ALIGN_PARENT_RIGHT);
    RULES.put("layout_alignParentStart", RelativeLayout.ALIGN_PARENT_START);
    RULES.put("layout_alignParentEnd", RelativeLayout.ALIGN_PARENT_END);
    RULES.put("layout_alignParentTop", RelativeLayout.ALIGN_PARENT_TOP);
    RULES.put("layout_alignParentBottom", RelativeLayout.ALIGN_PARENT_BOTTOM);
    RULES.put("layout_centerInParent", RelativeLayout.CENTER_IN_PARENT);
    RULES.put("layout_centerHorizontal", RelativeLayout.CENTER_HORIZONTAL);
    RULES.put("layout_centerVertical", RelativeLayout.CENTER_VERTICAL);
    RULES.put("layout_above", RelativeLayout.ABOVE);
    RULES.put("layout_below", RelativeLayout.BELOW);
    RULES.put("layout_toLeftOf", RelativeLayout.LEFT_OF);
    RULES.put("layout_toRightOf", RelativeLayout.RIGHT_OF);
  }

  private final LuaRuntime runtime;
  private final Context context;
  private final LuaTable root;
  private final Map<String, Integer> ids = new HashMap<>();

  private LayoutLoader(LuaRuntime runtime, Context context, LuaTable root) {
    this.runtime = runtime;
    this.context = context;
    this.root = root;
  }

  /** Adds loadlayout and loadbitmap to the runtime. */
  public static void install(LuaRuntime runtime, Context context) {
    runtime.globals().set("loadlayout", LuaRuntime.function(args -> {
      LuaValue layout = args.arg1();
      if (layout.type() == LuaValue.TSTRING) {
        layout = runtime.globals().get("require").call(layout);
      }
      LuaTable ids = args.arg(2).istable() ? (LuaTable) args.arg(2) : runtime.globals();
      return runtime.bridge().toLua(load(runtime, context, layout.checktable(), ids));
    }));
    runtime.globals().set("loadbitmap", LuaRuntime.function(args -> runtime.bridge().toLua(
        BitmapFactory.decodeFile(file(runtime, args.checkjstring(1)).getPath()))));
  }

  public static View load(LuaRuntime runtime, Context context, LuaTable layout, LuaTable ids) {
    return new LayoutLoader(runtime, context, ids).build(layout, null);
  }

  private static File file(LuaRuntime runtime, String path) {
    return new File(path).isAbsolute() ? new File(path) : new File(runtime.directory(), path);
  }

  private View build(LuaTable layout, ViewGroup parent) {
    LuaValue type = layout.get(1);
    Object made;
    if (type instanceof JavaClass) {
      LuaValue style = layout.get("style");
      LuaValue service = runtime.bridge().toLua(context);
      made =
          style.isnumber()
              ? type.invoke(LuaValue.varargsOf(service, LuaValue.NIL, style)).arg1().touserdata()
              : type.call(service).touserdata();
    } else if (type.isuserdata()) {
      made = type.touserdata();
    } else {
      throw new LuaError("loadlayout: the first item must be a View class");
    }
    if (!(made instanceof View)) {
      throw new LuaError("loadlayout: not a view: " + type.tojstring());
    }
    View view = (View) made;
    ViewGroup.LayoutParams params = params(layout, parent);
    for (LuaValue key : layout.keys()) {
      if (key.type() == LuaValue.TSTRING) {
        String name = key.tojstring();
        try {
          if (name.startsWith("layout_")) {
            place(params, name, layout.get(key));
          } else {
            property(view, name, layout.get(key));
          }
        } catch (LuaError | IllegalArgumentException | ClassCastException e) {
          runtimeWarning(name, e);
        }
      }
    }
    if (parent != null) {
      parent.addView(view, params);
    } else {
      view.setLayoutParams(params);
    }
    if (view instanceof ViewGroup && !(view instanceof android.widget.AdapterView)) {
      for (int i = 2; i <= layout.length(); i++) {
        LuaValue child = layout.get(i);
        if (child.istable()) {
          build((LuaTable) child, (ViewGroup) view);
        } else if (child.isuserdata() && child.touserdata() instanceof View) {
          ((ViewGroup) view).addView((View) child.touserdata());
        }
      }
    }
    return view;
  }

  private static void runtimeWarning(String name, RuntimeException e) {
    android.util.Log.w("TalkAccessExt", "loadlayout: " + name + ": " + e.getMessage());
  }

  private ViewGroup.LayoutParams params(LuaTable layout, ViewGroup parent) {
    int width = size(layout.get("layout_width"), true, ViewGroup.LayoutParams.WRAP_CONTENT);
    int height = size(layout.get("layout_height"), false, ViewGroup.LayoutParams.WRAP_CONTENT);
    if (parent instanceof LinearLayout) {
      return new LinearLayout.LayoutParams(width, height);
    } else if (parent instanceof RelativeLayout) {
      return new RelativeLayout.LayoutParams(width, height);
    } else if (parent instanceof android.widget.FrameLayout) {
      return new android.widget.FrameLayout.LayoutParams(width, height);
    }
    return new ViewGroup.MarginLayoutParams(width, height);
  }

  private void place(ViewGroup.LayoutParams params, String name, LuaValue value) {
    if (name.equals("layout_width") || name.equals("layout_height")) {
      return;
    }
    if (name.equals("layout_weight")) {
      ((LinearLayout.LayoutParams) params).weight = (float) value.checkdouble();
      return;
    }
    if (name.equals("layout_gravity")) {
      if (params instanceof LinearLayout.LayoutParams) {
        ((LinearLayout.LayoutParams) params).gravity = gravity(value);
      } else {
        ((android.widget.FrameLayout.LayoutParams) params).gravity = gravity(value);
      }
      return;
    }
    Integer rule = RULES.get(name);
    if (rule != null) {
      RelativeLayout.LayoutParams relative = (RelativeLayout.LayoutParams) params;
      if (value.type() == LuaValue.TSTRING && !value.tojstring().equals("true")) {
        relative.addRule(rule, idOf(value.tojstring()));
      } else {
        relative.addRule(rule);
      }
      return;
    }
    if (params instanceof ViewGroup.MarginLayoutParams && name.startsWith("layout_margin")) {
      ViewGroup.MarginLayoutParams margin = (ViewGroup.MarginLayoutParams) params;
      int pixels = size(value, true, 0);
      switch (name) {
        case "layout_margin":
          margin.setMargins(pixels, pixels, pixels, pixels);
          break;
        case "layout_marginLeft":
          margin.leftMargin = pixels;
          break;
        case "layout_marginRight":
          margin.rightMargin = pixels;
          break;
        case "layout_marginTop":
          margin.topMargin = pixels;
          break;
        case "layout_marginBottom":
          margin.bottomMargin = pixels;
          break;
        case "layout_marginStart":
          margin.setMarginStart(pixels);
          break;
        case "layout_marginEnd":
          margin.setMarginEnd(pixels);
          break;
        default:
          break;
      }
    }
  }

  private int idOf(String name) {
    Integer id = ids.get(name);
    if (id == null) {
      id = View.generateViewId();
      ids.put(name, id);
    }
    return id;
  }

  private void property(View view, String name, LuaValue value) {
    LuaValue target = runtime.bridge().toLua(view);
    switch (name) {
      case "id":
        view.setId(idOf(value.tojstring()));
        root.set(value, target);
        return;
      case "style":
        return;
      case "orientation":
        ((LinearLayout) view)
            .setOrientation(
                value.tojstring().equals("vertical") || value.tojstring().equals("1")
                    ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        return;
      case "gravity":
        target.get("setGravity").call(LuaValue.valueOf(gravity(value)));
        return;
      case "text":
        ((TextView) view).setText(value.tojstring());
        return;
      case "hint":
        ((TextView) view).setHint(value.tojstring());
        return;
      case "textSize":
        if (value.type() == LuaValue.TNUMBER) {
          ((TextView) view).setTextSize((float) value.todouble());
        } else {
          ((TextView) view).setTextSize(TypedValue.COMPLEX_UNIT_PX, size(value, true, 0));
        }
        return;
      case "textColor":
        ((TextView) view).setTextColor(color(value));
        return;
      case "textStyle":
        ((TextView) view).setTypeface(
            null,
            value.tojstring().contains("bold")
                ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        return;
      case "singleLine":
        ((TextView) view).setSingleLine(value.toboolean() || value.tojstring().equals("true"));
        return;
      case "password":
        ((EditText) view)
            .setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return;
      case "inputType":
        ((TextView) view).setInputType(inputType(value));
        return;
      case "background":
      case "backgroundColor":
        background(view, value);
        return;
      case "padding":
        int all = size(value, true, 0);
        view.setPadding(all, all, all, all);
        return;
      case "paddingLeft":
      case "paddingStart":
        view.setPadding(
            size(value, true, 0), view.getPaddingTop(), view.getPaddingRight(),
            view.getPaddingBottom());
        return;
      case "paddingRight":
      case "paddingEnd":
        view.setPadding(
            view.getPaddingLeft(), view.getPaddingTop(), size(value, true, 0),
            view.getPaddingBottom());
        return;
      case "paddingTop":
        view.setPadding(
            view.getPaddingLeft(), size(value, false, 0), view.getPaddingRight(),
            view.getPaddingBottom());
        return;
      case "paddingBottom":
        view.setPadding(
            view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(),
            size(value, false, 0));
        return;
      case "visibility":
        String visibility = value.tojstring();
        view.setVisibility(
            visibility.equals("gone") || visibility.equals("8")
                ? View.GONE
                : visibility.equals("invisible") || visibility.equals("4")
                    ? View.INVISIBLE : View.VISIBLE);
        return;
      case "src":
        ((ImageView) view)
            .setImageBitmap(
                BitmapFactory.decodeFile(file(runtime, value.tojstring()).getPath()));
        return;
      case "items":
        items(view, value.checktable());
        return;
      case "onClick":
        LuaValue function =
            value.type() == LuaValue.TSTRING
                ? LuaRuntime.function(args -> runtime.globals().get(value).invoke(args)) : value;
        target.set("onClick", function);
        return;
      default:
        target.set(name, value);
    }
  }

  private void items(View view, LuaTable table) {
    List<String> names = new ArrayList<>();
    for (int i = 1; i <= table.length(); i++) {
      names.add(table.get(i).tojstring());
    }
    boolean spinner = view instanceof Spinner;
    ArrayAdapter<String> adapter =
        new ArrayAdapter<>(
            context,
            spinner
                ? android.R.layout.simple_spinner_dropdown_item
                : android.R.layout.simple_list_item_1,
            names);
    if (spinner) {
      ((Spinner) view).setAdapter(adapter);
    } else {
      ((ListView) view).setAdapter(adapter);
    }
  }

  private void background(View view, LuaValue value) {
    if (value.isuserdata()) {
      view.setBackground((Drawable) value.touserdata());
    } else if (value.type() == LuaValue.TNUMBER || value.tojstring().startsWith("#")) {
      view.setBackgroundColor(color(value));
    } else {
      view.setBackground(
          Drawable.createFromPath(file(runtime, value.tojstring()).getPath()));
    }
  }

  private static int color(LuaValue value) {
    if (value.type() == LuaValue.TNUMBER) {
      return (int) (long) value.todouble();
    }
    return Color.parseColor(value.tojstring());
  }

  private static int inputType(LuaValue value) {
    if (value.type() == LuaValue.TNUMBER) {
      return value.toint();
    }
    switch (value.tojstring()) {
      case "number":
        return InputType.TYPE_CLASS_NUMBER;
      case "phone":
        return InputType.TYPE_CLASS_PHONE;
      case "textPassword":
        return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
      case "textMultiLine":
        return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
      default:
        return InputType.TYPE_CLASS_TEXT;
    }
  }

  private static int gravity(LuaValue value) {
    if (value.type() == LuaValue.TNUMBER) {
      return value.toint();
    }
    int gravity = 0;
    for (String part : value.tojstring().split("\\|")) {
      switch (part.trim()) {
        case "center":
          gravity |= Gravity.CENTER;
          break;
        case "left":
          gravity |= Gravity.LEFT;
          break;
        case "right":
          gravity |= Gravity.RIGHT;
          break;
        case "start":
          gravity |= Gravity.START;
          break;
        case "end":
          gravity |= Gravity.END;
          break;
        case "top":
          gravity |= Gravity.TOP;
          break;
        case "bottom":
          gravity |= Gravity.BOTTOM;
          break;
        case "center_horizontal":
          gravity |= Gravity.CENTER_HORIZONTAL;
          break;
        case "center_vertical":
          gravity |= Gravity.CENTER_VERTICAL;
          break;
        default:
          break;
      }
    }
    return gravity;
  }

  /** "10dp", "18sp", "50%w", "fill", "wrap_content" or a number of pixels. */
  private int size(LuaValue value, boolean width, int other) {
    if (value.isnil()) {
      return other;
    }
    if (value.type() == LuaValue.TNUMBER) {
      return value.toint();
    }
    String text = value.tojstring().trim();
    if (text.startsWith("fill") || text.startsWith("match")) {
      return ViewGroup.LayoutParams.MATCH_PARENT;
    } else if (text.startsWith("wrap")) {
      return ViewGroup.LayoutParams.WRAP_CONTENT;
    }
    int end = 0;
    while (end < text.length() && "+-.0123456789".indexOf(text.charAt(end)) >= 0) {
      end++;
    }
    double number;
    try {
      number = Double.parseDouble(text.substring(0, end));
    } catch (NumberFormatException e) {
      return other;
    }
    DisplayMetrics metrics = context.getResources().getDisplayMetrics();
    switch (text.substring(end)) {
      case "dp":
      case "dip":
        return (int) Math.round(number * metrics.density);
      case "sp":
        return Math.round(
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, (float) number, metrics));
      case "%w":
        return (int) (number * metrics.widthPixels / 100);
      case "%h":
        return (int) (number * metrics.heightPixels / 100);
      case "%":
        return (int) (number * (width ? metrics.widthPixels : metrics.heightPixels) / 100);
      default:
        return (int) number;
    }
  }
}
