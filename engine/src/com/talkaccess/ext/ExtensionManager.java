/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import com.talkaccess.reader.R;
import com.talkaccess.ext.lua.LuaRuntime;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

/** Runs extensions and commands for the reader. */
public final class ExtensionManager {

  private static final String TAG = "TalkAccessExt";
  private static final int MAX_ALIVE = 12;

  private static ExtensionManager instance;

  /** The manager of the running reader, or null when the reader is off. */
  public static ExtensionManager get() {
    return instance;
  }

  private final ReaderHost host;
  private final ExtensionStore store;
  private final Apps apps;
  private final Touches touches;
  private final NamedActions actions;
  private final ClickEngine clicks;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Map<String, LuaRuntime> alive = new LinkedHashMap<>();
  private int depth = 0;

  public ExtensionManager(ReaderHost host) {
    this.host = host;
    this.store = new ExtensionStore(host.service());
    this.apps = new Apps(host.service());
    this.touches = new Touches(host.service());
    this.actions = new NamedActions(host, touches);
    this.clicks = new ClickEngine(host, actions, touches, apps);
    instance = this;
  }

  public ReaderHost host() {
    return host;
  }

  public ExtensionStore store() {
    return store;
  }

  public Apps apps() {
    return apps;
  }

  Touches touches() {
    return touches;
  }

  NamedActions actions() {
    return actions;
  }

  ClickEngine clicks() {
    return clicks;
  }

  /** Types into the text box in use. Returns false when there is none. */
  public boolean type(String text) {
    return actions.type(text);
  }

  /** Runs a named action that was said aloud, in simplified spelling. */
  public boolean runSpoken(String text, AccessibilityNodeInfo focus) {
    String name = actions.spokenName(text);
    return name != null && Boolean.TRUE.equals(actions.run(name, "", focus));
  }

  public boolean tap(float x, float y) {
    return touches.tap(x, y);
  }

  static SharedPreferences preferences(Context context) {
    return context.getSharedPreferences("extensions", Context.MODE_PRIVATE);
  }

  // ---------------------------------------------------------------- shortcuts

  /** Keeps the gestures of an extension that got another name. Null when it was deleted. */
  public static void renamed(
      Context context, ExtensionStore.Kind kind, String name, String newName) {
    com.talkaccess.reader.Extensions.renamed(
        context, kind.name() + "/" + name, newName == null ? null : kind.name() + "/" + newName);
  }

