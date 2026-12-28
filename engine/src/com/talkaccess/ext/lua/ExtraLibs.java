/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.lua;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.Locale;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaString;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

/** The libraries that Jieshuo extensions expect besides the ones of Lua. */
final class ExtraLibs {

  private static final int MAX_FILE = 64 * 1024 * 1024;

  private ExtraLibs() {}

  static void install(LuaRuntime runtime) {
    Globals globals = runtime.globals();
    LuaTable preload = (LuaTable) globals.get("package").get("preload");
    preload.set("import", LuaRuntime.function(args -> globals.get("import")));
    LuaTable json = json(runtime);
    for (String name : new String[] {"cjson", "json", "cjson.safe"}) {
      preload.set(name, LuaRuntime.function(args -> json));
    }
    globals.set("import", LuaRuntime.function(args -> {
      LuaTable target = args.arg(2).istable() ? (LuaTable) args.arg(2) : globals;
      if (args.arg1().istable()) {
        LuaTable names = (LuaTable) args.arg1();
        for (int i = 1; i <= names.length(); i++) {
          runtime.importName(names.get(i).tojstring(), target);
        }
        return LuaValue.TRUE;
      }
      return runtime.importName(args.checkjstring(1), target);
    }));
    globals.set("luajava", luajava(runtime));
    globals.set("utf8", utf8(globals));
    addTable((LuaTable) globals.get("table"));
    addIo((LuaTable) globals.get("io"));
    addWork(runtime);

    globals.set("_VERSION", LuaValue.valueOf("Lua 5.3"));
    LuaTable math = (LuaTable) globals.get("math");
    math.set("tointeger", LuaRuntime.function(args ->
        args.arg1().isnumber() && args.arg1().todouble() == Math.rint(args.arg1().todouble())
            ? args.arg1().tonumber() : LuaValue.NIL));
    math.set("type", LuaRuntime.function(args -> args.arg1().type() != LuaValue.TNUMBER
        ? LuaValue.NIL : LuaValue.valueOf(args.arg1().isinttype() ? "integer" : "float")));
    math.set("maxinteger", LuaValue.valueOf(9007199254740991d));
    math.set("mininteger", LuaValue.valueOf(-9007199254740991d));
    globals.set("unpack", globals.get("table").get("unpack"));
    globals.set("loadstring", globals.get("load"));
    globals.get("string").set("gfind", globals.get("string").get("gmatch"));
    globals.set("print", LuaRuntime.function(args -> {
      StringBuilder text = new StringBuilder();
      for (int i = 1; i <= args.narg(); i++) {
        text.append(i > 1 ? "\t" : "").append(args.arg(i).tojstring());
      }
      runtime.host().print(text.toString());
      return LuaValue.NONE;
    }));
    globals.set("each", LuaRuntime.function(args -> {
      Object source = args.checkuserdata(1);
      Iterator<?> iterator =
          source instanceof Iterable ? ((Iterable<?>) source).iterator() : (Iterator<?>) source;
      return LuaRuntime.function(
          none -> iterator.hasNext() ? runtime.bridge().toLua(iterator.next()) : LuaValue.NIL);
    }));
    globals.set("enum", LuaRuntime.function(args -> {
      Enumeration<?> source = (Enumeration<?>) args.checkuserdata(1);
      return LuaRuntime.function(
          none -> source.hasMoreElements()
              ? runtime.bridge().toLua(source.nextElement()) : LuaValue.NIL);
    }));
    globals.set("dump", LuaRuntime.function(
        args -> {
          StringBuilder text = new StringBuilder();
          dump(args.arg1(), text, 0);
          return LuaValue.valueOf(text.toString());
        }));
  }

  private static void dump(LuaValue value, StringBuilder text, int depth) {
    if (!value.istable() || depth > 6) {
      text.append(value.type() == LuaValue.TSTRING
          ? "\"" + value.tojstring() + "\"" : value.tojstring());
      return;
    }
    text.append("{");
    LuaTable table = (LuaTable) value;
    for (LuaValue key : table.keys()) {
      text.append("\n");
      for (int i = 0; i <= depth; i++) {
        text.append("  ");
      }
      text.append("[").append(key.tojstring()).append("]=");
      dump(table.get(key), text, depth + 1);
      text.append(",");
    }
    text.append("}");
  }

  // ---------------------------------------------------------------- luajava

