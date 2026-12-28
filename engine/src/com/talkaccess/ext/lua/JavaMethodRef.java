/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.lua;

import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.VarArgFunction;

/** A Java method together with its object. */
final class JavaMethodRef extends VarArgFunction {

  private final LuaRuntime runtime;
  private final Object self;
  private final Class<?> type;
  private final String method;

  JavaMethodRef(LuaRuntime runtime, Object self, Class<?> type, String method) {
    this.runtime = runtime;
    this.self = self;
    this.type = type;
    this.method = method;
  }

  @Override
  public Varargs invoke(Varargs args) {
    return runtime.bridge().call(self, type, method, args);
  }

  @Override
  public String tojstring() {
    return "function: " + type.getSimpleName() + "." + method;
  }

  @Override
  public LuaValue get(LuaValue key) {
    return LuaValue.NIL;
  }
}
