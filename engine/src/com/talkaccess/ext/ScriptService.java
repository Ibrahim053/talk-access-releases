/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.ContextThemeWrapper;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;
import com.talkaccess.ext.compat.LuaDialog;
import com.talkaccess.ext.compat.OcrResult;
import com.talkaccess.ext.lua.LuaRuntime;
import com.talkaccess.ext.lua.LuaTask;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/**
 * The "service" object of extensions. The method names follow the public documentation of the
 * extension format. Everything here is our own code.
 */
@SuppressWarnings("unused") // Called by name from Lua.
public final class ScriptService extends ContextThemeWrapper {

  private final ExtensionManager manager;
  private final ReaderHost host;
  private final AccessibilityService service;
  private final LuaRuntime runtime;
  private final File directory;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private String lastSpoken = "";

  public ScriptService(ExtensionManager manager, LuaRuntime runtime, File directory) {
    super(manager.host().service(), android.R.style.Theme_DeviceDefault_Light);
    this.manager = manager;
    this.host = manager.host();
    this.service = host.service();
    this.runtime = runtime;
    this.directory = directory;
  }

  public LuaRuntime runtime() {
    return runtime;
  }

  // ---------------------------------------------------------------- speech

  public boolean speak(CharSequence text) {
    return say(text, true);
  }

  public boolean asyncSpeak(CharSequence text) {
    return say(text, true);
  }

  public boolean rawSpeak(CharSequence text) {
    return say(text, true);
  }

  public boolean appendSpeak(CharSequence text) {
    return say(text, false);
  }

  public boolean splitSpeak(CharSequence text) {
    return say(text, false);
  }

  public boolean speak(CharSequence text, boolean append) {
    return say(text, !append);
  }

  public void postSpeak(long delay, CharSequence text) {
    handler.postDelayed(() -> say(text, true), delay);
  }

  private boolean say(CharSequence text, boolean interrupt) {
    if (text == null || text.length() == 0) {
      return false;
    }
    lastSpoken = text.toString();
    host.speak(lastSpoken, interrupt);
    return true;
  }

  public void stop() {
    host.stopSpeech();
  }

  public boolean isSpeaking() {
    return host.isSpeaking();
  }

  public boolean isSpeaking2() {
    return host.isSpeaking();
  }

  public boolean isSpeeching() {
    return host.isSpeaking();
  }

  public String getLastSpeakText() {
    return lastSpoken;
  }

  public void showToast(CharSequence text) {
    Toast.makeText(service, text, Toast.LENGTH_SHORT).show();
  }

  public void beep() {
    vibrate(40);
  }

  public void play(String path) {
    try {
      android.media.MediaPlayer player = new android.media.MediaPlayer();
      player.setAudioAttributes(
          new android.media.AudioAttributes.Builder()
              .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
              .build());
      player.setDataSource(resolve(path).getPath());
      player.setOnCompletionListener(android.media.MediaPlayer::release);
      player.prepare();
      player.start();
      runtime.onClose(player::release);
    } catch (java.io.IOException e) {
      throw new LuaError("cannot play " + path);
    }
  }