  private static LuaTable luajava(LuaRuntime runtime) {
    JavaBridge bridge = runtime.bridge();
    LuaTable lib = new LuaTable();
    lib.set("bindClass", LuaRuntime.function(args -> classOf(runtime, args.arg1())));
    lib.set("new", LuaRuntime.function(
        args -> classOf(runtime, args.arg1()).invoke(args.subargs(2))));
    lib.set("newInstance", lib.get("new"));
    lib.set("createProxy", LuaRuntime.function(args -> {
      String[] names = args.checkjstring(1).split(",");
      Class<?>[] types = new Class<?>[names.length];
      for (int i = 0; i < names.length; i++) {
        types[i] = classOf(runtime, LuaValue.valueOf(names[i].trim())).javaClass();
        if (!types[i].isInterface()) {
          throw new LuaError(names[i] + " is not an interface");
        }
      }
      return bridge.toLua(bridge.proxy(args.arg(2), types));
    }));
    lib.set("createArray", LuaRuntime.function(args -> bridge.toLua(
        bridge.toArray(args.checktable(2), classOf(runtime, args.arg1()).javaClass()))));
    lib.set("newArray", LuaRuntime.function(args -> {
      int[] sizes = new int[args.narg() - 1];
      for (int i = 0; i < sizes.length; i++) {
        sizes[i] = args.checkint(i + 2);
      }
      return bridge.toLua(
          java.lang.reflect.Array.newInstance(classOf(runtime, args.arg1()).javaClass(), sizes));
    }));
    lib.set("instanceof", LuaRuntime.function(args -> LuaValue.valueOf(
        args.arg1().isuserdata()
            && classOf(runtime, args.arg(2)).javaClass().isInstance(args.arg1().touserdata()))));
    lib.set("tostring", LuaRuntime.function(args -> LuaValue.valueOf(args.arg1().tojstring())));
    lib.set("astable", LuaRuntime.function(args -> {
      Object source = args.checkuserdata(1);
      LuaTable table = new LuaTable();
      if (source.getClass().isArray()) {
        for (int i = 0; i < java.lang.reflect.Array.getLength(source); i++) {
          table.set(i + 1, bridge.toLua(java.lang.reflect.Array.get(source, i)));
        }
      } else if (source instanceof java.util.Map) {
        for (java.util.Map.Entry<?, ?> entry : ((java.util.Map<?, ?>) source).entrySet()) {
          table.set(bridge.toLua(entry.getKey()), bridge.toLua(entry.getValue()));
        }
      } else {
        int i = 1;
        for (Object item : (Iterable<?>) source) {
          table.set(i++, bridge.toLua(item));
        }
      }
      return table;
    }));
    lib.set("getContext", LuaRuntime.function(args -> {
      LuaValue activity = runtime.globals().rawget("activity");
      return activity.isnil() ? runtime.globals().rawget("service") : activity;
    }));
    lib.set("clear", LuaRuntime.function(args -> LuaValue.NONE));
    lib.set("override", LuaRuntime.function(args -> {
      throw new LuaError("luajava.override is not supported in Talk Access");
    }));
    return lib;
  }

  private static JavaClass classOf(LuaRuntime runtime, LuaValue value) {
    if (value instanceof JavaClass) {
      return (JavaClass) value;
    }
    if (value.isuserdata() && value.touserdata() instanceof Class) {
      return new JavaClass(runtime, (Class<?>) value.touserdata());
    }
    Class<?> type = runtime.findClass(value.checkjstring());
    if (type == null) {
      throw new LuaError("class not found: " + value.tojstring());
    }
    return new JavaClass(runtime, type);
  }

  // ---------------------------------------------------------------- background work

  private static void addWork(LuaRuntime runtime) {
    Globals globals = runtime.globals();
    globals.set("task", LuaRuntime.function(args -> {
      LuaValue work = args.arg1();
      if (work.type() == LuaValue.TNUMBER) {
        return runtime.bridge().toLua(
            LuaTask.delayed(runtime, work.tolong(), args.arg(2), args.subargs(3)));
      }
      LuaValue done = args.narg() > 1 ? args.arg(args.narg()) : LuaValue.NIL;
      boolean hasDone = done.isfunction();
      LuaValue[] rest = new LuaValue[Math.max(0, args.narg() - (hasDone ? 2 : 1))];
      for (int i = 0; i < rest.length; i++) {
        rest[i] = args.arg(i + 2);
      }
      return runtime.bridge().toLua(
          LuaTask.background(
              runtime, work, LuaValue.varargsOf(rest), hasDone ? done : LuaValue.NIL));
    }));
    globals.set("thread", LuaRuntime.function(args -> runtime.bridge().toLua(
        LuaTask.background(runtime, args.arg1(), args.subargs(2), LuaValue.NIL))));
    globals.set("timer", LuaRuntime.function(args -> runtime.bridge().toLua(
        LuaTask.repeating(
            runtime, args.arg1(), args.optlong(2, 0), args.optlong(3, 1000), args.subargs(4)))));
  }

