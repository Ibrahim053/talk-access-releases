/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.lua;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Member;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

/** Converts values between Lua and Java, and calls Java members by name. */
public final class JavaBridge {

  private static final int NO_MATCH = -1;

  /** Public members of a class, found once. */
  static final class Members {
    final Map<String, List<Method>> methods = new HashMap<>();
    final Map<String, Field> fields = new HashMap<>();
  }

  private final LuaRuntime runtime;
  private static final Map<Class<?>, Members> MEMBERS = new HashMap<>();

  JavaBridge(LuaRuntime runtime) {
    this.runtime = runtime;
  }

  // ---------------------------------------------------------------- Java to Lua

  public LuaValue toLua(Object value) {
    if (value == null) {
      return LuaValue.NIL;
    } else if (value instanceof LuaValue) {
      return (LuaValue) value;
    } else if (value instanceof Boolean) {
      return LuaValue.valueOf((Boolean) value);
    } else if (value instanceof Integer || value instanceof Short || value instanceof Byte) {
      return LuaValue.valueOf(((Number) value).intValue());
    } else if (value instanceof Long || value instanceof Float || value instanceof Double) {
      return LuaValue.valueOf(((Number) value).doubleValue());
    } else if (value instanceof String || value instanceof Character) {
      return LuaValue.valueOf(value.toString());
    } else if (value instanceof Class) {
      return new JavaClass(runtime, (Class<?>) value);
    }
    return new JavaObject(runtime, value);
  }

  // ---------------------------------------------------------------- Lua to Java

  /** The cost of passing the value as the type; NO_MATCH when it cannot be passed. */
  private static int cost(LuaValue value, Class<?> type) {
    if (LuaValue.class.isAssignableFrom(type)) {
      return type.isInstance(value) ? 0 : NO_MATCH;
    }
    if (value.isnil()) {
      return type.isPrimitive() ? NO_MATCH : type == Object.class ? 2 : 1;
    }
    if (value.isboolean()) {
      return type == boolean.class || type == Boolean.class ? 0 : type == Object.class ? 5 : NO_MATCH;
    }
    if (value.type() == LuaValue.TNUMBER) {
      return numberCost(value, type);
    }
    if (value.type() == LuaValue.TSTRING) {
      if (type == String.class) {
        return 0;
      } else if (type == CharSequence.class) {
        return 1;
      } else if (type == Object.class) {
        return 5;
      } else if (type == char.class || type == Character.class) {
        return value.tojstring().length() == 1 ? 3 : NO_MATCH;
      } else if (type == byte[].class) {
        return 15;
      }
      return type.isAssignableFrom(String.class) ? 6 : NO_MATCH;
    }
    if (value.isfunction()) {
      return type == Object.class ? 20 : type.isInterface() ? 1 : NO_MATCH;
    }
    if (value.istable()) {
      if (type.isArray()) {
        return tableFits((LuaTable) value, type.getComponentType()) ? 2 : NO_MATCH;
      } else if (type == Object.class) {
        return 20;
      } else if (type.isAssignableFrom(ArrayList.class)) {
        return 3;
      } else if (type.isAssignableFrom(HashMap.class)) {
        return 4;
      }
      return type.isInterface() ? 5 : NO_MATCH;
    }
    if (value.isuserdata()) {
      Object object = value.touserdata();
      if (type.isInstance(object)) {
        return type == object.getClass() ? 0 : type == Object.class ? 5 : type.isInterface() ? 2 : 1;
      } else if (type == String.class && object instanceof CharSequence) {
        return 10;
      }
      return type.isPrimitive() && wrapper(type).isInstance(object) ? 1 : NO_MATCH;
    }
    return NO_MATCH;
  }

