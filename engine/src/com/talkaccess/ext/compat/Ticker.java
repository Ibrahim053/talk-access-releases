/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.compat;

import android.os.Handler;
import android.os.Looper;

/** Calls a listener again and again. */
public class Ticker {

  /** Called on every tick. */
  public interface OnTickListener {
    void onTick();
  }

  private final Handler handler = new Handler(Looper.getMainLooper());
  private long period = 1000;
  private OnTickListener listener;
  private boolean running = false;
  private boolean enabled = true;
  private final Runnable tick = this::onTick;

  private void onTick() {
    if (!running) {
      return;
    }
    handler.postDelayed(tick, period);
    if (enabled && listener != null) {
      listener.onTick();
    }
  }

  public void setPeriod(long period) {
    this.period = Math.max(20, period);
  }

  public long getPeriod() {
    return period;
  }

  public void setInterval(long period) {
    setPeriod(period);
  }

  public void setOnTickListener(OnTickListener listener) {
    this.listener = listener;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public boolean getEnabled() {
    return enabled;
  }

  public void start() {
    if (!running) {
      running = true;
      handler.postDelayed(tick, period);
    }
  }

  public void stop() {
    running = false;
    handler.removeCallbacks(tick);
  }

  public boolean isRun() {
    return running;
  }
}