  // ---------------------------------------------------------------- utf8

  private static LuaTable utf8(Globals globals) {
    LuaTable lib = new LuaTable();
    lib.set("charpattern", LuaString.valueOf(new byte[] {
        '[', 0, '-', 0x7F, (byte) 0xC2, '-', (byte) 0xF4, ']', '[', (byte) 0x80, '-', (byte) 0xBF,
        ']', '*'}));
    lib.set("char", LuaRuntime.function(args -> {
      StringBuilder text = new StringBuilder();
      for (int i = 1; i <= args.narg(); i++) {
        text.appendCodePoint(args.checkint(i));
      }
      return LuaValue.valueOf(text.toString());
    }));
    lib.set("len", LuaRuntime.function(args -> {
      LuaString text = args.checkstring(1);
      int from = bytePosition(args.optint(2, 1), text.length());
      int to = bytePosition(args.optint(3, -1), text.length());
      int count = 0;
      for (int i = from; i <= to; count++) {
        int size = sizeAt(text, i - 1);
        if (size == 0) {
          return LuaValue.varargsOf(LuaValue.NIL, LuaValue.valueOf(i));
        }
        i += size;
      }
      return LuaValue.valueOf(count);
    }));
    lib.set("sub", LuaRuntime.function(args -> {
      int[] codes = codes(args.checkjstring(1));
      int from = args.optint(2, 1);
      int to = args.optint(3, -1);
      from = from < 0 ? Math.max(codes.length + from + 1, 1) : Math.max(from, 1);
      to = to < 0 ? codes.length + to + 1 : Math.min(to, codes.length);
      return from > to ? LuaValue.EMPTYSTRING
          : LuaValue.valueOf(new String(codes, from - 1, to - from + 1));
    }));
    lib.set("reverse", LuaRuntime.function(args -> {
      int[] codes = codes(args.checkjstring(1));
      StringBuilder text = new StringBuilder();
      for (int i = codes.length - 1; i >= 0; i--) {
        text.appendCodePoint(codes[i]);
      }
      return LuaValue.valueOf(text.toString());
    }));
    lib.set("upper", LuaRuntime.function(args -> args.arg1().type() == LuaValue.TNUMBER
        ? LuaValue.valueOf(Character.toUpperCase(args.checkint(1)))
        : LuaValue.valueOf(args.checkjstring(1).toUpperCase(Locale.ROOT))));
    lib.set("lower", LuaRuntime.function(args -> args.arg1().type() == LuaValue.TNUMBER
        ? LuaValue.valueOf(Character.toLowerCase(args.checkint(1)))
        : LuaValue.valueOf(args.checkjstring(1).toLowerCase(Locale.ROOT))));
    lib.set("fold", lib.get("lower"));
    lib.set("title", lib.get("upper"));
    lib.set("byte", LuaRuntime.function(args -> {
      int[] codes = codes(args.checkjstring(1));
      int from = args.optint(2, 1);
      int to = args.optint(3, from);
      from = from < 0 ? codes.length + from + 1 : from;
      to = Math.min(to < 0 ? codes.length + to + 1 : to, codes.length);
      from = Math.max(from, 1);
      LuaValue[] values = new LuaValue[Math.max(0, to - from + 1)];
      for (int i = 0; i < values.length; i++) {
        values[i] = LuaValue.valueOf(codes[from - 1 + i]);
      }
      return LuaValue.varargsOf(values);
    }));
    lib.set("codepoint", LuaRuntime.function(args -> {
      LuaString text = args.checkstring(1);
      int from = bytePosition(args.optint(2, 1), text.length());
      int to = bytePosition(args.optint(3, from), text.length());
      if (from < 1 || to > text.length()) {
        throw new LuaError("out of range");
      }
      java.util.List<LuaValue> values = new java.util.ArrayList<>();
      for (int i = from; i <= to; ) {
        int size = sizeAt(text, i - 1);
        if (size == 0) {
          throw new LuaError("invalid UTF-8 code");
        }
        values.add(LuaValue.valueOf(codeAt(text, i - 1, size)));
        i += size;
      }
      return LuaValue.varargsOf(values.toArray(new LuaValue[0]));
    }));
    lib.set("codes", LuaRuntime.function(args -> {
      LuaString text = args.checkstring(1);
      int[] position = {0};
      return LuaRuntime.function(none -> {
        if (position[0] >= text.length()) {
          return LuaValue.NIL;
        }
        int start = position[0];
        int size = sizeAt(text, start);
        if (size == 0) {
          throw new LuaError("invalid UTF-8 code");
        }
        position[0] += size;
        return LuaValue.varargsOf(
            LuaValue.valueOf(start + 1), LuaValue.valueOf(codeAt(text, start, size)));
      });
    }));
    lib.set("offset", LuaRuntime.function(args -> {
      LuaString text = args.checkstring(1);
      int n = args.checkint(2);
      int length = text.length();
      int i = bytePosition(args.optint(3, n > 0 ? 1 : length + 1), length) - 1;
      if (i < 0 || i > length) {
        throw new LuaError("position out of range");
      }
      if (n == 0) {
        while (i > 0 && continues(text, i)) {
          i--;
        }
        return LuaValue.valueOf(i + 1);
      }
      if (continues(text, i)) {
        throw new LuaError("initial position is a continuation byte");
      }
      while (n < 0 && i > 0) {
        do {
          i--;
        } while (i > 0 && continues(text, i));
        n++;
      }
      if (n > 0) {
        n--;
        while (n > 0 && i < length) {
          do {
            i++;
          } while (continues(text, i));
          n--;
        }
      }
      return n == 0 ? LuaValue.valueOf(i + 1) : LuaValue.NIL;
    }));
    lib.set("insert", LuaRuntime.function(args -> {
      int[] codes = codes(args.checkjstring(1));
      if (args.narg() < 3) {
        return LuaValue.valueOf(args.checkjstring(1) + args.checkjstring(2));
      }
      int at = args.checkint(2);
      at = Math.max(0, Math.min(codes.length, at < 0 ? codes.length + at : at - 1));
      return LuaValue.valueOf(new String(codes, 0, at) + args.checkjstring(3)
          + new String(codes, at, codes.length - at));
    }));
    lib.set("remove", LuaRuntime.function(args -> {
      int[] codes = codes(args.checkjstring(1));
      int from = args.optint(2, -1);
      int to = args.optint(3, -1);
      from = Math.max(1, from < 0 ? codes.length + from + 1 : from);
      to = Math.min(codes.length, to < 0 ? codes.length + to + 1 : to);
      return from > to ? args.arg1() : LuaValue.valueOf(new String(codes, 0, from - 1)
          + new String(codes, to, codes.length - to));
    }));

    LuaTable strings = (LuaTable) globals.get("string");
    lib.set("match", LuaRuntime.function(args -> strings.get("match").invoke(byCharacter(args))));
    lib.set("gmatch", LuaRuntime.function(args -> strings.get("gmatch").invoke(byCharacter(args))));
    lib.set("gsub", LuaRuntime.function(args -> strings.get("gsub").invoke(byCharacter(args))));
    lib.set("find", LuaRuntime.function(args -> {
      LuaString text = args.checkstring(1);
      int init = args.optint(3, 1);
      int start = init < 0 ? Math.max(0, codes(text.tojstring()).length + init) : init - 1;
      int offset = 0;
      for (int i = 0; i < start && offset < text.length(); i++) {
        offset += Math.max(1, sizeAt(text, offset));
      }
      boolean plain = args.arg(4).toboolean();
      Varargs found = strings.get("find").invoke(LuaValue.varargsOf(new LuaValue[] {
          text, plain ? args.arg(2) : characterPattern(args.checkstring(2)),
          LuaValue.valueOf(offset + 1), LuaValue.valueOf(plain)}));
      if (found.arg1().isnil()) {
        return found;
      }
      LuaValue[] values = new LuaValue[found.narg()];
      for (int i = 0; i < values.length; i++) {
        values[i] = found.arg(i + 1);
      }
      int before = codes(text.substring(0, values[0].toint() - 1).tojstring()).length;
      int inside =
          codes(text.substring(values[0].toint() - 1, values[1].toint()).tojstring()).length;
      values[0] = LuaValue.valueOf(before + 1);
      values[1] = LuaValue.valueOf(before + inside);
      return LuaValue.varargsOf(values);
    }));
    return lib;
  }