  private static int numberCost(LuaValue value, Class<?> type) {
    boolean whole = value.todouble() == Math.rint(value.todouble());
    boolean fitsInt = whole && Math.abs(value.todouble()) <= 4294967295d;
    if (type == int.class || type == Integer.class) {
      return fitsInt ? 0 : 12;
    } else if (type == long.class || type == Long.class) {
      return whole ? (fitsInt ? 1 : 0) : 11;
    } else if (type == double.class || type == Double.class) {
      return whole ? 3 : 0;
    } else if (type == float.class || type == Float.class) {
      return whole ? 2 : 1;
    } else if (type == short.class || type == byte.class || type == Short.class || type == Byte.class) {
      return whole ? 4 : 13;
    } else if (type == Object.class || type == Number.class) {
      return 6;
    } else if (type == String.class) {
      return 30;
    } else if (type == CharSequence.class) {
      return 29;
    } else if (type == char.class) {
      return whole ? 25 : NO_MATCH;
    }
    return NO_MATCH;
  }

  private static boolean tableFits(LuaTable table, Class<?> type) {
    for (int i = 1; i <= table.length(); i++) {
      if (cost(table.get(i), type) == NO_MATCH) {
        return false;
      }
    }
    return true;
  }

  public Object toJava(LuaValue value, Class<?> type) {
    if (LuaValue.class.isAssignableFrom(type)) {
      return value;
    }
    if (value.isnil()) {
      return type.isPrimitive() ? defaultValue(type) : null;
    }
    Class<?> target = type.isPrimitive() ? wrapper(type) : type;
    if (value.isboolean()) {
      return target == Boolean.class || target == Object.class ? (Object) value.toboolean() : null;
    }
    if (value.type() == LuaValue.TNUMBER) {
      return toNumber(value, target);
    }
    if (value.type() == LuaValue.TSTRING) {
      if (target == Character.class) {
        return value.tojstring().isEmpty() ? '\0' : value.tojstring().charAt(0);
      } else if (target == byte[].class) {
        byte[] bytes = new byte[value.length()];
        value.checkstring().copyInto(0, bytes, 0, bytes.length);
        return bytes;
      } else if (Number.class.isAssignableFrom(target)) {
        return value.isnumber() ? toNumber(value.tonumber(), target) : null;
      }
      return value.tojstring();
    }
    if (value.isuserdata()) {
      Object object = value.touserdata();
      return target == String.class && !(object instanceof String) ? String.valueOf(object) : object;
    }
    if (value.istable()) {
      LuaTable table = (LuaTable) value;
      if (target.isArray()) {
        return toArray(table, target.getComponentType());
      } else if (target == Object.class) {
        return table;
      } else if (target.isAssignableFrom(ArrayList.class)) {
        List<Object> list = new ArrayList<>();
        for (int i = 1; i <= table.length(); i++) {
          list.add(toJava(table.get(i), Object.class));
        }
        return list;
      } else if (target.isAssignableFrom(HashMap.class)) {
        Map<Object, Object> map = new HashMap<>();
        for (LuaValue key : table.keys()) {
          map.put(toJava(key, Object.class), toJava(table.get(key), Object.class));
        }
        return map;
      }
    }
    if (target.isInterface()) {
      return proxy(value, target);
    }
    return value;
  }

  private static Object toNumber(LuaValue value, Class<?> target) {
    double number = value.todouble();
    if (target == Integer.class) {
      return (int) (long) number;
    } else if (target == Long.class) {
      return (long) number;
    } else if (target == Float.class) {
      return (float) number;
    } else if (target == Double.class) {
      return number;
    } else if (target == Short.class) {
      return (short) (long) number;
    } else if (target == Byte.class) {
      return (byte) (long) number;
    } else if (target == Character.class) {
      return (char) (long) number;
    } else if (target == Object.class || target == Number.class) {
      if (number != Math.rint(number)) {
        return number;
      }
      return number == (int) number ? (Object) (int) number : (Object) (long) number;
    }
    return value.tojstring();
  }

  Object toArray(LuaTable table, Class<?> component) {
    int length = table.length();
    Object array = Array.newInstance(component, length);
    for (int i = 0; i < length; i++) {
      Array.set(array, i, toJava(table.get(i + 1), component));
    }
    return array;
  }

