/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;
import com.talkaccess.ext.ExtensionManager;
import com.talkaccess.ext.ExtensionStore;
import com.talkaccess.ext.LayoutLoader;
import com.talkaccess.ext.ScriptService;
import com.talkaccess.ext.SharedData;
import com.talkaccess.ext.lua.LuaRuntime;
import com.talkaccess.ext.lua.LuaTask;
import java.io.File;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/** The screen of a tool. */
@SuppressWarnings("unused") // Called by name from Lua.
public class LuaActivity extends Activity {

  private static final String PATH = "path";
  private static final String ARGS = "args";
  private static final String DATA = "data";

  private LuaRuntime runtime;
  private File main;

  public static void open(Context context, File directory, String[] args) {
    File file =
        directory.isDirectory() ? new File(directory, ExtensionStore.MAIN) : directory;
    Intent intent =
        new Intent(context, LuaActivity.class).putExtra(PATH, file.getPath()).putExtra(ARGS, args);
    if (!(context instanceof Activity)) {
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
    context.startActivity(intent);
  }

  static LuaRuntime runtimeOf(Context context) {
    Context current = context;
    while (current instanceof ContextWrapper) {
      if (current instanceof LuaActivity) {
        return ((LuaActivity) current).runtime;
      } else if (current instanceof ScriptService) {
        return ((ScriptService) current).runtime();
      }
      current = ((ContextWrapper) current).getBaseContext();
    }
    return null;
  }

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    String path = getIntent().getStringExtra(PATH);
    main = new File(path == null ? "" : path);
    if (!main.isFile()) {
      finish();
      return;
    }
    File directory = main.getParentFile();
    setTitle(directory.getName());
    runtime =
        new LuaRuntime(
            new ExtensionManager.ScriptHost(
                this, directory.getName(), new Handler(Looper.getMainLooper())),
            directory);
    runtime.set("activity", this);
    runtime.set("this", this);
    ExtensionManager manager = ExtensionManager.get();
    if (manager != null) {
      runtime.set("service", new ScriptService(manager, runtime, directory));
    }
    LayoutLoader.install(runtime, this);
    String[] args = getIntent().getStringArrayExtra(ARGS);
    LuaValue[] values = new LuaValue[args == null ? 0 : args.length];
    for (int i = 0; i < values.length; i++) {
      values[i] = LuaValue.valueOf(args[i]);
    }
    if (runtime.runFile(main, LuaValue.varargsOf(values)) == null) {
      finish();
      return;
    }
    runtime.callGlobal("onCreate", state);
  }

  private LuaValue tell(String name, Object... values) {
    return runtime == null ? LuaValue.NIL : runtime.callGlobal(name, values);
  }

  @Override
  protected void onStart() {
    super.onStart();
    tell("onStart");
  }

  @Override
  protected void onResume() {
    super.onResume();
    tell("onResume");
  }

  @Override
  protected void onPause() {
    tell("onPause");
    super.onPause();
  }

  @Override
  protected void onStop() {
    tell("onStop");
    super.onStop();
  }

  @Override
  protected void onDestroy() {
    tell("onDestroy");
    if (runtime != null) {
      runtime.close();
    }
    super.onDestroy();
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    tell("onActivityResult", request, result, data);
    String[] values = data == null ? null : data.getStringArrayExtra(DATA);
    if (values != null) {
      tell("onResult", request, values);
    }
  }

  @Override
  public void onRequestPermissionsResult(int request, String[] names, int[] results) {
    super.onRequestPermissionsResult(request, names, results);
    tell("onRequestPermissionsResult", request, names, results);
  }

  @Override
  public boolean onKeyDown(int key, KeyEvent event) {
    return tell("onKeyDown", key, event).toboolean() || super.onKeyDown(key, event);
  }

  @Override
  public boolean onCreateOptionsMenu(Menu menu) {
    tell("onCreateOptionsMenu", menu);
    return super.onCreateOptionsMenu(menu);
  }

  @Override
  public boolean onOptionsItemSelected(MenuItem item) {
    return tell("onOptionsItemSelected", item).toboolean() || super.onOptionsItemSelected(item);
  }

  public void setContentView(LuaTable layout) {
    setContentView(layout, runtime.globals());
  }

  public void setContentView(LuaTable layout, LuaTable ids) {
    setContentView(LayoutLoader.load(runtime, this, layout, ids));
  }

  public View getDecorView() {
    return getWindow().getDecorView();
  }

  public int getWidth() {
    return getResources().getDisplayMetrics().widthPixels;
  }

  public int getHeight() {
    return getResources().getDisplayMetrics().heightPixels;
  }

  public String getLuaDir() {
    return main.getParent();
  }

  public String getLuaDir(String name) {
    return new File(main.getParentFile(), name).getPath();
  }

  public String getLuaPath() {
    return main.getPath();
  }

  public String getLuaPath(String name) {
    return new File(main.getParentFile(), name).getPath();
  }

  public String getLocalDir() {
    return getFilesDir().getPath();
  }

  public String getLuaExtDir() {
    File shared = getExternalFilesDir(null);
    return (shared == null ? getFilesDir() : shared).getPath();
  }

  public String getLuaExtDir(String name) {
    File folder = new File(getLuaExtDir(), name);
    folder.mkdirs();
    return folder.getPath();
  }

  public Object getSharedData(String key) {
    return SharedData.get(this, key, null);
  }

  public Object getSharedData(String key, Object other) {
    return SharedData.get(this, key, other);
  }

  public boolean setSharedData(String key, Object value) {
    return SharedData.set(this, key, value);
  }

  public void newActivity(String name) {
    newActivity(name, new String[0]);
  }

  public void newActivity(String name, String[] args) {
    File file = new File(name).isAbsolute() ? new File(name) : new File(main.getParentFile(), name);
    if (!file.exists()) {
      file = new File(file.getPath() + ".lua");
    }
    open(this, file, args);
  }

  /** Closes this screen and gives values to the one before it. */
  public void result(String[] values) {
    setResult(RESULT_OK, new Intent().putExtra(DATA, values));
    finish();
  }

  public LuaTask task(long delay, LuaFunction function) {
    return LuaTask.delayed(runtime, delay, function, LuaValue.NONE);
  }

  public void showToast(CharSequence text) {
    Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
  }
}
