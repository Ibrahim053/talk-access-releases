/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.lua;

import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

/** Work that an extension starts: later, in the background, or again and again. */
public final class LuaTask {

  private volatile boolean cancelled = false;
  private volatile boolean finished = false;
  private volatile boolean enabled = true;
  private Thread thread;

  private LuaTask() {}

  public static LuaTask delayed(
      LuaRuntime runtime, long delayMs, LuaValue function, Varargs args) {
    LuaTask task = new LuaTask();
    runtime.host().runOnMain(
        () -> {
          if (!task.cancelled) {
            task.finished = true;
            runtime.callback(function, args, false);
          }
        },
        Math.max(0, delayMs));
    return task;
  }

  public static LuaTask background(
      LuaRuntime runtime, LuaValue function, Varargs args, LuaValue done) {
    LuaTask task = new LuaTask();
    task.thread =
        new Thread(
            () -> {
              LuaRuntime child = runtime.child();
              Varargs result = child.run(child.adopt(function), args);
              task.finished = true;
              if (!task.cancelled && done.isfunction()) {
                Varargs values = result == null ? LuaValue.NONE : result;
                runtime.host().runOnMain(() -> runtime.callback(done, values, false), 0);
              }
            },
            "extension");
    task.thread.setDaemon(true);
    task.thread.start();
    return task;
  }

  public static LuaTask repeating(
      LuaRuntime runtime, LuaValue function, long delayMs, long periodMs, Varargs args) {
    LuaTask task = new LuaTask();
    long period = Math.max(20, periodMs);
    Runnable[] tick = new Runnable[1];
    tick[0] =
        () -> {
          if (task.cancelled || runtime.isClosed()) {
            return;
          }
          if (task.enabled) {
            runtime.callback(function, args, false);
          }
          runtime.host().runOnMain(tick[0], period);
        };
    runtime.host().runOnMain(tick[0], Math.max(0, delayMs));
    return task;
  }

  public boolean cancel(boolean interrupt) {
    boolean stopped = !cancelled && !finished;
    cancelled = true;
    if (interrupt && thread != null) {
      thread.interrupt();
    }
    return stopped;
  }

  public boolean cancel() {
    return cancel(true);
  }

  public void stop() {
    cancel(false);
  }

  public void interrupt() {
    cancel(true);
  }

  public boolean isCancelled() {
    return cancelled;
  }

  public boolean isDone() {
    return finished || cancelled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public boolean isEnabled() {
    return enabled;
  }
}
