/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * What is around the user: a picture of the camera is described by Gemini with his own key, once or
 * again and again. No picture is taken before he presses a button.
 */
public final class CameraActivity extends Activity {

  static volatile boolean open;

  private static final int LARGEST = 1600;
  private static final long AGAIN_MS = 2500;

  private final Handler main = new Handler(Looper.getMainLooper());
  private TextureView view;
  private TextView answer;
  private Button again;
  private Button light;
  private CameraDevice camera;
  private CameraCaptureSession session;
  private ImageReader reader;
  private int turn;
  private boolean lit;
  private boolean goesOn;
  private boolean busy;
  private Describer describer;
  private Describer.Wish wish = Describer.Wish.AROUND;
  private String question = "";

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setTitle(R.string.camera);
    describer = new Describer(this, this::onAnswer);
    LinearLayout content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setFitsSystemWindows(true);
    add(content, R.string.camera_describe, () -> shoot(Describer.Wish.AROUND));
    add(content, R.string.camera_read, () -> shoot(Describer.Wish.TEXT));
    add(content, R.string.camera_ask, this::ask);
    again = add(content, 0, this::turnAgain);
    light = add(content, 0, this::turnLight);
    answer = new TextView(this);
    answer.setTextSize(18);
    answer.setTextIsSelectable(true);
    content.addView(answer);
    view = new TextureView(this);
    view.setImportantForAccessibility(TextureView.IMPORTANT_FOR_ACCESSIBILITY_NO);
    content.addView(
        view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    setContentView(content);
    name();
    if (Describer.key(this).isEmpty()) {
      answer.setText(R.string.describe_no_key);
      add(content, R.string.gemini_add, () -> startActivity(
          new Intent(this, MainActivity.class).putExtra(MainActivity.SECTION, 6)));
    }
  }

  private Button add(LinearLayout content, int text, Runnable task) {
    Button button = new Button(this);
    button.setAllCaps(false);
    if (text != 0) {
      button.setText(text);
    }
    button.setOnClickListener(pressed -> task.run());
    content.addView(button);
    return button;
  }

  private void name() {
    again.setText(goesOn ? R.string.camera_again_off : R.string.camera_again_on);
    light.setText(lit ? R.string.camera_light_off : R.string.camera_light_on);
  }

