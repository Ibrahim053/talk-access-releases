/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Region;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.SystemClock;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

/**
 * Writes with six fingers on the whole screen, like a braille machine. While it is open, the
 * fingers go straight to it and not through the gestures of the reader.
 */
public final class BrailleKeyboard extends InputMethodService {

  private static final String ARABIC = "braille_arabic";

  /** Kept until the reader closes, so that the user lays his fingers only once. */
  private static final DotPlaces PLACES = new DotPlaces();

  private Braille braille;
  private Pad pad;
  private OrientationEventListener tilt;

  /** How the phone is turned against its usual position, in degrees, or -1 when it lies flat. */
  private int angle = -1;

  @Override
  public void onCreate() {
    super.onCreate();
    braille = new Braille(Settings.get(this).stored.getBoolean(ARABIC, isArabicPhone()));
    tilt =
        new OrientationEventListener(this) {
          @Override
          public void onOrientationChanged(int degrees) {
            angle = degrees;
          }
        };
  }

  private boolean isArabicPhone() {
    return getResources().getConfiguration().locale.getLanguage().equals("ar");
  }

  @Override
  public boolean onEvaluateFullscreenMode() {
    return false;
  }

  @Override
  public boolean onEvaluateInputViewShown() {
    super.onEvaluateInputViewShown();
    return true;
  }

  @Override
  public View onCreateInputView() {
    pad = new Pad(this);
    return pad;
  }

  /** The app keeps its place under the keyboard. */
  @Override
  public void onComputeInsets(Insets insets) {
    super.onComputeInsets(insets);
    int height = getWindow().getWindow().getDecorView().getHeight();
    insets.contentTopInsets = height;
    insets.visibleTopInsets = height;
    insets.touchableInsets = Insets.TOUCHABLE_INSETS_FRAME;
  }

  @Override
  public void onStartInputView(EditorInfo info, boolean restarting) {
    super.onStartInputView(info, restarting);
    braille.reset();
    if (!restarting) {
      commands = false;
      say(language() + ". " + getString(PLACES.isReady() ? R.string.braille_open : R.string.braille_hold));
    }
  }

  @Override
  public void onWindowShown() {
    super.onWindowShown();
    if (tilt.canDetectOrientation()) {
      tilt.enable();
    }
    if (pad != null) {
      pad.post(pad::takeTouches);
    }
  }

  @Override
  public void onWindowHidden() {
    giveBack();
    super.onWindowHidden();
  }

  @Override
  public void onDestroy() {
    giveBack();
    super.onDestroy();
  }

  private void giveBack() {
    tilt.disable();
    ReaderService.leaveTouches(null);
  }

  private String language() {
    return getString(braille.isArabic() ? R.string.braille_arabic : R.string.braille_english);
  }

  private void say(String text) {
    ReaderService.sayNow(text);
  }

  // ---------------------------------------------------------------- writing

  private void write(int cell) {
    better.clear();
    if (commands) {
      obey(cell);
      return;
    }
    InputConnection text = getCurrentInputConnection();
    if (text == null) {
      return;
    }
    CharSequence before = text.getTextBeforeCursor(1, 0);
    boolean after =
        before != null && before.length() > 0 && !Character.isWhitespace(before.charAt(0));
    String letters = braille.type(cell, after);
    if (letters == null) {
      say(getString(R.string.braille_unknown, dots(cell)));
      return;
    }
    if (letters.isEmpty()) {
      return;
    }
    text.beginBatchEdit();
    if (letters.charAt(0) == '\b') {
      text.deleteSurroundingText(1, 0);
      letters = letters.substring(1);
    }
    text.commitText(letters, 1);
    text.endBatchEdit();
  }

  private static String dots(int cell) {
    StringBuilder dots = new StringBuilder();
    for (int i = 0; i < 6; i++) {
      if ((cell & 1 << i) != 0) {
        dots.append(dots.length() > 0 ? " " : "").append(i + 1);
      }
    }
    return dots.toString();
  }

