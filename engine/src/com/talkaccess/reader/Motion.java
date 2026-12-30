/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;

/**
 * Stops the speech when the hand covers the top of the phone, or when the phone is shaken. The
 * sensors run only while the screen is on and the user wants them.
 */
final class Motion implements SensorEventListener {

  private static final float NEAR_CM = 4;

  /** More than this, without the weight of the phone, is a shake. */
  private static final float SHAKE = 14;

  private static final long BETWEEN_MS = 700;

  private final SensorManager sensors;
  private final Settings settings;
  private final Runnable stop;
  private boolean near;
  private long shakenAt;

  private final Runnable undo;

  /** The keyboard is there, so shaking the phone asks about taking back the last change. */
  private boolean writing;

  void setWriting(boolean on) {
    if (on != writing) {
      writing = on;
      if (settings.shakeUndo) {
        start();
      }
    }
  }

  Motion(Context context, Runnable stop, Runnable undo) {
    this.undo = undo;
    sensors = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
    settings = Settings.get(context);
    this.stop = stop;
  }

  void start() {
    end();
    if (sensors == null) {
      return;
    }
    if (settings.coverStops) {
      listen(Sensor.TYPE_PROXIMITY);
    }
    if (settings.shakeStops || writing && settings.shakeUndo) {
      listen(Sensor.TYPE_ACCELEROMETER);
    }
  }

  private void listen(int type) {
    Sensor sensor = sensors.getDefaultSensor(type);
    if (sensor != null) {
      sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
    }
  }

  void end() {
    near = false;
    if (sensors != null) {
      sensors.unregisterListener(this);
    }
  }

  @Override
  public void onSensorChanged(SensorEvent event) {
    if (event.sensor.getType() == Sensor.TYPE_PROXIMITY) {
      boolean now = event.values[0] < Math.min(NEAR_CM, event.sensor.getMaximumRange());
      if (now && !near) {
        stop.run();
      }
      near = now;
      return;
    }
    float x = event.values[0];
    float y = event.values[1];
    float z = event.values[2];
    double force = Math.abs(Math.sqrt(x * x + y * y + z * z) - SensorManager.GRAVITY_EARTH);
    long time = SystemClock.uptimeMillis();
    if (force > SHAKE && time - shakenAt > BETWEEN_MS) {
      shakenAt = time;
      if (settings.shakeStops) {
        stop.run();
      }
      if (writing && settings.shakeUndo) {
        undo.run();
      }
    }
  }

  @Override
  public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
