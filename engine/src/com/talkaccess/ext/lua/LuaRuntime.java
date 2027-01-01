/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.lua;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LoadState;
import org.luaj.vm2.LuaClosure;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Prototype;
import org.luaj.vm2.UpValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.compiler.LuaC;
import org.luaj.vm2.lib.Bit32Lib;
import org.luaj.vm2.lib.CoroutineLib;
import org.luaj.vm2.lib.DebugLib;
import org.luaj.vm2.lib.PackageLib;
import org.luaj.vm2.lib.TableLib;
import org.luaj.vm2.lib.VarArgFunction;
import org.luaj.vm2.lib.jse.JseBaseLib;
import org.luaj.vm2.lib.jse.JseIoLib;
import org.luaj.vm2.lib.jse.JseMathLib;
import org.luaj.vm2.lib.jse.JseOsLib;
import org.luaj.vm2.lib.jse.JseStringLib;

/** Runs one extension. Each run has its own globals. */
public final class LuaRuntime {

  /** What the runtime needs from the app. */
  public interface Host {
    boolean isMainThread();

    void runOnMain(Runnable task, long delayMs);

    void print(String text);

    void onError(String message);

    /** The extension called something that is not here. */
    void onMissing(String part, String message);

    /** Classes that Jieshuo extensions import under another name. */
    String translateClass(String name);
  }

  /** Stops an extension that would otherwise freeze the reader. Lua cannot catch it. */
  static final class TimeoutError extends Error {
    TimeoutError() {
      super("the extension took too long and was stopped");
    }
  }

  private static final class Watchdog extends DebugLib {
    private long deadline = Long.MAX_VALUE;
    private int count = 0;

    @Override
    public void onInstruction(int pc, Varargs varargs, int top) {
      if ((++count & 1023) == 0 && System.nanoTime() > deadline) {
        throw new TimeoutError();
      }
      super.onInstruction(pc, varargs, top);
    }
  }

  private static final long MAX_RUN_NANOS = 3_500_000_000L;
  private static final Map<String, Class<?>> CLASSES = new HashMap<>();
  private static final java.util.Set<String> MISSING = new java.util.HashSet<>();

  private final Host host;
  private final File directory;
  private final Globals globals = new Globals();
  private final JavaBridge bridge = new JavaBridge(this);
  private final Watchdog watchdog = new Watchdog();
  private final List<String> packages = new ArrayList<>();
  private final List<Runnable> closers = new ArrayList<>();
  private LuaTable objectMetatable;
  private int depth = 0;
  private volatile boolean closed = false;

  public LuaRuntime(Host host, File directory) {
    this.host = host;
    this.directory = directory;
    globals.load(new JseBaseLib());
    globals.load(new PackageLib());
    globals.load(new Bit32Lib());
    globals.load(new TableLib());
    globals.load(new JseStringLib());
    globals.load(new CoroutineLib());
    globals.load(new JseMathLib());
    globals.load(new JseIoLib());
    globals.load(new JseOsLib());
    LoadState.install(globals);
    LuaC.install(globals);
    globals.load(watchdog);
    globals.finder = this::openResource;
    globals.get("package").set("path", "?.lua;?/init.lua");
    packages.add("java.lang.");
    packages.add("java.util.");
    packages.add("com.androlua.");
    ExtraLibs.install(this);
    // The app must not close because of an extension.
    globals.get("os").set("exit", function(args -> LuaValue.NONE));
    LuaTable metatable = new LuaTable();
    metatable.set("__index", function(args -> missingGlobal(args.arg(2))));
    globals.setmetatable(metatable);
  }

  public Globals globals() {
    return globals;
  }

  public JavaBridge bridge() {
    return bridge;
  }

  Host host() {
    return host;
  }

  public File directory() {
    return directory;
  }

  public void set(String name, Object value) {
    globals.set(name, bridge.toLua(value));
  }

  LuaValue objectMetatable() {
    if (objectMetatable == null) {
      LuaTable table = new LuaTable();
      table.set(
          LuaValue.CONCAT,
          function(args -> LuaValue.valueOf(args.arg(1).tojstring() + args.arg(2).tojstring())));
      objectMetatable = table;
    }
    return objectMetatable;
  }

  /** Java code of a Lua function. */
  public interface Body {
    Varargs invoke(Varargs args);
  }

  public static LuaValue function(Body body) {
    return new VarArgFunction() {
      @Override
      public Varargs invoke(Varargs args) {
        return body.invoke(args);
      }
    };
  }

  // ---------------------------------------------------------------- running

