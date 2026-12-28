/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/** Web requests: Http.get(url, function(code, body, cookie, headers) end). */
public final class Http {

  /** Gets the answer. The code is -1 when there was no answer. */
  public interface Callback {
    void onDone(int code, String body, String cookie, LuaTable headers);
  }

  /** A request that can be stopped. */
  public static final class HttpTask {
    private volatile boolean cancelled = false;
    private volatile HttpURLConnection connection;

    public boolean cancel() {
      cancelled = true;
      HttpURLConnection current = connection;
      if (current != null) {
        THREADS.execute(current::disconnect);
      }
      return true;
    }

    public boolean cancel(boolean interrupt) {
      return cancel();
    }
  }

  private static final int TIMEOUT_MS = 15_000;
  private static final int MAX_BODY = 32 * 1024 * 1024;
  private static final ExecutorService THREADS = Executors.newCachedThreadPool();
  private static LuaTable defaultHeaders = new LuaTable();

  private Http() {}

  public static void setHeader(LuaTable headers) {
    defaultHeaders = headers;
  }

  public static HttpTask get(String url, Callback callback) {
    return request("GET", url, null, null, null, null, null, callback);
  }

  public static HttpTask get(String url, LuaTable headers, Callback callback) {
    return request("GET", url, null, null, null, headers, null, callback);
  }

  public static HttpTask get(String url, String cookie, Callback callback) {
    return request("GET", url, null, cookie, null, null, null, callback);
  }

  public static HttpTask get(String url, String cookie, String charset, Callback callback) {
    return request("GET", url, null, cookie, charset, null, null, callback);
  }

  public static HttpTask get(
      String url, String cookie, String charset, LuaTable headers, Callback callback) {
    return request("GET", url, null, cookie, charset, headers, null, callback);
  }

  public static HttpTask delete(String url, Callback callback) {
    return request("DELETE", url, null, null, null, null, null, callback);
  }

  public static HttpTask post(String url, String data, Callback callback) {
    return request("POST", url, data.getBytes(UTF8), null, null, null, null, callback);
  }

  public static HttpTask post(String url, LuaTable data, Callback callback) {
    return request("POST", url, form(data), null, null, null, null, callback);
  }

  public static HttpTask post(String url, String data, String cookie, Callback callback) {
    return request("POST", url, data.getBytes(UTF8), cookie, null, null, null, callback);
  }

  public static HttpTask post(String url, String data, LuaTable headers, Callback callback) {
    return request("POST", url, data.getBytes(UTF8), null, null, headers, null, callback);
  }

  public static HttpTask post(
      String url, String data, String cookie, String charset, LuaTable headers, Callback callback) {
    return request("POST", url, data.getBytes(UTF8), cookie, charset, headers, null, callback);
  }

  public static HttpTask download(String url, String path, Callback callback) {
    return request("GET", url, null, null, null, null, new File(path), callback);
  }

  public static HttpTask download(String url, String path, String cookie, Callback callback) {
    return request("GET", url, null, cookie, null, null, new File(path), callback);
  }

  private static final java.nio.charset.Charset UTF8 = java.nio.charset.StandardCharsets.UTF_8;

  private static byte[] form(LuaTable data) {
    StringBuilder text = new StringBuilder();
    try {
      for (LuaValue key : data.keys()) {
        text.append(text.length() > 0 ? "&" : "")
            .append(URLEncoder.encode(key.tojstring(), "UTF-8"))
            .append('=')
            .append(URLEncoder.encode(data.get(key).tojstring(), "UTF-8"));
      }
    } catch (IOException e) {
      throw new LuaError(e.toString());
    }
    return text.toString().getBytes(UTF8);
  }

  private static List<String[]> headerList(LuaTable... tables) {
    // Lua tables are read here, on the thread of the extension.
    List<String[]> headers = new ArrayList<>();
    for (LuaTable table : tables) {
      if (table != null) {
        for (LuaValue key : table.keys()) {
          LuaValue value = table.get(key);
          if (key.type() == LuaValue.TSTRING) {
            headers.add(new String[] {key.tojstring(), value.tojstring()});
          } else {
            int colon = value.tojstring().indexOf(':');
            if (colon > 0) {
              headers.add(
                  new String[] {
                    value.tojstring().substring(0, colon).trim(),
                    value.tojstring().substring(colon + 1).trim()
                  });
            }
          }
        }
      }
    }
    return headers;
  }

  private static HttpTask request(
      String method,
      String address,
      byte[] data,
      String cookie,
      String charset,
      LuaTable headers,
      File target,
      Callback callback) {
    if (!address.startsWith("https://") && !address.startsWith("http://")) {
      throw new LuaError("bad web address: " + address);
    }
    List<String[]> all = headerList(defaultHeaders, headers);
    HttpTask task = new HttpTask();
    Handler main = new Handler(Looper.getMainLooper());
    THREADS.execute(
        () -> {
          int code = -1;
          String body = "";
          String newCookie = "";
          LuaTable answer = new LuaTable();
          HttpURLConnection connection = null;
          try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            task.connection = connection;
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestMethod(method);
            if (cookie != null) {
              connection.setRequestProperty("Cookie", cookie);
            }
            for (String[] header : all) {
              connection.setRequestProperty(header[0], header[1]);
            }
            if (data != null) {
              connection.setDoOutput(true);
              connection.setFixedLengthStreamingMode(data.length);
              try (OutputStream output = connection.getOutputStream()) {
                output.write(data);
              }
            }
            code = connection.getResponseCode();
            for (Map.Entry<String, List<String>> header :
                connection.getHeaderFields().entrySet()) {
              if (header.getKey() != null) {
                answer.set(header.getKey(), android.text.TextUtils.join("; ", header.getValue()));
                if (header.getKey().equalsIgnoreCase("Set-Cookie")) {
                  newCookie = android.text.TextUtils.join("; ", header.getValue());
                }
              }
            }
            InputStream input =
                code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            if (input != null) {
              try (InputStream closing = input;
                  OutputStream output =
                      target == null || code >= 400
                          ? new ByteArrayOutputStream() : new FileOutputStream(target)) {
                byte[] buffer = new byte[16384];
                long total = 0;
                for (int read; (read = closing.read(buffer)) > 0; ) {
                  total += read;
                  if (target == null && total > MAX_BODY) {
                    throw new IOException("the answer is too large");
                  }
                  output.write(buffer, 0, read);
                }
                body =
                    output instanceof ByteArrayOutputStream
                        ? new String(
                            ((ByteArrayOutputStream) output).toByteArray(),
                            charset == null ? "UTF-8" : charset)
                        : target.getPath();
              }
            }
          } catch (IOException | RuntimeException e) {
            code = -1;
            body = e.toString();
          } finally {
            if (connection != null) {
              connection.disconnect();
            }
          }
          int finalCode = code;
          String finalBody = body;
          String finalCookie = newCookie;
          main.post(
              () -> {
                if (!task.cancelled && callback != null) {
                  callback.onDone(finalCode, finalBody, finalCookie, answer);
                }
              });
        });
    return task;
  }
}