  private static Object defaultValue(Class<?> type) {
    if (type == void.class) {
      return null;
    }
    return Array.get(Array.newInstance(type, 1), 0);
  }

  static Class<?> wrapper(Class<?> type) {
    if (type == int.class) {
      return Integer.class;
    } else if (type == long.class) {
      return Long.class;
    } else if (type == boolean.class) {
      return Boolean.class;
    } else if (type == float.class) {
      return Float.class;
    } else if (type == double.class) {
      return Double.class;
    } else if (type == char.class) {
      return Character.class;
    } else if (type == byte.class) {
      return Byte.class;
    } else if (type == short.class) {
      return Short.class;
    }
    return Void.class;
  }

  // ---------------------------------------------------------------- listeners

  /** Makes an object of the interface from a function, or from a table of functions. */
  Object proxy(LuaValue target, Class<?>... types) {
    InvocationHandler handler =
        (self, method, args) -> {
          if (method.getDeclaringClass() == Object.class) {
            switch (method.getName()) {
              case "equals":
                return self == args[0];
              case "hashCode":
                return System.identityHashCode(self);
              default:
                return "proxy " + types[0].getSimpleName();
            }
          }
          LuaValue function = target.istable() ? target.get(method.getName()) : target;
          Class<?> result = method.getReturnType();
          if (function.isnil()) {
            return defaultValue(result);
          }
          int count = args == null ? 0 : args.length;
          LuaValue[] values = new LuaValue[count];
          for (int i = 0; i < count; i++) {
            values[i] = toLua(args[i]);
          }
          LuaValue answer =
              runtime.callback(function, LuaValue.varargsOf(values), result != void.class);
          if (result == void.class) {
            return null;
          }
          if (result == boolean.class && !answer.isboolean()) {
            return !answer.isnil() && answer.toboolean();
          }
          return cost(answer, result) == NO_MATCH ? defaultValue(result) : toJava(answer, result);
        };
    return Proxy.newProxyInstance(types[0].getClassLoader() == null
        ? JavaBridge.class.getClassLoader() : types[0].getClassLoader(), types, handler);
  }

  // ---------------------------------------------------------------- calls

  /** Calls the method that fits the arguments best. */
  LuaValue call(Object self, Class<?> type, String name, Varargs args) {
    List<Method> candidates = members(type).methods.get(name);
    if (candidates == null) {
      throw new LuaError("no method '" + name + "' in " + type.getName());
    }
    Method method = null;
    Varargs used = args;
    // obj:method(...) passes the object again. Prefer the call without it.
    if (args.narg() > 0 && self != null && args.arg1().isuserdata()
        && args.arg1().touserdata() == self) {
      Varargs rest = args.subargs(2);
      method = best(candidates, rest);
      used = rest;
    }
    if (method == null) {
      method = best(candidates, args);
      used = args;
    }
    if (method == null) {
      throw new LuaError("bad arguments for " + type.getSimpleName() + "." + name + describe(args));
    }
    try {
      return toLua(method.invoke(self, arguments(method, used)));
    } catch (InvocationTargetException e) {
      throw wrap(e.getCause(), type.getSimpleName() + "." + name);
    } catch (IllegalAccessException e) {
      throw new LuaError(type.getSimpleName() + "." + name + ": " + e.getMessage());
    }
  }

  LuaValue construct(Class<?> type, Varargs args) {
    List<Constructor<?>> candidates = Arrays.asList(type.getConstructors());
    Constructor<?> constructor =
        Modifier.isAbstract(type.getModifiers()) ? null : best(candidates, args);
    if (constructor == null) {
      return null;
    }
    try {
      return toLua(constructor.newInstance(arguments(constructor, args)));
    } catch (InvocationTargetException e) {
      throw wrap(e.getCause(), type.getSimpleName());
    } catch (ReflectiveOperationException e) {
      throw new LuaError(type.getSimpleName() + ": " + e.getMessage());
    }
  }