  private void command(int fingers, int direction) {
    InputConnection text = getCurrentInputConnection();
    if (text == null) {
      requestHideSelf(0);
      return;
    }
    braille.reset();
    if (fingers != 1 || direction < 2) {
      better.clear();
    }
    // The same swipes as with VoiceOver. 0 goes to the right, 1 to the left, 2 up and 3 down.
    if (fingers == 1) {
      if (direction == 0) {
        text.commitText(" ", 1);
      } else if (direction == 1) {
        delete(text, 1);
      } else {
        nextBetter(text, direction == 3);
      }
    } else if (fingers == 2) {
      switch (direction) {
        case 0:
          text.commitText("\n", 1);
          say(getString(R.string.new_line));
          break;
        case 1:
          delete(text, lastWord(text));
          break;
        case 3:
          sayText(text);
          break;
        default:
          braille.setArabic(!braille.isArabic());
          Settings.get(this).stored.edit().putBoolean(ARABIC, braille.isArabic()).apply();
          say(language());
          break;
      }
    } else if (fingers == 3 && direction < 2) {
      commands = !commands;
      say(getString(commands ? R.string.braille_commands : R.string.braille_writes));
    } else if (fingers == 3 && direction == 2) {
      enter(text);
    } else {
      leave();
    }
  }

  /** The cells are commands now, the same ones as on a braille display with VoiceOver. */
  private boolean commands;

  private static final java.util.Map<Integer, Gesture> COMMANDS = new java.util.HashMap<>();

  private static void put(String dots, Gesture gesture) {
    COMMANDS.put(Braille.cell(dots), gesture);
  }

  static {
    put("1", Gesture.PREVIOUS);
    put("4", Gesture.NEXT);
    put("123", Gesture.FIRST);
    put("456", Gesture.LAST);
    put("24", Gesture.ITEMS);
    put("124", Gesture.ITEMS);
    put("234", Gesture.STATUS);
    put("46", Gesture.NOTIFICATIONS);
    put("25", Gesture.QUICK_SETTINGS);
    put("12", Gesture.BACK);
    put("125", Gesture.HOME);
    put("36", Gesture.CLICK);
    put("356", Gesture.LONG_CLICK);
    put("3456", Gesture.PAGE_PREVIOUS);
    put("1456", Gesture.PAGE_NEXT);
    put("246", Gesture.PAGE_LEFT);
    put("135", Gesture.PAGE_RIGHT);
    put("34", Gesture.PLACE);
    put("3", Gesture.ROTOR_PREVIOUS);
    put("6", Gesture.ROTOR_NEXT);
    put("23", Gesture.ROTOR_SETTING_BACK);
    put("56", Gesture.ROTOR_SETTING);
    put("1235", Gesture.READ);
    put("2456", Gesture.READ_ALL);
    put("1234", Gesture.PAUSE);
    put("134", Gesture.SILENT);
    put("123456", Gesture.CURTAIN);
    put("156", Gesture.CALL_OR_MEDIA);
    put("12346", Gesture.LABEL);
    put("13", Gesture.PRACTICE);
  }

  private void obey(int cell) {
    InputConnection text = getCurrentInputConnection();
    int edit =
        cell == Braille.cell("14") ? android.R.id.copy
            : cell == Braille.cell("1346") ? android.R.id.cut
                : cell == Braille.cell("1236") ? android.R.id.paste
                    : cell == Braille.cell("2356") ? android.R.id.selectAll
                        : cell == Braille.cell("1356") ? android.R.id.undo
                            : cell == Braille.cell("2346") ? android.R.id.redo : 0;
    if (edit != 0 && text != null) {
      text.performContextMenuAction(edit);
      if (edit == android.R.id.copy) {
        say(getString(R.string.copied));
      }
    } else if (cell == Braille.cell("145") && text != null) {
      delete(text, 1);
    } else if (cell == Braille.cell("15") && text != null) {
      enter(text);
    } else if (COMMANDS.containsKey(cell)) {
      ReaderService.doNow(COMMANDS.get(cell));
    } else {
      say(getString(R.string.braille_no_command, dots(cell)));
    }
  }

  /** The better words for the last one, with the word itself at first, and which one stands there. */
  private final java.util.List<String> better = new java.util.ArrayList<>();

  private int betterNow;

