/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.lua;

import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/** Reads and writes JSON as Lua values. */
final class Json {

  private static final int MAX_DEPTH = 100;

  private final String text;
  private final LuaValue nothing;
  private int at = 0;

  Json(String text, LuaValue nothing) {
    this.text = text;
    this.nothing = nothing;
  }

  LuaValue read() {
    LuaValue value = value(0);
    skipSpace();
    if (at < text.length()) {
      throw error();
    }
    return value;
  }

  private LuaValue value(int depth) {
    skipSpace();
    if (depth > MAX_DEPTH || at >= text.length()) {
      throw error();
    }
    char c = text.charAt(at);
    if (c == '"') {
      return LuaValue.valueOf(string());
    } else if (c == '{') {
      LuaTable table = new LuaTable();
      at++;
      if (accept('}')) {
        return table;
      }
      do {
        skipSpace();
        LuaValue key = LuaValue.valueOf(string());
        expect(':');
        table.set(key, value(depth + 1));
      } while (accept(','));
      expect('}');
      return table;
    } else if (c == '[') {
      LuaTable table = new LuaTable();
      at++;
      if (accept(']')) {
        return table;
      }
      int index = 1;
      do {
        table.set(index++, value(depth + 1));
      } while (accept(','));
      expect(']');
      return table;
    } else if (word("true")) {
      return LuaValue.TRUE;
    } else if (word("false")) {
      return LuaValue.FALSE;
    } else if (word("null")) {
      return nothing;
    }
    int start = at;
    while (at < text.length() && "+-.0123456789eE".indexOf(text.charAt(at)) >= 0) {
      at++;
    }
    try {
      return LuaValue.valueOf(Double.parseDouble(text.substring(start, at)));
    } catch (NumberFormatException e) {
      throw error();
    }
  }

  private String string() {
    if (at >= text.length() || text.charAt(at) != '"') {
      throw error();
    }
    StringBuilder result = new StringBuilder();
    for (at++; at < text.length(); at++) {
      char c = text.charAt(at);
      if (c == '"') {
        at++;
        return result.toString();
      }
      if (c != '\\') {
        result.append(c);
        continue;
      }
      if (++at >= text.length()) {
        break;
      }
      switch (text.charAt(at)) {
        case 'n':
          result.append('\n');
          break;
        case 't':
          result.append('\t');
          break;
        case 'r':
          result.append('\r');
          break;
        case 'b':
          result.append('\b');
          break;
        case 'f':
          result.append('\f');
          break;
        case 'u':
          if (at + 4 >= text.length()) {
            throw error();
          }
          try {
            result.append((char) Integer.parseInt(text.substring(at + 1, at + 5), 16));
          } catch (NumberFormatException e) {
            throw error();
          }
          at += 4;
          break;
        default:
          result.append(text.charAt(at));
      }
    }
    throw error();
  }

  private boolean word(String word) {
    if (text.startsWith(word, at)) {
      at += word.length();
      return true;
    }
    return false;
  }

  private boolean accept(char c) {
    skipSpace();
    if (at < text.length() && text.charAt(at) == c) {
      at++;
      return true;
    }
    return false;
  }

  private void expect(char c) {
    if (!accept(c)) {
      throw error();
    }
  }

  private void skipSpace() {
    while (at < text.length() && " \t\r\n\uFEFF".indexOf(text.charAt(at)) >= 0) {
      at++;
    }
  }

  private LuaError error() {
    return new LuaError("invalid JSON at character " + (at + 1));
  }

  static void write(LuaValue value, LuaValue nothing, StringBuilder text, int depth) {
    if (depth > MAX_DEPTH) {
      throw new LuaError("table is too deep for JSON");
    }
    if (value.isnil() || value.raweq(nothing)) {
      text.append("null");
    } else if (value.istable()) {
      LuaTable table = (LuaTable) value;
      int length = table.length();
      if (length > 0) {
        text.append('[');
        for (int i = 1; i <= length; i++) {
          text.append(i > 1 ? "," : "");
          write(table.get(i), nothing, text, depth + 1);
        }
        text.append(']');
        return;
      }
      text.append('{');
      boolean first = true;
      for (LuaValue key : table.keys()) {
        text.append(first ? "" : ",");
        first = false;
        quote(key.tojstring(), text);
        text.append(':');
        write(table.get(key), nothing, text, depth + 1);
      }
      text.append('}');
    } else if (value.isboolean() || value.type() == LuaValue.TNUMBER) {
      text.append(value.tojstring());
    } else {
      quote(value.tojstring(), text);
    }
  }

  private static void quote(String value, StringBuilder text) {
    text.append('"');
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c == '"' || c == '\\') {
        text.append('\\').append(c);
      } else if (c == '\n') {
        text.append("\\n");
      } else if (c == '\r') {
        text.append("\\r");
      } else if (c == '\t') {
        text.append("\\t");
      } else if (c < ' ') {
        text.append(String.format("\\u%04x", (int) c));
      } else {
        text.append(c);
      }
    }
    text.append('"');
  }
}
