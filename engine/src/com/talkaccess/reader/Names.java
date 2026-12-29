/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.os.Build;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Finds a name for items to which their app gave none. Developers name a view for themselves, such
 * as btn_send, and a word that is known for sure says what the item does.
 */
final class Names {

  private static final int MOST = 300;

  /** Words of the views, then English, then Arabic. */
  private static final String[] WORDS = {
    "send=Send=إرسال", "back=Back=رجوع", "up=Up=لأعلى", "close=Close=إغلاق", "cancel=Cancel=إلغاء",
    "menu=Menu=القائمة", "more=More=المزيد", "overflow=More=المزيد", "options=Options=خيارات",
    "search=Search=بحث", "settings=Settings=الإعدادات", "setting=Settings=الإعدادات",
    "camera=Camera=الكاميرا", "gallery=Gallery=المعرض", "photo=Photo=صورة", "video=Video=فيديو",
    "voice=Voice=صوت", "mic=Microphone=الميكروفون", "microphone=Microphone=الميكروفون",
    "record=Record=تسجيل", "call=Call=اتصال", "attach=Attach=إرفاق", "attachment=Attachment=مرفق",
    "emoji=Emoji=رموز تعبيرية", "sticker=Sticker=ملصق", "play=Play=تشغيل", "pause=Pause=إيقاف مؤقت",
    "stop=Stop=إيقاف", "next=Next=التالي", "previous=Previous=السابق", "prev=Previous=السابق",
    "forward=Forward=للأمام", "rewind=Rewind=للخلف", "share=Share=مشاركة", "like=Like=إعجاب",
    "comment=Comment=تعليق", "comments=Comments=التعليقات", "follow=Follow=متابعة",
    "favorite=Favorite=المفضلة", "favourite=Favorite=المفضلة", "bookmark=Bookmark=إشارة مرجعية",
    "delete=Delete=حذف", "remove=Remove=إزالة", "edit=Edit=تعديل", "add=Add=إضافة",
    "save=Save=حفظ", "copy=Copy=نسخ", "paste=Paste=لصق", "download=Download=تنزيل",
    "upload=Upload=رفع", "refresh=Refresh=تحديث", "reload=Refresh=تحديث", "home=Home=الرئيسية",
    "profile=Profile=الملف الشخصي", "avatar=Profile picture=صورة الحساب",
    "account=Account=الحساب", "login=Sign in=تسجيل الدخول", "logout=Sign out=تسجيل الخروج",
    "notification=Notifications=الإشعارات", "notifications=Notifications=الإشعارات",
    "message=Message=رسالة", "messages=Messages=الرسائل", "chat=Chat=محادثة", "help=Help=مساعدة",
    "info=Information=معلومات", "location=Location=الموقع", "map=Map=الخريطة", "filter=Filter=تصفية",
    "sort=Sort=ترتيب", "calendar=Calendar=التقويم", "cart=Cart=السلة", "mute=Mute=كتم الصوت",
    "volume=Volume=مستوى الصوت", "speaker=Speaker=السماعة", "flash=Flash=الفلاش",
    "fullscreen=Full screen=ملء الشاشة", "done=Done=تم", "ok=OK=موافق", "confirm=Confirm=تأكيد",
    "accept=Accept=قبول", "reject=Reject=رفض", "decline=Decline=رفض", "dismiss=Dismiss=تجاهل",
    "clear=Clear=مسح", "reply=Reply=رد", "expand=Expand=توسيع", "collapse=Collapse=طي",
    "scan=Scan=مسح ضوئي", "logo=Logo=الشعار", "wallet=Wallet=المحفظة", "gift=Gift=هدية",
    "language=Language=اللغة", "lock=Lock=قفل", "unlock=Unlock=فتح القفل", "print=Print=طباعة"
  };

  /** What only says which kind of view it is. */
  private static final String KINDS =
      " btn button ib iv img image imageview imagebutton ic icon view tv layout container action"
          + " item id toolbar fab the wrapper ";

  private static final Map<String, String[]> KNOWN = new HashMap<>();

  static {
    for (String line : WORDS) {
      String[] parts = line.split("=");
      KNOWN.put(parts[0], new String[] {parts[1], parts[2]});
    }
  }

  /** What was read in the pictures of items, until the reader ends. */
  private static final Map<String, String> SEEN =
      Collections.synchronizedMap(
          new LinkedHashMap<String, String>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
              return size() > MOST;
            }
          });

  private Names() {}

  /** A name for an item without one, or an empty text. */
  static String find(AccessibilityNodeInfo node) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      String tip = Nodes.clean(node.getTooltipText());
      if (!tip.isEmpty()) {
        return tip;
      }
    }
    String name = fromView(node.getViewIdResourceName());
    if (!name.isEmpty() || SEEN.isEmpty()) {
      return name;
    }
    String seen = SEEN.get(Labels.key(node, ""));
    return seen == null ? "" : seen;
  }

  /** Keeps what was read in the picture of the item. */
  static void keep(AccessibilityNodeInfo node, String text) {
    // Rows of a list share the name of the view, and only one of them was read.
    if (node.getCollectionItemInfo() == null) {
      SEEN.put(Labels.key(node, ""), text);
    }
  }

  static String fromView(String view) {
    if (view == null) {
      return "";
    }
    boolean arabic = Locale.getDefault().getLanguage().equals("ar");
    String words =
        view.substring(view.indexOf('/') + 1)
            .replaceAll("([a-z])([A-Z])", "$1_$2")
            .toLowerCase(Locale.ROOT)
            .replaceFirst("^(menu|action)(_item)?_", "");
    StringBuilder name = new StringBuilder();
    for (String word : words.split("[^a-z]+")) {
      if (word.isEmpty() || KINDS.contains(" " + word + " ")) {
        continue;
      }
      String[] known = KNOWN.get(word);
      if (known == null || name.length() > 0) {
        // Half a name could be a wrong one.
        return "";
      }
      name.append(known[arabic ? 1 : 0]);
    }
    return name.toString();
  }
}
