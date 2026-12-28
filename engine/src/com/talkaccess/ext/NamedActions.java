/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.HashMap;
import java.util.Map;

/**
 * The actions that commands and extensions call by name. The names are the ones of Jieshuo, so
 * that existing commands work. Arabic names work too.
 */
final class NamedActions {

  private static final Map<String, String> READER = new HashMap<>();
  private static final Map<String, Integer> SYSTEM = new HashMap<>();
  private static final Map<String, Integer> MEDIA = new HashMap<>();

  private static void reader(String action, String... names) {
    for (String name : names) {
      READER.put(name, action);
    }
  }

  private static void system(int action, String... names) {
    for (String name : names) {
      SYSTEM.put(name, action);
    }
  }

  private static void media(int key, String... names) {
    for (String name : names) {
      MEDIA.put(name, key);
    }
  }

  static {
    reader("BACK", "返回", "رجوع", "ارجع");
    reader("HOME", "主屏幕", "الرئيسية");
    reader("RECENTS", "最近任务", "التطبيقات الأخيرة");
    reader("NOTIFICATIONS", "通知栏", "打开通知栏", "الإشعارات");
    reader("QUICK_SETTINGS", "控制中心", "الإعدادات السريعة");
    reader("NEXT", "下个控件", "下个焦点", "التالي");
    reader("PREVIOUS", "上个控件", "上个焦点", "السابق");
    reader("PAGE_NEXT", "向下翻页", "向下滚动", "上滑翻页", "تمرير لتحت");
    reader("PAGE_PREVIOUS", "向上翻页", "向上滚动", "下滑翻页", "تمرير لفوق");
    reader("PAGE_NEXT", "左滑翻页");
    reader("PAGE_PREVIOUS", "右滑翻页");
    reader(
        "READ_ALL", "全文朗读", "全屏朗读", "自动浏览", "自动朗读", "قراءة الكل", "اقرأ الشاشة", "اقرأ الكل");
    reader("READ", "全文浏览", "逐字朗读");
    reader("FIRST", "开头", "البداية");
    reader("LAST", "结尾", "النهاية");
    reader("", "下个窗口");
    reader("", "上个窗口");
    reader("ROTOR_SETTING", "下个导航类型");
    reader("ROTOR_SETTING_BACK", "上个导航类型");
    reader("ROTOR_NEXT", "下个导航项目", "增加进度");
    reader("ROTOR_PREVIOUS", "上个导航项目", "减少进度");
    reader("", "黑屏模式", "退出黑屏", "ستارة الشاشة");
    reader("", "选择模式");
    reader("", "全文选取", "تحديد الكل");
    reader("", "粘贴", "لصق");
    reader("", "加快语速");
    reader("", "减慢语速");
    reader("", "增大读屏音量");
    reader("", "减小读屏音量");
    reader(
        "SILENT", "暂停语音反馈", "暂停主语音合成", "كتم النطق");
    reader("", "语音输入");
    reader("", "播放暂停", "播放控制", "تشغيل أو إيقاف");
    reader("MENU", "主菜单", "导航", "选择导航类型");
    reader("", "操作菜单", "操作");
    reader("", "拆分编辑", "长文本编辑");
    reader("", "手势说明", "手势帮助");
    reader("ITEMS", "搜索");
    reader("", "逐字解释");
    reader("", "逐字浏览");
    reader("", "暂停触摸浏览", "防误触模式");
    reader("COPY", "复制", "نسخ");
    reader("APPEND", "追加复制");
    reader("CLIPBOARD", "剪切板", "الحافظة");
    reader("CLIPBOARD", "收藏夹", "المفضلة");
    reader("ITEMS", "列表浏览", "快速浏览", "节点浏览");
    reader("", "拆分浏览");
    reader("MENU", "快捷菜单", "高级菜单", "功能", "القائمة");
    reader("EXTENSIONS", "插件", "扩展插件", "扩展工具", "工具", "الإضافات");
    reader("EXTENSIONS", "指令", "الأوامر");
    reader("ASSISTANT", "语音助手", "المساعد الصوتي");
    reader("", "文字识别", "自动OCR识别", "التعرف على الشاشة");
    reader("", "焦点识别", "图片识别", "图标识别");
    reader("TRANSLATE", "翻译", "自动翻译", "ترجمة", "ترجم");
    reader("", "长复制", "阅读模式");
    reader("", "通知盒子", "对话记录", "自动朗读消息记录");
    reader("", "验证码", "识别验证码", "验证码识别", "رمز التحقق");
    reader("TIME", "时间电量", "现在时间", "电量", "电池电量", "网络信息", "الحالة", "الوقت", "كم الساعة", "الساعة كم", "البطارية", "كم البطارية");
    reader("", "当前位置", "我在哪里", "وين أنا", "أين أنا");
    reader("", "计时", "计时器", "开始计时", "المؤقت");
    reader("", "程序", "التطبيقات");
    reader("", "编辑词典");

    system(8, "锁屏", "关屏", "关闭屏幕", "قفل الشاشة"); // GLOBAL_ACTION_LOCK_SCREEN
    system(9, "截屏", "لقطة شاشة"); // GLOBAL_ACTION_TAKE_SCREENSHOT
    system(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG, "关机菜单");
    system(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN, "分屏");

    media(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "上一曲", "المقطع السابق");
    media(KeyEvent.KEYCODE_MEDIA_NEXT, "下一曲", "المقطع التالي");
    media(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, "快进", "تقديم");
    media(KeyEvent.KEYCODE_MEDIA_REWIND, "快退", "ترجيع");
  }

