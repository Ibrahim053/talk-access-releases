/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import com.talkaccess.ext.lua.LuaRuntime;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaValue;

/** A picture that a function draws: function(canvas, paint, self). */
public class LuaDrawable extends Drawable {

  private final LuaRuntime runtime = LuaRuntime.current();
  private final LuaFunction painter;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

  public LuaDrawable(LuaFunction painter) {
    this.painter = painter;
  }

  public Paint getPaint() {
    return paint;
  }

  @Override
  public void draw(Canvas canvas) {
    if (runtime == null) {
      return;
    }
    runtime.callback(
        painter,
        LuaValue.varargsOf(
            runtime.bridge().toLua(canvas),
            runtime.bridge().toLua(paint),
            runtime.bridge().toLua(this)),
        true);
  }

  @Override
  public void setAlpha(int alpha) {
    paint.setAlpha(alpha);
  }

  @Override
  public void setColorFilter(ColorFilter filter) {
    paint.setColorFilter(filter);
  }

  @Override
  public int getOpacity() {
    return PixelFormat.TRANSLUCENT;
  }
}