  static RuntimeException wrap(Throwable cause, String where) {
    if (cause instanceof LuaError) {
      return (LuaError) cause;
    }
    if (cause instanceof Error && !(cause instanceof LinkageError)) {
      throw (Error) cause;
    }
    return new LuaError(where + ": " + cause);
  }

  private static String describe(Varargs args) {
    StringBuilder text = new StringBuilder("(");
    for (int i = 1; i <= args.narg(); i++) {
      LuaValue value = args.arg(i);
      text.append(i > 1 ? ", " : "");
      Object object = value.isuserdata() ? value.touserdata() : null;
      text.append(object == null ? value.typename() : object.getClass().getSimpleName());
    }
    return text.append(")").toString();
  }

  // Methods and constructors have a common type for this only since Android 8.

  private static Class<?>[] typesOf(Member member) {
    return member instanceof Method
        ? ((Method) member).getParameterTypes()
        : ((Constructor<?>) member).getParameterTypes();
  }

  private static boolean isVarArgs(Member member) {
    return member instanceof Method
        ? ((Method) member).isVarArgs()
        : ((Constructor<?>) member).isVarArgs();
  }

  private static <T extends Member> T best(List<T> candidates, Varargs args) {
    T found = null;
    int lowest = Integer.MAX_VALUE;
    for (T candidate : candidates) {
      int total = totalCost(candidate, args);
      if (total != NO_MATCH && total < lowest) {
        lowest = total;
        found = candidate;
      }
    }
    return found;
  }

  private static int totalCost(Member candidate, Varargs args) {
    Class<?>[] types = typesOf(candidate);
    int count = args.narg();
    int total = 0;
    if (count == types.length) {
      for (int i = 0; i < count && total != NO_MATCH; i++) {
        int cost = cost(args.arg(i + 1), types[i]);
        total = cost == NO_MATCH ? NO_MATCH : total + cost;
      }
      if (total != NO_MATCH) {
        return total;
      }
    }
    if (!isVarArgs(candidate) || count < types.length - 1) {
      return NO_MATCH;
    }
    total = 50;
    Class<?> component = types[types.length - 1].getComponentType();
    for (int i = 0; i < count; i++) {
      int cost = cost(args.arg(i + 1), i < types.length - 1 ? types[i] : component);
      if (cost == NO_MATCH) {
        return NO_MATCH;
      }
      total += cost;
    }
    return total;
  }

  private Object[] arguments(Member target, Varargs args) {
    Class<?>[] types = typesOf(target);
    int count = args.narg();
    Object[] values = new Object[types.length];
    int last = types.length - 1;
    boolean spread =
        isVarArgs(target)
            && !(count == types.length && cost(args.arg(count), types[last]) != NO_MATCH);
    for (int i = 0; i < types.length; i++) {
      if (spread && i == last) {
        Class<?> component = types[last].getComponentType();
        Object rest = Array.newInstance(component, count - last);
        for (int j = last; j < count; j++) {
          Array.set(rest, j - last, toJava(args.arg(j + 1), component));
        }
        values[i] = rest;
      } else {
        values[i] = toJava(args.arg(i + 1), types[i]);
      }
    }
    return values;
  }

  // ---------------------------------------------------------------- members

  static Members members(Class<?> type) {
    synchronized (MEMBERS) {
      Members members = MEMBERS.get(type);
      if (members == null) {
        members = new Members();
        for (Method method : type.getMethods()) {
          Method open = accessible(type, method);
          List<Method> named = members.methods.get(method.getName());
          if (named == null) {
            named = new ArrayList<>();
            members.methods.put(method.getName(), named);
          }
          // Bridge methods repeat another one, but some exist alone. They come last.
          named.add(method.isBridge() ? named.size() : 0, open);
        }
        for (Field field : type.getFields()) {
          if (!members.fields.containsKey(field.getName())) {
            members.fields.put(field.getName(), field);
          }
        }
        MEMBERS.put(type, members);
      }
      return members;
    }
  }