  private final ReaderHost host;
  private final Touches touches;

  NamedActions(ReaderHost host, Touches touches) {
    this.host = host;
    this.touches = touches;
  }

  /** Runs the action. Returns null when there is no action with this name. */
  Boolean run(String name, String argument, AccessibilityNodeInfo node) {
    AccessibilityService service = host.service();
    if (READER.containsKey(name)) {
      host.perform(READER.get(name));
      return true;
    }
    if (SYSTEM.containsKey(name)) {
      int action = SYSTEM.get(name);
      return (action < 8 || Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
          && service.performGlobalAction(action);
    }
    AudioManager audio = (AudioManager) service.getSystemService(Context.AUDIO_SERVICE);
    if (MEDIA.containsKey(name)) {
      long now = SystemClock.uptimeMillis();
      int key = MEDIA.get(name);
      audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0));
      audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0));
      return true;
    }
    switch (name) {
      case "无操作":
      case "延时":
      case "انتظار":
        return true;
      case "朗读":
      case "输出":
      case "انطق":
        host.speak(argument, false);
        return true;
      case "输入":
      case "اكتب":
        return type(argument);
      case "清空":
      case "امسح":
        return type("");
      case "点击":
      case "اضغط":
        return node != null
            && (NodeFinder.click(node, AccessibilityNodeInfo.ACTION_CLICK) || touches.tap(node));
      case "模拟点击":
        return touches.tap(node);
      case "长按":
      case "模拟长按":
      case "点击按住":
      case "ضغطة طويلة":
        return node != null
            && (NodeFinder.click(node, AccessibilityNodeInfo.ACTION_LONG_CLICK)
                || touches.press(node, 800));
      case "模拟双击":
        if (!touches.tap(node)) {
          return false;
        }
        new android.os.Handler(android.os.Looper.getMainLooper())
            .postDelayed(() -> touches.tap(node), 120);
        return true;
      case "模拟上滑":
        return swipe(0.5, 0.75, 0.5, 0.25);
      case "模拟下滑":
        return swipe(0.5, 0.25, 0.5, 0.75);
      case "模拟左滑":
        return swipe(0.8, 0.5, 0.2, 0.5);
      case "模拟右滑":
        return swipe(0.2, 0.5, 0.8, 0.5);
      case "增大音量":
      case "رفع الصوت":
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0);
        return true;
      case "减小音量":
      case "خفض الصوت":
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0);
        return true;
      case "下个字符":
        return move(node, AccessibilityNodeInfo.MOVEMENT_GRANULARITY_CHARACTER, true);
      case "上个字符":
        return move(node, AccessibilityNodeInfo.MOVEMENT_GRANULARITY_CHARACTER, false);
      case "下个字词":
        return move(node, AccessibilityNodeInfo.MOVEMENT_GRANULARITY_WORD, true);
      case "上个字词":
        return move(node, AccessibilityNodeInfo.MOVEMENT_GRANULARITY_WORD, false);
      case "下个段落":
        return move(node, AccessibilityNodeInfo.MOVEMENT_GRANULARITY_PARAGRAPH, true);
      case "上个段落":
        return move(node, AccessibilityNodeInfo.MOVEMENT_GRANULARITY_PARAGRAPH, false);
      default:
        return null;
    }
  }

  /** The action with this name after both are simplified, or null. */
  String spokenName(String text) {
    for (Map<String, ?> names : java.util.Arrays.<Map<String, ?>>asList(READER, SYSTEM, MEDIA)) {
      for (String name : names.keySet()) {
        if (Apps.normalize(name).equals(text)) {
          return name;
        }
      }
    }
    for (String name : new String[] {"رفع الصوت", "خفض الصوت", "اضغط", "ضغطة طويلة", "امسح"}) {
      if (Apps.normalize(name).equals(text)) {
        return name;
      }
    }
    return null;
  }

  /** Replaces the text of the text box in use, or of the only one on the screen. */
  boolean type(String text) {
    AccessibilityNodeInfo editor = editor();
    if (editor == null) {
      return false;
    }
    android.os.Bundle arguments = new android.os.Bundle();
    arguments.putCharSequence(
        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
    return editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments);
  }

  AccessibilityNodeInfo editor() {
    AccessibilityNodeInfo node = host.service().findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
    if (node != null && node.isEditable()) {
      return node;
    }
    for (AccessibilityNodeInfo item : NodeFinder.tree(NodeFinder.activeRoot(host.service()))) {
      if (item.isEditable()) {
        return item;
      }
    }
    return null;
  }

  static boolean move(AccessibilityNodeInfo node, int granularity, boolean forward) {
    if (node == null) {
      return false;
    }
    android.os.Bundle arguments = new android.os.Bundle();
    arguments.putInt(
        AccessibilityNodeInfo.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT, granularity);
    return node.performAction(
        forward
            ? AccessibilityNodeInfo.ACTION_NEXT_AT_MOVEMENT_GRANULARITY
            : AccessibilityNodeInfo.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY,
        arguments);
  }

  private boolean swipe(double x1, double y1, double x2, double y2) {
    float[] at = touches.toPixels(x1, y1, x2, y2);
    return touches.swipe(at[0], at[1], at[2], at[3], 300);
  }
}
