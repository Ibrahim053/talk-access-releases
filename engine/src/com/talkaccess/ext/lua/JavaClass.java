/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.lua;

import java.lang.reflect.Array;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaUserdata;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

/** A Java class in Lua. Calling it makes an object: Button(activity). */
public final class JavaClass extends LuaUserdata {

  private final LuaRuntime runtime;
  private final Class<?> type;

  JavaClass(LuaRuntime runtime, Class<?> type) {
    super(type, runtime.objectMetatable());
    this.runtime = runtime;
    this.type = type;
  }

  public Class<?> javaClass() {
    return type;
  }

  @Override
  public LuaValue get(LuaValue key) {
    if (key.type() == LuaValue.TNUMBER) {
      return runtime.bridge().toLua(Array.newInstance(type, key.toint()));
    }
    String name = key.tojstring();
    if (name.equals("class")) {
      return new JavaObject(runtime, type);
    } else if (name.equals("new")) {
      return new org.luaj.vm2.lib.VarArgFunction() {
        @Override
        public Varargs invoke(Varargs args) {
          return JavaClass.this.invoke(
              args.arg1() instanceof JavaClass ? args.subargs(2) : args);
        }
      };
    }
    if (JavaBridge.isMethod(type, name)) {
      // A class also has the methods of Class itself, such as getName. The static one wins.
      return new JavaMethodRef(runtime, null, type, name);
    }
    if (JavaBridge.members(type).fields.containsKey(name)) {
      LuaValue value = runtime.bridge().read(null, type, name);
      if (value != null) {
        return value;
      }
    }
    Class<?> inner = runtime.findClass(type.getName() + "$" + name);
    if (inner != null) {
      return new JavaClass(runtime, inner);
    }
    if (JavaBridge.isMethod(Class.class, name)) {
      return new JavaMethodRef(runtime, type, Class.class, name);
    }
    return LuaValue.NIL;
  }

  @Override
  public void set(LuaValue key, LuaValue value) {
    runtime.bridge().write(null, type, key.tojstring(), value);
  }

  @Override
  public Varargs invoke(Varargs args) {
    LuaValue first = args.arg1();
    boolean one = args.narg() == 1;
    if (type.isInterface() && one && (first.istable() || first.isfunction())) {
      return new JavaObject(runtime, runtime.bridge().proxy(first, type));
    }
    if (type.isPrimitive() && one && !first.istable()) {
      return runtime.bridge().toLua(runtime.bridge().toJava(first, type));
    }
    if (!type.isPrimitive()) {
      LuaValue made = runtime.bridge().construct(type, args);
      if (made != null) {
        return made;
      }
    }
    if (one && first.istable()) {
      return new JavaObject(runtime, runtime.bridge().toArray((LuaTable) first, type));
    }
    if (one && first.isnumber() && type.isPrimitive()) {
      return new JavaObject(runtime, Array.newInstance(type, first.toint()));
    }
    throw new LuaError("cannot make a " + type.getName() + " from these arguments");
  }

  @Override
  public LuaValue call() {
    return invoke(LuaValue.NONE).arg1();
  }

  @Override
  public LuaValue call(LuaValue a) {
    return invoke(a).arg1();
  }

  @Override
  public LuaValue call(LuaValue a, LuaValue b) {
    return invoke(LuaValue.varargsOf(a, b)).arg1();
  }

  @Override
  public LuaValue call(LuaValue a, LuaValue b, LuaValue c) {
    return invoke(LuaValue.varargsOf(a, b, c)).arg1();
  }
}