  @Override
  protected void onResume() {
    super.onResume();
    open = true;
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
      if (!asked) {
        asked = true;
        requestPermissions(new String[] {Manifest.permission.CAMERA}, 1);
      } else {
        say(getString(R.string.camera_denied));
      }
      return;
    }
    if (view.isAvailable()) {
      start();
    } else {
      view.setSurfaceTextureListener(
          new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
              start();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) {}

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
              return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
          });
    }
  }

  private boolean asked;

  @Override
  protected void onPause() {
    open = false;
    goesOn = false;
    lit = false;
    busy = false;
    name();
    main.removeCallbacksAndMessages(null);
    stop();
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    describer.close();
    super.onDestroy();
  }

  private void stop() {
    if (camera != null) {
      camera.close();
    }
    if (reader != null) {
      reader.close();
    }
    camera = null;
    session = null;
    reader = null;
  }

  private void say(String text) {
    answer.setText(text);
    ReaderService.sayNow(text);
  }

  // ---------------------------------------------------------------- the camera

  @SuppressWarnings("MissingPermission")
  private void start() {
    if (!open || camera != null
        || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
      return;
    }
    CameraManager cameras = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
    try {
      String best = null;
      for (String id : cameras.getCameraIdList()) {
        Integer side =
            cameras.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
        if (best == null
            || side != null && side == CameraCharacteristics.LENS_FACING_BACK && !back(cameras, best)) {
          best = id;
        }
      }
      if (best == null) {
        say(getString(R.string.camera_failed));
        return;
      }
      CameraCharacteristics facts = cameras.getCameraCharacteristics(best);
      Integer sensor = facts.get(CameraCharacteristics.SENSOR_ORIENTATION);
      turn = sensor == null ? 90 : sensor;
      StreamConfigurationMap sizes =
          facts.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
      Size used = null;
      for (Size size : sizes.getOutputSizes(ImageFormat.JPEG)) {
        int large = Math.max(size.getWidth(), size.getHeight());
        if (used == null || large <= LARGEST
            && (large > used.getWidth() || used.getWidth() > LARGEST)) {
          used = size;
        }
      }
      reader = ImageReader.newInstance(used.getWidth(), used.getHeight(), ImageFormat.JPEG, 2);
      reader.setOnImageAvailableListener(this::onPicture, main);
      cameras.openCamera(
          best,
          new CameraDevice.StateCallback() {
            @Override
            public void onOpened(CameraDevice opened) {
              if (!open) {
                opened.close();
                return;
              }
              camera = opened;
              look();
            }

            @Override
            public void onDisconnected(CameraDevice gone) {
              gone.close();
              if (camera == gone) {
                camera = null;
              }
            }

            @Override
            public void onError(CameraDevice bad, int error) {
              bad.close();
              if (camera != null && camera != bad) {
                return;
              }
              camera = null;
              say(getString(R.string.camera_failed));
            }
          },
          main);
    } catch (CameraAccessException | RuntimeException e) {
      say(getString(R.string.camera_failed));
    }
  }

  private static boolean back(CameraManager cameras, String id) throws CameraAccessException {
    Integer side = cameras.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
    return side != null && side == CameraCharacteristics.LENS_FACING_BACK;
  }

  private Surface shown() {
    SurfaceTexture texture = view.getSurfaceTexture();
    texture.setDefaultBufferSize(1280, 720);
    return new Surface(texture);
  }

  private Surface preview;

  @SuppressWarnings("deprecation")
  private void look() {
    try {
      preview = shown();
      camera.createCaptureSession(
          Arrays.asList(preview, reader.getSurface()),
          new CameraCaptureSession.StateCallback() {
            @Override
            public void onConfigured(CameraCaptureSession made) {
              session = made;
              follow();
            }

            @Override
            public void onConfigureFailed(CameraCaptureSession made) {
              say(getString(R.string.camera_failed));
            }
          },
          main);
    } catch (CameraAccessException | RuntimeException e) {
      say(getString(R.string.camera_failed));
    }
  }

  private CaptureRequest.Builder request(int kind, Surface goal) throws CameraAccessException {
    CaptureRequest.Builder request = camera.createCaptureRequest(kind);
    request.addTarget(goal);
    request.set(
        CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
    request.set(
        CaptureRequest.FLASH_MODE,
        lit ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
    return request;
  }

  private void follow() {
    if (session == null || camera == null) {
      return;
    }
    try {
      session.setRepeatingRequest(
          request(CameraDevice.TEMPLATE_PREVIEW, preview).build(), null, main);
    } catch (CameraAccessException | RuntimeException e) {
      say(getString(R.string.camera_failed));
    }
  }

  // ---------------------------------------------------------------- what the user wants

  private void shoot(Describer.Wish asked) {
    wish = asked;
    if (Describer.key(this).isEmpty()) {
      say(getString(R.string.describe_no_key));
      return;
    }
    if (session == null || camera == null) {
      say(getString(R.string.camera_failed));
      return;
    }
    if (busy) {
      return;
    }
    try {
      CaptureRequest.Builder request =
          request(CameraDevice.TEMPLATE_STILL_CAPTURE, reader.getSurface());
      request.set(CaptureRequest.JPEG_ORIENTATION, turn);
      session.capture(
          request.build(),
          new CameraCaptureSession.CaptureCallback() {
            @Override
            public void onCaptureFailed(
                CameraCaptureSession made, CaptureRequest asked, CaptureFailure failure) {
              if (open && busy) {
                busy = false;
                say(getString(R.string.camera_failed));
              }
            }
          },
          main);
      busy = true;
      if (!goesOn) {
        ReaderService.sayNow(getString(R.string.describe_wait));
      }
    } catch (CameraAccessException | RuntimeException e) {
      say(getString(R.string.camera_failed));
    }
  }

  private void onPicture(ImageReader from) {
    try (Image image = from.acquireLatestImage()) {
      if (image == null) {
        return;
      }
      ByteBuffer data = image.getPlanes()[0].getBuffer();
      byte[] picture = new byte[data.remaining()];
      data.get(picture);
      describer.ask(picture, wish, question);
    } catch (RuntimeException e) {
      busy = false;
      say(getString(R.string.camera_failed));
    }
  }

  private void onAnswer(String text) {
    if (!open) {
      return;
    }
    busy = false;
    say(text);
    if (goesOn) {
      // The next picture comes when most of this has been spoken.
      main.postDelayed(
          () -> {
            if (goesOn) {
              shoot(wish);
            }
          },
          AGAIN_MS + 60L * Math.min(text.length(), 400));
    }
  }

  private void ask() {
    EditText box = new EditText(this);
    box.setHint(R.string.ask_hint);
    box.setText(question);
    new AlertDialog.Builder(this)
        .setTitle(R.string.camera_ask)
        .setView(box)
        .setPositiveButton(
            android.R.string.ok,
            (window, which) -> {
              question = box.getText().toString().trim();
              if (!question.isEmpty()) {
                main.postDelayed(() -> shoot(Describer.Wish.QUESTION), 400);
              }
            })
        .setNegativeButton(R.string.close, null)
        .show();
  }

  private void turnAgain() {
    goesOn = !goesOn;
    name();
    if (goesOn) {
      shoot(Describer.Wish.SHORT);
    }
  }

  private void turnLight() {
    lit = !lit;
    name();
    follow();
  }
}