  public void vibrate(long duration) {
    Vibrator vibrator = (Vibrator) service.getSystemService(VIBRATOR_SERVICE);
    if (vibrator != null) {
      long length = Math.max(1, Math.min(duration, 5000));
      if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        vibrator.vibrate(
            VibrationEffect.createOneShot(length, VibrationEffect.DEFAULT_AMPLITUDE));
      } else {
        vibrator.vibrate(length);
      }
    }
  }

  // ---------------------------------------------------------------- items of the screen

  public AccessibilityNodeInfo getFocusView() {
    AccessibilityNodeInfo node = host.focus();
    return node == null ? getRootInActiveWindow() : node;
  }

  public AccessibilityNodeInfo findFocusView() {
    return getFocusView();
  }

  public AccessibilityNodeInfo findFocusView(AccessibilityNodeInfo other) {
    AccessibilityNodeInfo node = host.focus();
    return node == null ? other : node;
  }

  public AccessibilityNodeInfo findFocus(int type) {
    return service.findFocus(type);
  }

  public AccessibilityNodeInfo getRootInActiveWindow() {
    return NodeFinder.activeRoot(service);
  }

  public AccessibilityNodeInfo getRootInActiveWindow(AccessibilityNodeInfo node) {
    AccessibilityNodeInfo root = getRootInActiveWindow();
    return root != null || node == null ? root : getRootNode(node);
  }

  public AccessibilityNodeInfo getRootNodeInfo() {
    return getRootInActiveWindow();
  }

  public AccessibilityNodeInfo getRootNode() {
    return getRootInActiveWindow();
  }

  public AccessibilityNodeInfo getRootNode(AccessibilityNodeInfo node) {
    AccessibilityNodeInfo root = node;
    for (int i = 0; root != null && i < 80; i++) {
      AccessibilityNodeInfo parent = root.getParent();
      if (parent == null) {
        return root;
      }
      root = parent;
    }
    return root;
  }

  public ArrayList<AccessibilityNodeInfo> getNodeTree() {
    return new ArrayList<>(NodeFinder.tree(getRootInActiveWindow()));
  }

  public List<AccessibilityWindowInfo> getWindows() {
    return service.getWindows();
  }

  public String getText(AccessibilityNodeInfo node) {
    return node == null ? "" : host.textOf(node);
  }

  public String getNodeInfoText(AccessibilityNodeInfo node) {
    return getText(node);
  }

  public String getRawNodeInfoText(AccessibilityNodeInfo node) {
    if (node == null) {
      return null;
    }
    CharSequence text = node.isEditable() ? node.getText() : node.getContentDescription();
    if (text == null || text.length() == 0) {
      text = node.isEditable() ? node.getContentDescription() : node.getText();
    }
    return text == null ? null : text.toString();
  }

  public String getRawNodeInfoText3(AccessibilityNodeInfo node) {
    String text = getRawNodeInfoText(node);
    return text == null ? "" : text;
  }

  public String getNodeInfoLabel(AccessibilityNodeInfo node) {
    String id = node == null ? null : node.getViewIdResourceName();
    return id == null ? "" : id.substring(id.lastIndexOf('/') + 1).replace('_', ' ');
  }

  public ArrayList<String> getAllTextList() {
    ArrayList<String> texts = new ArrayList<>();
    for (AccessibilityNodeInfo node : host.items()) {
      texts.add(host.textOf(node));
    }
    return texts;
  }

  public ArrayList<String> getAllTextList(AccessibilityNodeInfo node) {
    return textsOf(node);
  }

  public ArrayList<String> getAllTextSplitList(AccessibilityNodeInfo node) {
    return textsOf(node);
  }

  private static ArrayList<String> textsOf(AccessibilityNodeInfo root) {
    ArrayList<String> texts = new ArrayList<>();
    for (AccessibilityNodeInfo node : NodeFinder.tree(root)) {
      CharSequence text = node.isPassword() ? null : node.getText();
      text = text == null || text.length() == 0 ? node.getContentDescription() : text;
      if (text != null && text.length() > 0) {
        texts.add(text.toString());
      }
    }
    return texts;
  }

  public String getAllText() {
    return getAllText(0);
  }

  public String getAllText(int minimum) {
    return join(getAllTextList(), minimum, "，\n");
  }

  public ArrayList<String> getWebAllTextList() {
    return getAllTextList();
  }

  public String getWebAllText(int minimum) {
    return join(getAllTextList(), minimum, "\n");
  }

  private static String join(List<String> texts, int minimum, String separator) {
    StringBuilder all = new StringBuilder();
    for (String text : texts) {
      if (text.length() > minimum) {
        all.append(text).append(separator);
      }
    }
    return all.toString();
  }

  public ArrayList<AccessibilityNodeInfo> findAccessibilityNodeInfoByText(String text) {
    return new ArrayList<>(NodeFinder.byText(getRootInActiveWindow(), text));
  }

  public ArrayList<AccessibilityNodeInfo> findAccessibilityNodeInfoByText(
      AccessibilityNodeInfo root, String text) {
    return new ArrayList<>(NodeFinder.byText(root, text));
  }

  public AccessibilityNodeInfo findAccessibilityNodeInfoByText(String text, int index) {
    return item(NodeFinder.byText(getRootInActiveWindow(), text), index);
  }

  public ArrayList<AccessibilityNodeInfo> findAccessibilityNodeInfosByText(String text) {
    return findAccessibilityNodeInfoByText(text);
  }

  public ArrayList<AccessibilityNodeInfo> findAccessibilityNodeInfoById(String id) {
    return new ArrayList<>(NodeFinder.byId(getRootInActiveWindow(), id));
  }

  public ArrayList<AccessibilityNodeInfo> findAccessibilityNodeInfosByViewId(String id) {
    return findAccessibilityNodeInfoById(id);
  }

  public AccessibilityNodeInfo findAccessibilityNodeInfo(String selector) {
    return manager.clicks().node(selector, runtime);
  }

  private static AccessibilityNodeInfo item(List<AccessibilityNodeInfo> nodes, int index) {
    int at = index < 0 ? nodes.size() + index : index;
    return at >= 0 && at < nodes.size() ? nodes.get(at) : null;
  }

  public boolean check(String state) {
    return NodeFinder.check(state, host.focus());
  }

  public boolean check(String state, AccessibilityNodeInfo node) {
    return NodeFinder.check(state, node);
  }

  public boolean isListView(AccessibilityNodeInfo node) {
    return NodeFinder.check("列表", node);
  }

  public boolean isScrollView(AccessibilityNodeInfo node) {
    return NodeFinder.check("可滚动", node);
  }

  public boolean isSeekBar(AccessibilityNodeInfo node) {
    return NodeFinder.check("进度条", node);
  }

  public boolean isWebView(AccessibilityNodeInfo node) {
    return NodeFinder.check("网页", node);
  }

  // ---------------------------------------------------------------- touch and movement

  public boolean setFocusView(AccessibilityNodeInfo node) {
    return node != null && node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
  }

  public boolean toFocus(AccessibilityNodeInfo node) {
    return setFocusView(node);
  }

  public boolean click(AccessibilityNodeInfo node) {
    setFocusView(node);
    return manager.touches().tap(node)
        || NodeFinder.click(node, AccessibilityNodeInfo.ACTION_CLICK);
  }

  public boolean toClick(AccessibilityNodeInfo node) {
    setFocusView(node);
    return NodeFinder.click(node, AccessibilityNodeInfo.ACTION_CLICK);
  }

  public boolean click2(AccessibilityNodeInfo node) {
    return toClick(node);
  }

  public boolean toClick6(AccessibilityNodeInfo node) {
    return toClick(node) || manager.touches().tap(node);
  }

  public boolean tap(AccessibilityNodeInfo node) {
    return manager.touches().tap(node);
  }

  public boolean longClick(AccessibilityNodeInfo node) {
    return manager.touches().press(node, 800);
  }

  public boolean longClick(double x, double y) {
    float[] at = manager.touches().toPixels(x, y);
    return manager.touches().press(at[0], at[1], 800);
  }

  public boolean toLongClick(AccessibilityNodeInfo node) {
    return NodeFinder.click(node, AccessibilityNodeInfo.ACTION_LONG_CLICK) || longClick(node);
  }

  public boolean click(int x, int y) {
    return manager.touches().tap(x, y);
  }

  public boolean click(double x, double y) {
    float[] at = manager.touches().toPixels(x, y);
    return manager.touches().tap(at[0], at[1]);
  }

  public boolean press(int x, int y, long duration) {
    return manager.touches().press(x, y, duration);
  }

  public boolean press(double x, double y, long duration) {
    float[] at = manager.touches().toPixels(x, y);
    return manager.touches().press(at[0], at[1], duration);
  }

  public boolean press(AccessibilityNodeInfo node, long duration) {
    return manager.touches().press(node, duration);
  }

  public boolean swipe(double x1, double y1, double x2, double y2, long duration) {
    float[] at = manager.touches().toPixels(x1, y1, x2, y2);
    return manager.touches().swipe(at[0], at[1], at[2], at[3], duration);
  }

  public boolean swipe2(double x1, double y1, double x2, double y2, long duration) {
    return swipe(x1, y1, x2, y2, duration);
  }

  public boolean click(LuaTable steps) {
    return click(steps, null);
  }

  /** The callback gets: success, the table, the last step and its number. */
  public boolean click(LuaTable steps, LuaFunction callback) {
    return manager.clicks().run(
        steps,
        runtime,
        (success, step, index) -> {
          if (callback != null) {
            runtime.callback(
                callback,
                LuaValue.varargsOf(
                    new LuaValue[] {
                      LuaValue.valueOf(success),
                      steps,
                      step == null ? LuaValue.NIL : LuaValue.valueOf(step),
                      LuaValue.valueOf(index)
                    }),
                false);
          }
        });
  }

  public void postClick(long delay, LuaTable steps) {
    postClick(delay, steps, null);
  }

  public void postClick(long delay, LuaTable steps, LuaFunction callback) {
    handler.postDelayed(
        () -> {
          if (!runtime.isClosed()) {
            click(steps, callback);
          }
        },
        delay);
  }

  public void cancelAll() {
    manager.clicks().cancelAll();
  }

  public boolean scrollForward(AccessibilityNodeInfo node) {
    return scroll(node, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
  }

  public boolean scrollBackward(AccessibilityNodeInfo node) {
    return scroll(node, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
  }

  private static boolean scroll(AccessibilityNodeInfo node, int action) {
    AccessibilityNodeInfo target = node;
    while (target != null && !target.isScrollable()) {
      target = target.getParent();
    }
    return target != null && target.performAction(action);
  }

  private boolean named(String action) {
    return Boolean.TRUE.equals(manager.actions().run(action, "", host.focus()));
  }

  public boolean toNext() {
    return named("下个控件");
  }

  public boolean toPrevious() {
    return named("上个控件");
  }

  public boolean toNextChar() {
    return named("下个字符");
  }

  public boolean toPreviousChar() {
    return named("上个字符");
  }

  public boolean toNextWord() {
    return named("下个字词");
  }

  public boolean toPreviousWord() {
    return named("上个字词");
  }

  public boolean toNextLine() {
    return NamedActions.move(
        host.focus(), AccessibilityNodeInfo.MOVEMENT_GRANULARITY_LINE, true);
  }

  public boolean toPreviousLine() {
    return NamedActions.move(
        host.focus(), AccessibilityNodeInfo.MOVEMENT_GRANULARITY_LINE, false);
  }

  public boolean toNextParagraph() {
    return named("下个段落");
  }

  public boolean toPreviousParagraph() {
    return named("上个段落");
  }

  public boolean toNextPage() {
    return named("向下翻页");
  }

  public boolean toPreviousPage() {
    return named("向上翻页");
  }

  public boolean toStart() {
    return named("开头");
  }

  public boolean toEnd() {
    return named("结尾");
  }

  public boolean toBack() {
    return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
  }

  public boolean toHome() {
    return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
  }

  public boolean toRecents() {
    return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS);
  }

  public boolean toNotifications() {
    return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS);
  }

  public boolean performGlobalAction(int action) {
    return service.performGlobalAction(action);
  }

  public boolean dispatchGesture(
      Object gesture, Object callback, Handler callbackHandler) {
    // The classes are missing before Android 7, and then Lua could not look at this class at all.
    return android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N
        && service.dispatchGesture(
            (GestureDescription) gesture,
            (AccessibilityService.GestureResultCallback) callback,
            callbackHandler);
  }

  public AccessibilityServiceInfo getServiceInfo() {
    return service.getServiceInfo();
  }

  // ---------------------------------------------------------------- actions, commands, apps

  public boolean execute(String name) {
    return execute(name, host.focus());
  }

  public boolean execute(String name, AccessibilityNodeInfo node) {
    String action = name;
    String argument = "";
    int slash = name.indexOf('/');
    if (slash > 0) {
      action = name.substring(0, slash);
      argument = name.substring(slash + 1);
    }
    Boolean done = manager.actions().run(action, argument, node);
    return done == null ? manager.runByName(name, node) : done;
  }

  public void postExecute(long delay, String name, AccessibilityNodeInfo node) {
    handler.postDelayed(() -> execute(name, node), delay);
  }

  public void postExecute(long delay, String name) {
    handler.postDelayed(() -> execute(name), delay);
  }

  public boolean plugin(String name) {
    return plugin(name, host.focus());
  }

  public boolean plugin(String name, AccessibilityNodeInfo node) {
    return manager.run(ExtensionStore.Kind.PLUGIN, name, node);
  }

  public boolean tool(String name) {
    return manager.run(ExtensionStore.Kind.TOOL, name, null);
  }

  public boolean cmd(String name) {
    return doCmd(name);
  }

  public boolean doCmd(String name) {
    return manager.runByName(name, host.focus());
  }

  public boolean startApp(String name) {
    return manager.apps().open(name);
  }

  public boolean startApp2(String name) {
    return manager.apps().open(name);
  }

  public ArrayList<String> getAllAppList() {
    ArrayList<String> names = new ArrayList<>();
    for (Apps.App app : manager.apps().list()) {
      names.add(app.label);
    }
    return names;
  }

  public String getAppName() {
    return getAppName(getFocusView());
  }

  public String getAppName(AccessibilityNodeInfo node) {
    return node == null ? "" : manager.apps().label(getPackageName(node));
  }

  public String getAppName(String packageName) {
    return manager.apps().label(packageName);
  }

  public String getPackageName(AccessibilityNodeInfo node) {
    return node == null || node.getPackageName() == null ? "" : node.getPackageName().toString();
  }

  public void openUrl(String address) {
    Uri uri = Uri.parse(address);
    if (!"http".equals(uri.getScheme()) && !"https".equals(uri.getScheme())) {
      throw new LuaError("only web addresses can be opened");
    }
    startActivity(new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  @Override
  public void startActivity(Intent intent) {
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    service.startActivity(intent);
  }

  // ---------------------------------------------------------------- text

  public AccessibilityNodeInfo getEditText() {
    return manager.actions().editor();
  }

  public ArrayList<AccessibilityNodeInfo> getAllEditTextList() {
    return getAllEditTextList(getRootInActiveWindow());
  }

  public ArrayList<AccessibilityNodeInfo> getAllEditTextList(AccessibilityNodeInfo root) {
    ArrayList<AccessibilityNodeInfo> editors = new ArrayList<>();
    for (AccessibilityNodeInfo node : NodeFinder.tree(root)) {
      if (node.isEditable()) {
        editors.add(node);
      }
    }
    return editors;
  }

  public boolean setText(CharSequence text) {
    return manager.actions().type(text == null ? "" : text.toString());
  }

  public boolean setText(AccessibilityNodeInfo node, CharSequence text) {
    if (node == null || !node.isEditable()) {
      return false;
    }
    android.os.Bundle arguments = new android.os.Bundle();
    arguments.putCharSequence(
        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
    return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments);
  }

  public boolean clear(AccessibilityNodeInfo node) {
    return setText(node, "");
  }

  public boolean insert(AccessibilityNodeInfo node, CharSequence text) {
    if (node == null || !node.isEditable()) {
      return false;
    }
    CharSequence shown = node.getText();
    String current = shown == null
        || android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && node.isShowingHintText() ? "" : shown.toString();
    int at = node.getTextSelectionEnd();
    at = at < 0 || at > current.length() ? current.length() : at;
    if (!setText(node, current.substring(0, at) + text + current.substring(at))) {
      return false;
    }
    setSelection(node, at + text.length());
    return true;
  }

  public boolean insertText(AccessibilityNodeInfo node, CharSequence text) {
    return insert(node, text);
  }

  public boolean insert(CharSequence text) {
    return insert(getEditText(), text);
  }

  public boolean paste() {
    return paste(getEditText());
  }

  public boolean paste(AccessibilityNodeInfo node) {
    return node != null && node.performAction(AccessibilityNodeInfo.ACTION_PASTE);
  }

  public boolean paste(CharSequence text) {
    return paste(getEditText(), text);
  }

  public boolean paste(AccessibilityNodeInfo node, CharSequence text) {
    return copy(text) && paste(node);
  }

  public void setSelection(AccessibilityNodeInfo node, int at) {
    android.os.Bundle arguments = new android.os.Bundle();
    arguments.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, at);
    arguments.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, at);
    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, arguments);
  }

  public String getSelectionText() {
    AccessibilityNodeInfo node = host.focus();
    if (node == null || node.getText() == null) {
      return "";
    }
    int start = Math.min(node.getTextSelectionStart(), node.getTextSelectionEnd());
    int end = Math.max(node.getTextSelectionStart(), node.getTextSelectionEnd());
    return start < 0 || end > node.getText().length()
        ? "" : node.getText().subSequence(start, end).toString();
  }

  public int getSelectionStart() {
    AccessibilityNodeInfo node = host.focus();
    return node == null ? -1 : node.getTextSelectionStart();
  }

  public int getSelectionEnd() {
    AccessibilityNodeInfo node = host.focus();
    return node == null ? -1 : node.getTextSelectionEnd();
  }

  public boolean copy() {
    return copy(getText(host.focus()));
  }

  public boolean copy(CharSequence text) {
    return text != null && text.length() > 0 && host.copy(text.toString());
  }

  public boolean appendCopy() {
    return appendCopy(getText(host.focus()));
  }

  public boolean appendCopy(CharSequence text) {
    return text != null && text.length() > 0 && host.append(text.toString());
  }

  public ArrayList<String> getClipboardList() {
    return new ArrayList<>(host.clipboard());
  }

  public ArrayList<String> getFavoritesList() {
    return new ArrayList<>(host.favorites());
  }

  public boolean addFavorites(CharSequence text) {
    host.addFavorite(text.toString());
    return true;
  }

  // ---------------------------------------------------------------- state

  public boolean isEnabled() {
    return true;
  }

  public boolean isScreenOn() {
    PowerManager power = (PowerManager) service.getSystemService(POWER_SERVICE);
    return power != null && power.isInteractive();
  }

  public boolean isLandscape() {
    return service.getResources().getConfiguration().orientation
        == Configuration.ORIENTATION_LANDSCAPE;
  }

  public boolean isEditMode() {
    AccessibilityNodeInfo node = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
    return node != null && node.isEditable();
  }

  public int getWidth() {
    return manager.touches().size().widthPixels;
  }

  public int getHeight() {
    return manager.touches().size().heightPixels;
  }

  public int getDisplayWidth() {
    return getWidth();
  }

  public int getDisplayHeight() {
    return getHeight();
  }

  public Handler getHandler() {
    return handler;
  }

  // ---------------------------------------------------------------- files, settings, work

  public String getLuaDir() {
    return directory.getPath();
  }

  public String getLuaDir(String name) {
    return new File(directory, name).getPath();
  }

  public String getLuaPath() {
    return new File(directory, ExtensionStore.MAIN).getPath();
  }

  public String getLuaPath(String name) {
    return new File(directory, name).getPath();
  }

  public String getLuaExtDir() {
    File shared = service.getExternalFilesDir(null);
    return (shared == null ? service.getFilesDir() : shared).getPath();
  }

  public String getLuaExtDir(String name) {
    File folder = new File(getLuaExtDir(), name);
    folder.mkdirs();
    return folder.getPath();
  }

  public String getLuaExtPath(String name) {
    return new File(getLuaExtDir(), name).getPath();
  }

  private File resolve(String path) {
    return new File(path).isAbsolute() ? new File(path) : new File(directory, path);
  }

  public Object getSharedData(String key) {
    return SharedData.get(service, key, null);
  }

  public Object getSharedData(String key, Object other) {
    return SharedData.get(service, key, other);
  }

  public boolean setSharedData(String key, Object value) {
    return SharedData.set(service, key, value);
  }

  public LuaTask task(long delay, LuaFunction function) {
    return LuaTask.delayed(runtime, delay, function, LuaValue.NONE);
  }

  // ---------------------------------------------------------------- dialogs and recognition

  public LuaDialog createDialog() {
    return new LuaDialog(this);
  }

  public LuaDialog createDialog(CharSequence title, CharSequence message) {
    LuaDialog dialog = new LuaDialog(this);
    dialog.setTitle(title);
    dialog.setMessage(message);
    return dialog;
  }

  public LuaDialog createDialog(CharSequence title, String[] items) {
    LuaDialog dialog = new LuaDialog(this);
    dialog.setTitle(title);
    dialog.setItems(items);
    return dialog;
  }

  public LuaDialog createDialog(CharSequence title, List<?> items) {
    LuaDialog dialog = new LuaDialog(this);
    dialog.setTitle(title);
    dialog.setItems(items);
    return dialog;
  }

  public void ocrScreen(OcrResult.OCRListener listener) {
    host.recognize(null, text -> answer(text, listener));
  }

  public void ocr(AccessibilityNodeInfo node, OcrResult.OCRListener listener) {
    android.graphics.Rect area = new android.graphics.Rect();
    node.getBoundsInScreen(area);
    host.recognize(area, text -> answer(text, listener));
  }

  private static void answer(String text, OcrResult.OCRListener listener) {
    if (text == null) {
      listener.onError("recognition failed");
    } else {
      listener.onDone(new OcrResult(text));
    }
  }
}