  private static Varargs byCharacter(Varargs args) {
    LuaValue[] values = new LuaValue[args.narg()];
    for (int i = 0; i < values.length; i++) {
      values[i] = i == 1 ? characterPattern(args.checkstring(2)) : args.arg(i + 1);
    }
    return LuaValue.varargsOf(values);
  }

  /** A single dot matches one character instead of one byte. */
  private static LuaString characterPattern(LuaString pattern) {
    java.io.ByteArrayOutputStream result = new java.io.ByteArrayOutputStream();
    boolean set = false;
    for (int i = 0; i < pattern.length(); i++) {
      int c = pattern.luaByte(i);
      if (c == '%' && i + 1 < pattern.length()) {
        result.write(c);
        result.write(pattern.luaByte(++i));
        continue;
      }
      set = c == '[' || (set && c != ']');
      int next = i + 1 < pattern.length() ? pattern.luaByte(i + 1) : 0;
      if (c == '.' && !set && "*+-?".indexOf(next) < 0) {
        byte[] character = {
          '[', 1, '-', 0x7F, (byte) 0xC2, '-', (byte) 0xF4, ']', '[', (byte) 0x80, '-', (byte) 0xBF,
          ']', '*'};
        result.write(character, 0, character.length);
      } else {
        result.write(c);
      }
    }
    return LuaString.valueOf(result.toByteArray());
  }

