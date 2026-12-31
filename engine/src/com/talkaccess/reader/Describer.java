/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.Display;
import com.talkaccess.ext.ui.SharedFiles;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pictures of an item or of the screen, for Gemini with the key of the user, or for another app
 * such as Be My Eyes. Nothing leaves the phone before the user asks for exactly this picture.
 */
final class Describer {

  static final String KEY_PAGE = "https://aistudio.google.com/apikey";
  static final String BE_MY_EYES = "com.bemyeyes.bemyeyes";

  private static final String ADDRESS =
      "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent";

  /** The first name always means the newest model. The second one is for when it is gone. */
  private static final String[] MODELS = {"gemini-flash-latest", "gemini-3.6-flash"};

  private static final int LARGEST = 1280;
  private static final int LONGEST_ANSWER = 1 << 20;

  interface Taker {
    void onPicture(byte[] picture);
  }

  interface Listener {
    void onText(String text);
  }

  private final AccessibilityService shooter;
  private final Context service;
  private final Curtain curtain;
  private final Listener listener;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());

  /** @param listener gets what the user shall hear, on the main thread */
  Describer(AccessibilityService service, Curtain curtain, Listener listener) {
    this.service = service;
    shooter = service;
    this.curtain = curtain;
    this.listener = listener;
  }

  /** Only for pictures that are there already. */
  Describer(Context context, Listener listener) {
    service = context;
    shooter = null;
    curtain = null;
    this.listener = listener;
  }

  /** What the user wants to know about a picture. */
  enum Wish {
    ALL("Describe this picture for a blind person: first what it shows as a whole, then the "
        + "important details and any text in it. Use short, plain sentences without formatting. "),
    AROUND("This is what the camera of a blind person sees now. Say what is in front of them: the "
        + "place, the people, the things and where they are (left, right, near, far), and anything "
        + "they could bump into. Use short, plain sentences without formatting. "),
    SHORT("This is what the camera of a blind person sees now. Say in one or two short sentences "
        + "what is in front of them and where. No formatting. "),
    TEXT("Read all the text in this picture out exactly as it is written, in its own language and "
        + "in the right order. Add nothing else. If there is no text, only say so. "),
    EXPLORE("Find the things in this picture that a blind person wants to touch on the screen: "
        + "people, animals, objects, buttons and pieces of text, 25 at most. Give a JSON list and "
        + "nothing else. Each entry is {\"box_2d\": [ymin, xmin, ymax, xmax], \"label\": \"what it "
        + "is, in a few words\"} with numbers from 0 to 1000. "),
    QUESTION("A blind person asks about this picture. Answer in short, plain sentences without "
        + "formatting, and say so when the picture does not show it. The question: ");

    final String text;

    Wish(String text) {
      this.text = text;
    }
  }

  // The key is a secret of the user. It is not in the settings, so it does not get into a backup.

  private static SharedPreferences secrets(Context context) {
    return context.getSharedPreferences("secrets", Context.MODE_PRIVATE);
  }

  static String key(Context context) {
    return Store.isUnlocked(context) ? secrets(context).getString("gemini", "") : "";
  }

  static void setKey(Context context, String key) {
    secrets(context).edit().putString("gemini", key.trim()).apply();
  }

  void close() {
    main.removeCallbacksAndMessages(null);
    worker.shutdown();
  }

  private void say(String text) {
    main.post(() -> listener.onText(text));
  }

  // ---------------------------------------------------------------- what the user can ask for

  /** Says what is in the picture. The whole screen when the area is null. */
  void ask(Rect area) {
    ask(area, Wish.ALL, "");
  }

  void ask(Rect area, Wish wish, String question) {
    take(area, picture -> {
      say(service.getString(R.string.describe_wait));
      say(answerOrError(picture, wish, question));
    });
  }

  /** The phones of the tests have no key, so there the answer is always the same. */
  static boolean isTest() {
    return Log.isLoggable("TalkAccessPicture", Log.VERBOSE);
  }

  /** Opens the picture so that the finger can feel where each thing is. */
  void explore(Rect area) {
    take(area, picture -> {
      say(service.getString(R.string.describe_wait));
      String found;
      try {
        found = isTest()
            ? "```json\n[{\"box_2d\":[0,0,500,1000],\"label\":\"a red car\"},"
                + "{\"box_2d\":[600,100,900,500],\"label\":\"a man\"}]```"
            : answer(picture, Wish.EXPLORE, "");
      } catch (IOException | JSONException e) {
        say(service.getString(R.string.describe_failed, String.valueOf(e.getMessage())));
        return;
      } catch (RuntimeException e) {
        say(service.getString(R.string.describe_bad_key));
        return;
      }
      main.post(() -> {
        if (!ExploreActivity.show(service, picture, found)) {
          // It is a message about the key or the limit, or there is nothing to feel.
          listener.onText(found.startsWith("[") || found.startsWith("`")
              ? service.getString(R.string.describe_nothing) : found);
        }
      });
    });
  }

  void ask(byte[] picture, Wish wish, String question) {
    worker.execute(() -> say(answerOrError(picture, wish, question)));
  }

  private String answerOrError(byte[] picture, Wish wish, String question) {
    try {
      return answer(picture, wish, question);
    } catch (IOException | JSONException e) {
      return service.getString(R.string.describe_failed, String.valueOf(e.getMessage()));
    } catch (RuntimeException e) {
      // A key with a letter that does not belong there. Its text must not be spoken.
      return service.getString(R.string.describe_bad_key);
    }
  }

  /** Gives the picture to another app. An empty name lets the user choose one. */
  void send(Rect area, String app) {
    take(area, picture -> {
      File folder = new File(service.getCacheDir(), "shared");
      File file = new File(folder, "picture.jpg");
      try {
        folder.mkdirs();
        try (OutputStream out = new FileOutputStream(file)) {
          out.write(picture);
        }
      } catch (IOException e) {
        say(service.getString(R.string.describe_failed, String.valueOf(e.getMessage())));
        return;
      }
      Uri address = SharedFiles.address(service, file);
      Intent send =
          new Intent(Intent.ACTION_SEND)
              .setType("image/jpeg")
              .putExtra(Intent.EXTRA_STREAM, address)
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      send.setClipData(android.content.ClipData.newRawUri("", address));
      Intent open =
          app.isEmpty()
              ? Intent.createChooser(send, service.getString(R.string.describe_send))
              : send.setPackage(app);
      open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
      main.post(
          () -> {
            try {
              service.startActivity(open);
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
              listener.onText(service.getString(R.string.describe_no_app));
            }
          });
    });
  }

  // ---------------------------------------------------------------- the picture

  private void take(Rect area, Taker taker) {
    if (!curtain.isOn()) {
      shoot(area, taker);
      return;
    }
    // The picture would be black.
    curtain.lift();
    main.postDelayed(() -> shoot(area, taker), 200);
    curtain.putBack(1500);
  }

  private void shoot(Rect area, Taker taker) {
    shooter.takeScreenshot(
        Display.DEFAULT_DISPLAY,
        worker,
        new AccessibilityService.TakeScreenshotCallback() {
          @Override
          public void onSuccess(AccessibilityService.ScreenshotResult shot) {
            byte[] picture = null;
            try {
              picture =
                  pack(
                      Bitmap.wrapHardwareBuffer(shot.getHardwareBuffer(), shot.getColorSpace()),
                      area);
            } catch (RuntimeException | OutOfMemoryError e) {
              // The answer below is the same.
            } finally {
              shot.getHardwareBuffer().close();
            }
            if (picture == null) {
              say(service.getString(R.string.act_failed));
            } else {
              taker.onPicture(picture);
            }
          }

          @Override
          public void onFailure(int code) {
            // 4: the app does not allow pictures of its window.
            say(service.getString(code == 4 ? R.string.ocr_secret : R.string.act_failed));
          }
        });
  }

  private static byte[] pack(Bitmap screen, Rect area) {
    Bitmap picture = screen.copy(Bitmap.Config.ARGB_8888, false);
    Rect inside = new Rect(0, 0, picture.getWidth(), picture.getHeight());
    if (area != null) {
      if (!inside.intersect(area)) {
        return null;
      }
      picture =
          Bitmap.createBitmap(
              picture, inside.left, inside.top, inside.width(), inside.height());
    }
    int longest = Math.max(picture.getWidth(), picture.getHeight());
    if (longest > LARGEST) {
      picture =
          Bitmap.createScaledBitmap(
              picture,
              Math.max(1, picture.getWidth() * LARGEST / longest),
              Math.max(1, picture.getHeight() * LARGEST / longest),
              true);
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    picture.compress(Bitmap.CompressFormat.JPEG, 85, out);
    return out.toByteArray();
  }

  // ---------------------------------------------------------------- Gemini

  private String answer(byte[] picture, Wish asked, String question)
      throws IOException, JSONException {
    String language = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH);
    String wish = asked.text + (asked == Wish.QUESTION ? question + "\n" : "")
        + (asked == Wish.TEXT ? "" : "Answer only with that, in this language: " + language);
    JSONObject image =
        new JSONObject()
            .put("mime_type", "image/jpeg")
            .put("data", Base64.encodeToString(picture, Base64.NO_WRAP));
    JSONArray parts =
        new JSONArray()
            .put(new JSONObject().put("inline_data", image))
            .put(new JSONObject().put("text", wish));
    byte[] body =
        new JSONObject()
            .put("contents", new JSONArray().put(new JSONObject().put("parts", parts)))
            .toString()
            .getBytes(StandardCharsets.UTF_8);
    for (int i = 0; ; i++) {
      HttpURLConnection line =
          (HttpURLConnection)
              new URL(String.format(Locale.ROOT, ADDRESS, MODELS[i])).openConnection();
      try {
        line.setConnectTimeout(15_000);
        line.setReadTimeout(60_000);
        line.setInstanceFollowRedirects(false);
        line.setDoOutput(true);
        line.setRequestProperty("Content-Type", "application/json");
        line.setRequestProperty("x-goog-api-key", key(service));
        line.setFixedLengthStreamingMode(body.length);
        try (OutputStream out = line.getOutputStream()) {
          out.write(body);
        }
        int code = line.getResponseCode();
        if ((code == HttpURLConnection.HTTP_NOT_FOUND || code >= 500) && i + 1 < MODELS.length) {
          // Unknown there, or too busy at the moment.
          continue;
        }
        String text = read(code == 200 ? line.getInputStream() : line.getErrorStream());
        return code == 200 ? find(text) : problem(code, text);
      } finally {
        line.disconnect();
      }
    }
  }

  private static String read(InputStream in) throws IOException {
    if (in == null) {
      return "";
    }
    try (InputStream from = in) {
      ByteArrayOutputStream all = new ByteArrayOutputStream();
      byte[] part = new byte[8192];
      for (int n = from.read(part); n >= 0 && all.size() < LONGEST_ANSWER; n = from.read(part)) {
        all.write(part, 0, n);
      }
      return new String(all.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  private String find(String answer) throws JSONException {
    JSONArray found = new JSONObject(answer).optJSONArray("candidates");
    JSONObject content = found == null ? null : found.getJSONObject(0).optJSONObject("content");
    JSONArray parts = content == null ? null : content.optJSONArray("parts");
    StringBuilder text = new StringBuilder();
    for (int i = 0; parts != null && i < parts.length(); i++) {
      if (!parts.getJSONObject(i).optBoolean("thought")) {
        text.append(parts.getJSONObject(i).optString("text"));
      }
    }
    return text.length() == 0
        ? service.getString(R.string.describe_nothing) : text.toString().replace("*", "").trim();
  }

  private String problem(int code, String answer) {
    if (code == 429) {
      return service.getString(R.string.describe_limit);
    }
    if (code == 401 || code == 403 || code == 400 && answer.contains("API_KEY")) {
      return service.getString(R.string.describe_bad_key);
    }
    return service.getString(R.string.describe_failed, String.valueOf(code));
  }
}