  private void nextBetter(InputConnection text, boolean forward) {
    EditorInfo info = getCurrentInputEditorInfo();
    if (info != null && isPassword(info.inputType)) {
      // It would be read out.
      say(getString(R.string.password));
      return;
    }
    int length = lastWord(text);
    CharSequence before = text.getTextBeforeCursor(200, 0);
    if (length == 0 || before == null || Character.isWhitespace(before.charAt(before.length() - 1))) {
      say(getString(R.string.no_text));
      return;
    }
    String word = before.subSequence(before.length() - length, before.length()).toString();
    if (!better.isEmpty() && better.get(betterNow).equals(word)) {
      betterNow = (betterNow + (forward ? 1 : better.size() - 1)) % better.size();
      text.deleteSurroundingText(length, 0);
      text.commitText(better.get(betterNow), 1);
      say(better.get(betterNow));
      return;
    }
    // The words before it help the spell checker.
    String all = before.toString();
    Spelling.find(this, all, found -> {
      better.clear();
      for (Spelling.Wrong wrong : found == null ? new java.util.ArrayList<Spelling.Wrong>() : found) {
        if (wrong.end == all.length() && !wrong.better.isEmpty()) {
          better.add(word);
          better.addAll(wrong.better);
        }
      }
      betterNow = 0;
      InputConnection now = getCurrentInputConnection();
      if (better.isEmpty() || now == null) {
        say(getString(found == null ? R.string.spelling_missing : R.string.spelling_none));
      } else {
        nextBetter(now, forward);
      }
    });
  }

  private void delete(InputConnection text, int count) {
    CharSequence selected = text.getSelectedText(0);
    if (selected != null && selected.length() > 0) {
      text.commitText("", 1);
      return;
    }
    CharSequence before = text.getTextBeforeCursor(1, 0);
    if (count == 0 || before == null || before.length() == 0) {
      say(getString(R.string.no_text));
      return;
    }
    text.deleteSurroundingText(count, 0);
  }

  private static int lastWord(InputConnection text) {
    CharSequence before = text.getTextBeforeCursor(200, 0);
    if (before == null) {
      return 0;
    }
    int place = before.length();
    while (place > 0 && Character.isWhitespace(before.charAt(place - 1))) {
      place--;
    }
    while (place > 0 && !Character.isWhitespace(before.charAt(place - 1))) {
      place--;
    }
    return before.length() - place;
  }

  private void sayText(InputConnection text) {
    EditorInfo info = getCurrentInputEditorInfo();
    if (info != null && isPassword(info.inputType)) {
      say(getString(R.string.password));
      return;
    }
    CharSequence before = text.getTextBeforeCursor(1000, 0);
    CharSequence after = text.getTextAfterCursor(1000, 0);
    String all = (before == null ? "" : before) + "" + (after == null ? "" : after);
    say(all.trim().isEmpty() ? getString(R.string.empty) : all);
  }