  private static int[] codes(String text) {
    int[] codes = new int[text.codePointCount(0, text.length())];
    for (int i = 0, at = 0; i < codes.length; i++) {
      codes[i] = text.codePointAt(at);
      at += Character.charCount(codes[i]);
    }
    return codes;
  }

  private static int bytePosition(int position, int length) {
    return position >= 0 ? position : -position > length ? 0 : length + position + 1;
  }

  private static boolean continues(LuaString text, int at) {
    return at < text.length() && (text.luaByte(at) & 0xC0) == 0x80;
  }

  private static int sizeAt(LuaString text, int at) {
    int first = text.luaByte(at);
    int size = first < 0x80 ? 1 : first >= 0xF0 ? 4 : first >= 0xE0 ? 3 : first >= 0xC2 ? 2 : 0;
    for (int i = 1; i < size; i++) {
      if (!continues(text, at + i)) {
        return 0;
      }
    }
    return size;
  }

  private static int codeAt(LuaString text, int at, int size) {
    int first = text.luaByte(at);
    int code = size == 1 ? first : first & (0xFF >> (size + 1));
    for (int i = 1; i < size; i++) {
      code = (code << 6) | (text.luaByte(at + i) & 0x3F);
    }
    return code;
  }

  // ---------------------------------------------------------------- table and io

  private static void addTable(LuaTable lib) {
    lib.set("size", LuaRuntime.function(args -> LuaValue.valueOf(args.checktable(1).keyCount())));
    lib.set("clear", LuaRuntime.function(args -> {
      LuaTable table = args.checktable(1);
      for (LuaValue key : table.keys()) {
        table.rawset(key, LuaValue.NIL);
      }
      return LuaValue.NONE;
    }));
    lib.set("find", LuaRuntime.function(args -> {
      LuaTable table = args.checktable(1);
      for (LuaValue key : table.keys()) {
        if (table.rawget(key).raweq(args.arg(2))) {
          return key;
        }
      }
      return LuaValue.NIL;
    }));
    lib.set("clone", LuaRuntime.function(args -> copy(args.checktable(1), 0)));
    lib.set("const", LuaRuntime.function(args -> args.checktable(1)));
    lib.set("maxn", LuaRuntime.function(args -> {
      double highest = 0;
      for (LuaValue key : args.checktable(1).keys()) {
        if (key.type() == LuaValue.TNUMBER) {
          highest = Math.max(highest, key.todouble());
        }
      }
      return LuaValue.valueOf(highest);
    }));
    lib.set("foreach", LuaRuntime.function(args -> {
      LuaTable table = args.checktable(1);
      for (LuaValue key : table.keys()) {
        LuaValue result = args.arg(2).call(key, table.get(key));
        if (!result.isnil()) {
          return result;
        }
      }
      return LuaValue.NONE;
    }));
    lib.set("foreachi", LuaRuntime.function(args -> {
      LuaTable table = args.checktable(1);
      for (int i = 1; i <= table.length(); i++) {
        LuaValue result = args.arg(2).call(LuaValue.valueOf(i), table.get(i));
        if (!result.isnil()) {
          return result;
        }
      }
      return LuaValue.NONE;
    }));
  }