  /** Runs a file of the extension. Errors go to the host. Returns null after an error. */
  public Varargs runFile(File file, Varargs args) {
    return guard(
        () -> {
          try (InputStream input = new FileInputStream(file)) {
            return globals.load(input, "@" + file.getName(), "t", globals).invoke(args);
          } catch (IOException e) {
            throw new LuaError(e.toString());
          }
        });
  }

  public Varargs runText(String code, String name) {
    return guard(() -> globals.load(code, name).invoke());
  }

  private interface Action {
    Varargs run();
  }

  private static final ThreadLocal<LuaRuntime> CURRENT = new ThreadLocal<>();

  /** The runtime whose code runs on this thread, or null. */
  public static LuaRuntime current() {
    return CURRENT.get();
  }

  private Varargs guard(Action action) {
    synchronized (this) {
      if (closed) {
        return null;
      }
      LuaRuntime before = CURRENT.get();
      CURRENT.set(this);
      boolean outer = depth++ == 0;
      if (outer && host.isMainThread()) {
        watchdog.deadline = System.nanoTime() + MAX_RUN_NANOS;
      }
      try {
        return action.run();
      } catch (LuaError e) {
        String message = String.valueOf(e.getMessage());
        if (missed != null && message.contains("attempt to call")) {
          host.onMissing(missed, message);
        } else {
          host.onError(message);
        }
      } catch (TimeoutError e) {
        host.onError(e.getMessage());
      } catch (RuntimeException | Error e) {
        host.onError(e.toString());
      } finally {
        CURRENT.set(before);
        if (--depth == 0) {
          watchdog.deadline = Long.MAX_VALUE;
        }
      }
      return null;
    }
  }

  /**
   * Calls a function for a listener. The user interface belongs to the main thread, so calls from
   * other threads move there, unless Java waits for the answer.
   */
  public LuaValue callback(LuaValue function, Varargs args, boolean needsAnswer) {
    if (!needsAnswer && !host.isMainThread() && !background) {
      host.runOnMain(() -> callback(function, args, false), 0);
      return LuaValue.NIL;
    }
    Varargs result = guard(() -> function.invoke(args));
    return result == null ? LuaValue.NIL : result.arg1();
  }

  /** Calls a global function when the extension has one. */
  public LuaValue callGlobal(String name, Object... values) {
    LuaValue function = globals.rawget(name);
    if (!function.isfunction()) {
      return LuaValue.NIL;
    }
    LuaValue[] args = new LuaValue[values.length];
    for (int i = 0; i < values.length; i++) {
      args[i] = bridge.toLua(values[i]);
    }
    return callback(function, LuaValue.varargsOf(args), true);
  }

  /** Runs when the extension is closed. */
  public void onClose(Runnable closer) {
    synchronized (closers) {
      closers.add(closer);
    }
  }

  public void close() {
    closed = true;
    synchronized (closers) {
      for (Runnable closer : closers) {
        closer.run();
      }
      closers.clear();
    }
  }

  public boolean isClosed() {
    return closed;
  }

  // ---------------------------------------------------------------- background work

  private boolean background = false;

  /** A second runtime for another thread. It does not share variables with this one. */
  LuaRuntime child() {
    LuaRuntime child = new LuaRuntime(host, directory);
    child.background = true;
    child.packages.clear();
    child.packages.addAll(packages);
    for (String name : new String[] {"service", "activity", "this"}) {
      child.globals.set(name, globals.rawget(name));
    }
    child.globals.set("call", function(args -> {
      LuaValue target = args.arg1();
      host.runOnMain(
          () -> callback(globals.get(target), args.subargs(2), false), 0);
      return LuaValue.NONE;
    }));
    child.globals.set("set", function(args -> {
      host.runOnMain(() -> globals.set(args.arg1(), args.arg(2)), 0);
      return LuaValue.NONE;
    }));
    return child;
  }

  /** Copies a function to this runtime. Its local variables from outside are empty here. */
  LuaValue adopt(LuaValue function) {
    if (function.type() == LuaValue.TSTRING) {
      return globals.load(function.tojstring(), "task");
    }
    if (!(function instanceof LuaClosure)) {
      return function;
    }
    Prototype prototype = ((LuaClosure) function).p;
    LuaClosure copy = new LuaClosure(prototype, globals);
    for (int i = 0; i < prototype.upvalues.length; i++) {
      boolean environment = LuaValue.ENV.eq_b(
          prototype.upvalues[i].name == null ? LuaValue.valueOf("") : prototype.upvalues[i].name);
      copy.upValues[i] =
          new UpValue(new LuaValue[] {environment ? globals : LuaValue.NIL}, 0);
    }
    return copy;
  }