  private static boolean isPassword(int type) {
    int variation = type & InputType.TYPE_MASK_VARIATION;
    if ((type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER) {
      return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
    }
    return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
        || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
  }

  /** A new line, or what the app wants instead, like searching or sending. */
  private void enter(InputConnection text) {
    if (!sendDefaultEditorAction(true)) {
      text.commitText("\n", 1);
    }
  }

  private void leave() {
    if (!ReaderService.usualKeyboard()) {
      ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
          .showInputMethodPicker();
    }
  }

  // ---------------------------------------------------------------- the fingers

  private int turn() {
    if (angle < 0) {
      return 0;
    }
    int picture;
    switch (((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRotation()) {
      case Surface.ROTATION_90:
        picture = 270;
        break;
      case Surface.ROTATION_180:
        picture = 180;
        break;
      case Surface.ROTATION_270:
        picture = 90;
        break;
      default:
        picture = 0;
        break;
    }
    int turned = (angle - picture + 360) % 360;
    return turned > 45 && turned < 135 ? -1 : turned > 225 && turned < 315 ? 1 : 0;
  }

  @SuppressLint("ViewConstructor")
  private final class Pad extends View {

    private static final int MOST = 10;
    private static final long HOLD_MS = 1200;

    private final float[] startX = new float[MOST];
    private final float[] startY = new float[MOST];
    private final float[] endX = new float[MOST];
    private final float[] endY = new float[MOST];
    private final boolean[] used = new boolean[MOST];
    private final Runnable held = this::onHeld;
    private final float swipe;
    private int down;

    /** How far all fingers went together. */
    private double path;
    private boolean done;

    Pad(Context context) {
      super(context);
      setBackgroundColor(Color.BLACK);
      setContentDescription(getString(R.string.braille));
      swipe = getResources().getDisplayMetrics().density * 70;
    }

    @Override
    protected void onMeasure(int width, int height) {
      DisplayMetrics screen = getResources().getDisplayMetrics();
      setMeasuredDimension(MeasureSpec.getSize(width), screen.heightPixels);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
      super.onLayout(changed, left, top, right, bottom);
      if (changed) {
        // The phone was turned, so the fingers lie elsewhere.
        if (getWidth() > 0 && oldWidth != 0 && oldWidth != getWidth()) {
          PLACES.clear();
        }
        oldWidth = getWidth();
        post(this::takeTouches);
      }
    }

    private int oldWidth;

    void takeTouches() {
      if (!isInputViewShown() || getWidth() == 0) {
        return;
      }
      int[] place = new int[2];
      getLocationOnScreen(place);
      Rect area = new Rect(place[0], place[1], place[0] + getWidth(), place[1] + getHeight());
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        setSystemGestureExclusionRects(
            java.util.Collections.singletonList(new Rect(0, 0, getWidth(), getHeight())));
      }
      ReaderService.leaveTouches(new Region(area));
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
      switch (event.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
          java.util.Arrays.fill(used, false);
          down = 0;
          path = 0;
          done = false;
          start(event);
          break;
        case MotionEvent.ACTION_POINTER_DOWN:
          start(event);
          break;
        case MotionEvent.ACTION_MOVE:
          for (int i = 0; i < event.getPointerCount(); i++) {
            int id = event.getPointerId(i);
            if (id < MOST) {
              path += Math.hypot(event.getX(i) - endX[id], event.getY(i) - endY[id]);
            }
            end(event, i);
          }
          break;
        case MotionEvent.ACTION_POINTER_UP:
          end(event, event.getActionIndex());
          removeCallbacks(held);
          break;
        case MotionEvent.ACTION_UP:
          end(event, event.getActionIndex());
          removeCallbacks(held);
          if (!done) {
            onLifted();
          }
          break;
        case MotionEvent.ACTION_CANCEL:
          removeCallbacks(held);
          done = true;
          break;
        default:
          break;
      }
      return true;
    }

    private void start(MotionEvent event) {
      int index = event.getActionIndex();
      int id = event.getPointerId(index);
      if (id >= MOST) {
        return;
      }
      if (!used[id]) {
        used[id] = true;
        down++;
        startX[id] = event.getX(index);
        startY[id] = event.getY(index);
      }
      end(event, index);
      removeCallbacks(held);
      if (event.getPointerCount() == 6) {
        postDelayed(held, HOLD_MS);
      }
    }

    private void end(MotionEvent event, int index) {
      int id = event.getPointerId(index);
      if (id < MOST) {
        endX[id] = event.getX(index);
        endY[id] = event.getY(index);
      }
    }

    private float[] list(float[] all) {
      float[] list = new float[down];
      int count = 0;
      for (int id = 0; id < MOST; id++) {
        if (used[id]) {
          list[count++] = all[id];
        }
      }
      return list;
    }

    private void onHeld() {
      if (down == 6 && PLACES.learn(list(endX), list(endY), turn())) {
        done = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        say(getString(PLACES.isAway() ? R.string.braille_away : R.string.braille_table));
      }
    }

    /** Two fingers that go to and fro, or apart from each other, close it like on the iPhone. */
    private boolean isLeaving(float dx, float dy) {
      float[] fromX = list(startX);
      float[] fromY = list(startY);
      float[] toX = list(endX);
      float[] toY = list(endY);
      float x = toX[0] - fromX[0];
      float y = toY[0] - fromY[0];
      float x2 = toX[1] - fromX[1];
      float y2 = toY[1] - fromY[1];
      boolean against =
          x * x2 + y * y2 < 0 && Math.hypot(x, y) > swipe / 2 && Math.hypot(x2, y2) > swipe / 2;
      return against || path > 5 * swipe && path > 5 * Math.hypot(dx, dy);
    }

    private void onLifted() {
      float dx = 0;
      float dy = 0;
      for (int id = 0; id < MOST; id++) {
        if (used[id]) {
          dx += (endX[id] - startX[id]) / down;
          dy += (endY[id] - startY[id]) / down;
        }
      }
      if (down == 2 && isLeaving(dx, dy)) {
        leave();
        return;
      }
      if (dx * dx + dy * dy > swipe * swipe) {
        command(down, PLACES.direction(dx, dy));
        return;
      }
      if (!PLACES.isReady()) {
        say(getString(R.string.braille_hold));
        return;
      }
      performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
      write(PLACES.cell(list(startX), list(startY)));
    }
  }
}