  private static LuaTable copy(LuaTable table, int depth) {
    if (depth > 50) {
      throw new LuaError("table is too deep");
    }
    LuaTable result = new LuaTable();
    for (LuaValue key : table.keys()) {
      LuaValue value = table.rawget(key);
      result.rawset(key, value.istable() ? copy((LuaTable) value, depth + 1) : value);
    }
    if (table.getmetatable() != null) {
      result.setmetatable(table.getmetatable());
    }
    return result;
  }

  private static void addIo(LuaTable lib) {
    lib.set("readall", LuaRuntime.function(args -> {
      File file = new File(args.checkjstring(1));
      if (file.length() > MAX_FILE) {
        return failure(file + ": file is too large");
      }
      try (InputStream input = new FileInputStream(file)) {
        byte[] bytes = new byte[(int) file.length()];
        int count = 0;
        for (int read; count < bytes.length
            && (read = input.read(bytes, count, bytes.length - count)) > 0; ) {
          count += read;
        }
        return LuaString.valueUsing(bytes, 0, count);
      } catch (IOException e) {
        return failure(e.getMessage());
      }
    }));
    lib.set("saveall", LuaRuntime.function(args -> {
      try (OutputStream output = new FileOutputStream(args.checkjstring(1))) {
        for (int i = 2; i <= args.narg(); i++) {
          LuaString text = args.checkstring(i);
          byte[] bytes = new byte[text.length()];
          text.copyInto(0, bytes, 0, bytes.length);
          output.write(bytes);
        }
        return LuaValue.TRUE;
      } catch (IOException e) {
        return failure(e.getMessage());
      }
    }));
    lib.set("isdir", LuaRuntime.function(args -> {
      File file = new File(args.checkjstring(1));
      return file.exists() ? LuaValue.valueOf(file.isDirectory()) : failure(file + ": not found");
    }));
    lib.set("mkdir", LuaRuntime.function(args -> {
      File file = new File(args.checkjstring(1));
      return file.mkdir() ? LuaValue.TRUE : failure(file + ": cannot create");
    }));
    lib.set("info", LuaRuntime.function(args -> {
      File file = new File(args.checkjstring(1));
      if (!file.exists()) {
        return failure(file + ": not found");
      }
      LuaTable info = new LuaTable();
      info.set("size", LuaValue.valueOf((double) file.length()));
      info.set("mtime", LuaValue.valueOf((double) (file.lastModified() / 1000)));
      info.set("atime", info.get("mtime"));
      info.set("ctime", info.get("mtime"));
      info.set("mode", LuaValue.valueOf(file.isDirectory() ? 16384 : 32768));
      return info;
    }));
    lib.set("ls", LuaRuntime.function(args -> {
      String[] names = new File(args.checkjstring(1)).list();
      if (names == null) {
        return failure(args.arg1().tojstring() + ": cannot read");
      }
      LuaTable list = new LuaTable();
      for (int i = 0; i < names.length; i++) {
        list.set(i + 1, LuaValue.valueOf(names[i]));
      }
      return list;
    }));
    lib.set("dir", LuaRuntime.function(args -> {
      String[] names = new File(args.checkjstring(1)).list();
      int[] next = {0};
      return LuaRuntime.function(none -> names == null || next[0] >= names.length
          ? LuaValue.NIL : LuaValue.valueOf(names[next[0]++]));
    }));
  }

  private static Varargs failure(String message) {
    return LuaValue.varargsOf(
        LuaValue.NIL, LuaValue.valueOf(String.valueOf(message)), LuaValue.valueOf(1));
  }

  // ---------------------------------------------------------------- json

  private static LuaTable json(LuaRuntime runtime) {
    LuaTable lib = new LuaTable();
    LuaValue nothing = runtime.bridge().toLua(new StringBuilder("null"));
    lib.set("null", nothing);
    lib.set("encode", LuaRuntime.function(args -> {
      StringBuilder text = new StringBuilder();
      Json.write(args.arg1(), nothing, text, 0);
      return LuaValue.valueOf(text.toString());
    }));
    lib.set("decode", LuaRuntime.function(
        args -> new Json(args.checkjstring(1), nothing).read()));
    return lib;
  }

}