  Varargs run(LuaValue function, Varargs args) {
    return guard(() -> function.invoke(args));
  }

  // ---------------------------------------------------------------- classes and files

  /** import "android.widget.*", import "android.widget.Button", or import "file". */
  LuaValue importName(String name, LuaTable target) {
    if (name.endsWith("*")) {
      String prefix = name.substring(0, name.length() - 1);
      if (!packages.contains(prefix)) {
        packages.add(prefix);
      }
      return LuaValue.TRUE;
    }
    Class<?> type = findClass(name);
    if (type == null) {
      LuaValue value = globals.get("require").call(LuaValue.valueOf(name));
      return value;
    }
    LuaValue value = new JavaClass(this, type);
    String simple = name.substring(Math.max(name.lastIndexOf('.'), name.lastIndexOf('$')) + 1);
    target.rawset(simple, value);
    return value;
  }

  public Class<?> findClass(String name) {
    Class<?> primitive = primitive(name);
    if (primitive != null) {
      return primitive;
    }
    synchronized (CLASSES) {
      Class<?> known = CLASSES.get(name);
      if (known != null) {
        return known;
      }
      if (MISSING.contains(name)) {
        return null;
      }
      Class<?> found = load(host.translateClass(name));
      // a.b.Outer.Inner is a.b.Outer$Inner.
      int dot = name.lastIndexOf('.');
      if (found == null && dot > 0 && Character.isUpperCase(name.charAt(dot + 1 < name.length() ? dot + 1 : dot))
          && name.indexOf('$') < 0) {
        String outer = name.substring(0, dot);
        int outerDot = outer.lastIndexOf('.');
        if (outerDot > 0 && outerDot + 1 < outer.length()
            && Character.isUpperCase(outer.charAt(outerDot + 1))) {
          found = load(host.translateClass(outer + "$" + name.substring(dot + 1)));
        }
      }
      if (found == null) {
        MISSING.add(name);
      } else {
        CLASSES.put(name, found);
      }
      return found;
    }
  }

  private static Class<?> load(String name) {
    try {
      return Class.forName(name, true, LuaRuntime.class.getClassLoader());
    } catch (ClassNotFoundException | LinkageError e) {
      return null;
    }
  }

  private static Class<?> primitive(String name) {
    switch (name) {
      case "int":
        return int.class;
      case "long":
        return long.class;
      case "float":
        return float.class;
      case "double":
        return double.class;
      case "boolean":
        return boolean.class;
      case "byte":
        return byte.class;
      case "char":
        return char.class;
      case "short":
        return short.class;
      default:
        return null;
    }
  }

  /** What the code has asked for last without finding it, or null. */
  private volatile String missed;

  void miss(String name) {
    missed = name;
  }

  private LuaValue missingGlobal(LuaValue key) {
    LuaValue found = findGlobal(key);
    if (found.isnil() && key.type() == LuaValue.TSTRING) {
      miss(key.tojstring());
    }
    return found;
  }

  private LuaValue findGlobal(LuaValue key) {
    if (key.type() != LuaValue.TSTRING) {
      return LuaValue.NIL;
    }
    String name = key.tojstring();
    if (name.isEmpty()) {
      return LuaValue.NIL;
    }
    if (primitive(name) != null) {
      return new JavaClass(this, primitive(name));
    }
    if (name.equals("android") || name.equals("java") || name.equals("com")
        || name.equals("androidx") || name.equals("javax")) {
      return packageTable(name);
    }
    char first = name.charAt(0);
    if (first < 'A' || first > 'Z') {
      return LuaValue.NIL;
    }
    for (int i = packages.size() - 1; i >= 0; i--) {
      Class<?> type = findClass(packages.get(i) + name);
      if (type != null) {
        LuaValue value = new JavaClass(this, type);
        globals.rawset(name, value);
        return value;
      }
    }
    return LuaValue.NIL;
  }

  private LuaValue packageTable(String prefix) {
    LuaTable table = new LuaTable();
    LuaTable metatable = new LuaTable();
    metatable.set("__index", function(args -> {
      String name = prefix + "." + args.arg(2).tojstring();
      Class<?> type = findClass(name);
      LuaValue value = type == null ? packageTable(name) : new JavaClass(this, type);
      table.rawset(args.arg(2), value);
      return value;
    }));
    table.setmetatable(metatable);
    return table;
  }

  private InputStream openResource(String name) {
    if (directory == null) {
      return null;
    }
    File file = new File(name).isAbsolute() ? new File(name) : new File(directory, name);
    try {
      return file.isFile() ? new java.io.BufferedInputStream(new FileInputStream(file)) : null;
    } catch (IOException e) {
      return null;
    }
  }
}