  /** A public method of a private class is called through its public parent. */
  private static Method accessible(Class<?> type, Method method) {
    if (Modifier.isPublic(method.getDeclaringClass().getModifiers())) {
      return method;
    }
    for (Class<?> parent = type; parent != null; parent = parent.getSuperclass()) {
      Method found = declared(parent, method);
      if (found != null) {
        return found;
      }
      for (Class<?> declared : parent.getInterfaces()) {
        found = declared(declared, method);
        if (found != null) {
          return found;
        }
      }
    }
    try {
      method.setAccessible(true);
    } catch (RuntimeException e) {
      // The call will tell the user.
    }
    return method;
  }

  private static Method declared(Class<?> type, Method method) {
    if (!Modifier.isPublic(type.getModifiers())) {
      return null;
    }
    try {
      Method found = type.getMethod(method.getName(), method.getParameterTypes());
      return Modifier.isPublic(found.getDeclaringClass().getModifiers()) ? found : null;
    } catch (NoSuchMethodException e) {
      return null;
    }
  }

  static boolean isMethod(Class<?> type, String name) {
    return members(type).methods.containsKey(name);
  }

  /** Reads a field, a getter, or an item of a map. Returns null when there is none. */
  LuaValue read(Object self, Class<?> type, String name) {
    Field field = members(type).fields.get(name);
    if (field != null && (self != null || Modifier.isStatic(field.getModifiers()))) {
      try {
        return toLua(field.get(self));
      } catch (IllegalAccessException e) {
        throw new LuaError(name + ": " + e.getMessage());
      }
    }
    String capital = capital(name);
    for (String getter : new String[] {"get" + capital, "is" + capital}) {
      if (hasMethod(type, getter, 0)) {
        return call(self, type, getter, LuaValue.NONE);
      }
    }
    if (self instanceof Map) {
      return toLua(((Map<?, ?>) self).get(name));
    }
    return null;
  }

  void write(Object self, Class<?> type, String name, LuaValue value) {
    if (name.startsWith("on") && name.length() > 2) {
      String setter = "setOn" + name.substring(2) + "Listener";
      if (hasMethod(type, setter, 1)) {
        call(self, type, setter, value.isnil() ? LuaValue.NIL : value);
        return;
      }
    }
    Field field = members(type).fields.get(name);
    if (field != null && !Modifier.isFinal(field.getModifiers())) {
      try {
        field.set(self, toJava(value, field.getType()));
        return;
      } catch (IllegalAccessException e) {
        throw new LuaError(name + ": " + e.getMessage());
      }
    }
    if (hasMethod(type, "set" + capital(name), 1)) {
      call(self, type, "set" + capital(name), value);
      return;
    }
    if (self instanceof Map) {
      put(self, name, toJava(value, Object.class));
      return;
    }
    throw new LuaError("cannot set '" + name + "' of " + type.getName());
  }

  @SuppressWarnings("unchecked")
  static void put(Object map, Object key, Object value) {
    if (value == null) {
      ((Map<Object, Object>) map).remove(key);
    } else {
      ((Map<Object, Object>) map).put(key, value);
    }
  }

  static boolean hasMethod(Class<?> type, String name, int count) {
    List<Method> named = members(type).methods.get(name);
    if (named != null) {
      for (Method method : named) {
        if (method.getParameterTypes().length == count) {
          return true;
        }
      }
    }
    return false;
  }

  private static String capital(String name) {
    return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
  }

  static int size(Object object) {
    if (object.getClass().isArray()) {
      return Array.getLength(object);
    } else if (object instanceof Collection) {
      return ((Collection<?>) object).size();
    } else if (object instanceof Map) {
      return ((Map<?, ?>) object).size();
    }
    return object instanceof CharSequence ? ((CharSequence) object).length() : 0;
  }
}