  /** Runs "PLUGIN/name", as a gesture keeps it. */
  public boolean runValue(String value, AccessibilityNodeInfo focus) {
    int slash = value.indexOf('/');
    try {
      return run(
          ExtensionStore.Kind.valueOf(value.substring(0, Math.max(0, slash))),
          value.substring(slash + 1),
          focus);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  // ---------------------------------------------------------------- running

  public boolean run(ExtensionStore.Kind kind, String name, AccessibilityNodeInfo focus) {
    if (!store.exists(kind, name)) {
      host.speak(host.service().getString(R.string.ta_ext_missing, name), false);
      return false;
    }
    store.used(kind, name);
    try {
      if (kind != ExtensionStore.Kind.COMMAND
          && ExtensionStore.isLocked(new File(store.file(kind, name), ExtensionStore.MAIN))) {
        host.speak(host.service().getString(R.string.ta_ext_locked, name), false);
        return false;
      }
    } catch (IOException e) {
      // Running it tells more.
    }
    switch (kind) {
      case PLUGIN:
        runPlugin(name, focus);
        return true;
      case TOOL:
        com.talkaccess.ext.compat.LuaActivity.open(
            host.service(), store.file(kind, name), new String[0]);
        return true;
      case VOICE:
        // These answer sentences. Their own name is the only sentence known here.
        return runVoice(name, name, focus);
      default:
        return runCommand(name);
    }
  }

  /** Looks for a command, then an extension, then a tool. */
  public boolean runByName(String name, AccessibilityNodeInfo focus) {
    if (depth > 5) {
      return false;
    }
    for (ExtensionStore.Kind kind :
        new ExtensionStore.Kind[] {
          ExtensionStore.Kind.COMMAND, ExtensionStore.Kind.PLUGIN, ExtensionStore.Kind.TOOL
        }) {
      if (store.exists(kind, name)) {
        depth++;
        try {
          return run(kind, name, focus);
        } finally {
          depth--;
        }
      }
    }
    return false;
  }

  private void runPlugin(String name, AccessibilityNodeInfo focus) {
    File directory = store.file(ExtensionStore.Kind.PLUGIN, name);
    LuaRuntime old = alive.remove(name);
    if (old != null) {
      old.close();
    }
    if (alive.size() >= MAX_ALIVE) {
      String first = alive.keySet().iterator().next();
      alive.remove(first).close();
    }
    LuaRuntime runtime = new LuaRuntime(new ScriptHost(host.service(), name, handler), directory);
    alive.put(name, runtime);
    ScriptService service = new ScriptService(this, runtime, directory);
    runtime.set("service", service);
    runtime.set("this", service);
    runtime.set("node", focus);
    LayoutLoader.install(runtime, service);
    runtime.runFile(
        new File(directory, ExtensionStore.MAIN),
        focus == null ? LuaValue.NONE : runtime.bridge().toLua(focus));
  }

  /** Offers a sentence to the projects for sentences. Returns true when one of them took it. */
  public boolean runVoice(String sentence, AccessibilityNodeInfo focus) {
    for (String name : names(ExtensionStore.Kind.VOICE)) {
      if (runVoice(name, sentence, focus)) {
        return true;
      }
    }
    return false;
  }

  private boolean runVoice(String name, String sentence, AccessibilityNodeInfo focus) {
    File directory = store.file(ExtensionStore.Kind.VOICE, name);
    LuaRuntime runtime = new LuaRuntime(new ScriptHost(host.service(), name, handler), directory);
    ScriptService service = new ScriptService(this, runtime, directory);
    runtime.set("service", service);
    runtime.set("this", service);
    runtime.set("node", focus);
    runtime.set("cmd", sentence);
    LayoutLoader.install(runtime, service);
    Varargs result = runtime.runFile(new File(directory, ExtensionStore.MAIN), LuaValue.NONE);
    // Only true takes the sentence. The text "true" does not, as in Jieshuo.
    boolean taken = result != null && result.arg1().isboolean() && result.arg1().toboolean();
    if (!taken) {
      runtime.close();
      return false;
    }
    LuaRuntime old = alive.put("voice/" + name, runtime);
    if (old != null) {
      old.close();
    }
    return true;
  }

  private boolean runCommand(String name) {
    try {
      return runSteps(ClickEngine.parseCommand(store.readCommand(name)), name);
    } catch (IOException e) {
      host.speak(host.service().getString(R.string.ta_ext_failed, name), false);
      return false;
    }
  }

  private boolean runSteps(LuaTable steps, String name) {
    clicks.run(
        steps,
        null,
        (success, step, index) -> {
          if (!success) {
            host.speak(
                step == null
                    ? host.service().getString(R.string.ta_command_nothing, name)
                    : host.service().getString(R.string.ta_command_stopped, step),
                false);
          }
        });
    return true;
  }

  public void stopAll() {
    clicks.cancelAll();
    for (LuaRuntime runtime : alive.values()) {
      runtime.close();
    }
    alive.clear();
  }

  public void shutdown() {
    stopAll();
    if (instance == this) {
      instance = null;
    }
  }

  public static boolean isUnlocked(Context context) {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) {
      return true;
    }
    UserManager users = (UserManager) context.getSystemService(Context.USER_SERVICE);
    return users != null && users.isUserUnlocked();
  }

  /** Connects an extension with the app. */
  public static final class ScriptHost implements LuaRuntime.Host {

    private final Context context;
    private final String name;
    private final Handler handler;

    public ScriptHost(Context context, String name, Handler handler) {
      this.context = context;
      this.name = name;
      this.handler = handler;
    }

    @Override
    public boolean isMainThread() {
      return Looper.myLooper() == Looper.getMainLooper();
    }

    @Override
    public void runOnMain(Runnable task, long delayMs) {
      handler.postDelayed(task, delayMs);
    }

    @Override
    public void print(String text) {
      Log.i(TAG, name + ": " + text);
      say(text);
    }

    @Override
    public void onError(String message) {
      Log.w(TAG, name + ": " + message);
      LastError.set(name, message);
      String first = String.valueOf(message).split("\n")[0];
      say(context.getString(R.string.ta_ext_error, name, first));
    }

    @Override
    public void onMissing(String part, String message) {
      Log.w(TAG, name + ": " + message + ": " + part);
      LastError.set(name, message + "\n" + part);
      say(context.getString(
          R.string.ta_ext_error, name, context.getString(R.string.ext_missing_part, part)));
    }

    private void say(String text) {
      ExtensionManager manager = ExtensionManager.get();
      if (manager != null) {
        handler.post(() -> manager.host().speak(text, false));
      } else {
        handler.post(
            () ->
                android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG)
                    .show());
      }
    }

    @Override
    public String translateClass(String className) {
      if (className.startsWith("com.androlua.")) {
        return "com.talkaccess.ext.compat." + className.substring("com.androlua.".length());
      }
      switch (className) {
        case "com.nirenr.talkman.TalkManAccessibilityService":
          return ScriptService.class.getName();
        case "com.nirenr.talkman.ai.OcrResult":
        case "com.nirenr.talkman.ai.OcrResult$OCRListener":
          return className.replace("com.nirenr.talkman.ai", "com.talkaccess.ext.compat");
        case "com.nirenr.screencapture.ScreenCaptureListener":
          return "com.talkaccess.ext.compat.ScreenCaptureListener";
        case "com.luajava.LuaTable":
        case "com.luajava.LuaFunction":
          return className.replace("com.luajava", "org.luaj.vm2");
        default:
          return className;
      }
    }
  }

  /** The last error of an extension, so that the user can send it to its author. */
  public static final class LastError {
    private static String text;

    static void set(String name, String message) {
      text = name + "\n" + message;
    }

    public static String get() {
      return text;
    }
  }

  public List<String> names(ExtensionStore.Kind kind) {
    return store.list(kind);
  }
}
