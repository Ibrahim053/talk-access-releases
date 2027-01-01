/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.lua;

import java.lang.reflect.Array;
import java.util.List;
import java.util.Map;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaUserdata;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

/** A Java object in Lua. Methods are called with a dot: service.speak("text"). */
public final class JavaObject extends LuaUserdata {

  private final LuaRuntime runtime;

  JavaObject(LuaRuntime runtime, Object object) {
    super(object, runtime.objectMetatable());
    this.runtime = runtime;
  }

  @Override
  public LuaValue setmetatable(LuaValue metatable) {
    throw new LuaError("cannot change the metatable of a Java object");
  }

  @Override
  public LuaValue get(LuaValue key) {
    Object self = m_instance;
    if (key.type() == LuaValue.TNUMBER) {
      int index = key.toint();
      if (self.getClass().isArray()) {
        checkIndex(index, Array.getLength(self));
        return runtime.bridge().toLua(Array.get(self, index));
      } else if (self instanceof List) {
        checkIndex(index, ((List<?>) self).size());
        return runtime.bridge().toLua(((List<?>) self).get(index));
      }
    }
    if (key.type() != LuaValue.TSTRING) {
      if (self instanceof Map) {
        Object javaKey = runtime.bridge().toJava(key, Object.class);
        return runtime.bridge().toLua(((Map<?, ?>) self).get(javaKey));
      }
      return LuaValue.NIL;
    }
    String name = key.tojstring();
    if (self.getClass().isArray() && name.equals("length")) {
      return LuaValue.valueOf(Array.getLength(self));
    }
    if (JavaBridge.isMethod(self.getClass(), name)) {
      return new JavaMethodRef(runtime, self, self.getClass(), name);
    }
    LuaValue value = runtime.bridge().read(self, self.getClass(), name);
    if (value == null) {
      boolean service = self.getClass().getSimpleName().equals("ScriptService");
      runtime.miss((service ? "service" : self.getClass().getSimpleName()) + "." + name);
    }
    return value == null ? LuaValue.NIL : value;
  }

  @Override
  public void set(LuaValue key, LuaValue value) {
    Object self = m_instance;
    if (key.type() == LuaValue.TNUMBER) {
      int index = key.toint();
      if (self.getClass().isArray()) {
        checkIndex(index, Array.getLength(self));
        Class<?> component = self.getClass().getComponentType();
        Array.set(self, index, runtime.bridge().toJava(value, component));
        return;
      } else if (self instanceof List) {
        @SuppressWarnings("unchecked")
        List<Object> list = (List<Object>) self;
        Object item = runtime.bridge().toJava(value, Object.class);
        if (index == list.size()) {
          list.add(item);
        } else {
          checkIndex(index, list.size());
          list.set(index, item);
        }
        return;
      }
    }
    if (key.type() != LuaValue.TSTRING) {
      if (self instanceof Map) {
        JavaBridge.put(
            self,
            runtime.bridge().toJava(key, Object.class),
            runtime.bridge().toJava(value, Object.class));
        return;
      }
      throw new LuaError("cannot set a value of " + self.getClass().getName());
    }
    runtime.bridge().write(self, self.getClass(), key.tojstring(), value);
  }

  /** view{text="..."} sets several properties at once. */
  @Override
  public LuaValue call(LuaValue argument) {
    if (!argument.istable()) {
      throw new LuaError("cannot call a " + m_instance.getClass().getName());
    }
    LuaTable table = (LuaTable) argument;
    for (LuaValue key : table.keys()) {
      set(key, table.get(key));
    }
    return this;
  }

  @Override
  public LuaValue call() {
    throw new LuaError("cannot call a " + m_instance.getClass().getName());
  }

  @Override
  public LuaValue call(LuaValue a, LuaValue b) {
    return call(a);
  }

  @Override
  public LuaValue call(LuaValue a, LuaValue b, LuaValue c) {
    return call(a);
  }

  @Override
  public Varargs invoke(Varargs args) {
    return call(args.arg1());
  }

  @Override
  public LuaValue len() {
    return LuaValue.valueOf(JavaBridge.size(m_instance));
  }

  @Override
  public int length() {
    return JavaBridge.size(m_instance);
  }

  @Override
  public int hashCode() {
    return System.identityHashCode(m_instance);
  }

  private static void checkIndex(int index, int size) {
    if (index < 0 || index >= size) {
      throw new LuaError("index " + index + " out of range, size " + size);
    }
  }
}
