/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

/** The text that was found in a picture. */
public final class OcrResult {

  /** Gets the result. */
  public interface OCRListener {
    void onDone(OcrResult result);

    void onError(String message);
  }

  private final String text;

  public OcrResult(String text) {
    this.text = text;
  }

  public String getString() {
    return text;
  }

  public String getText() {
    return text;
  }

  @Override
  public String toString() {
    return text;
  }
}
