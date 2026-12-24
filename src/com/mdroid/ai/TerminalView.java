package com.mdroid.ai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

import java.nio.charset.StandardCharsets;

/**
 * Draws a VtEmulator and turns soft/hardware keyboard input into bytes
 * for the terminal session. Scrollback via touch drag.
 */
public class TerminalView extends View {

    public interface InputListener {
        void onInput(byte[] data);
        void onSizeChanged(int cols, int rows);
    }

    private VtEmulator emulator;
    private InputListener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();
    private float fontSizePx;
    private float charWidth;
    private float lineHeight;
    private int cols = 80;
    private int rows = 24;
    private int scrollOffset = 0; // lines scrolled up from bottom
    private boolean cursorBlinkOn = true;
    public boolean ctrlArmed = false;
    public boolean altArmed = false;
    private float lastTouchY;
    private float touchAccum;
    private long downTime;
    private float downY;

    private final Runnable blinkRunnable = new Runnable() {
        @Override public void run() {
            cursorBlinkOn = !cursorBlinkOn;
            invalidate();
            postDelayed(this, 530);
        }
    };

    public TerminalView(Context ctx) {
        super(ctx);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(VtEmulator.DEFAULT_BG);
        paint.setTypeface(Typeface.MONOSPACE);
        setFontSizeSp(13f);
        emulator = new VtEmulator(cols, rows);
    }

    public VtEmulator getEmulator() { return emulator; }

    public void setEmulator(VtEmulator e) {
        emulator = e;
        scrollOffset = 0;
        invalidate();
    }

    public void setInputListener(InputListener l) { listener = l; }
    public int getCols() { return cols; }
    public int getRows() { return rows; }

    public void setFontSizeSp(float sp) {
        float density = getResources().getDisplayMetrics().scaledDensity;
        fontSizePx = sp * density;
        paint.setTextSize(fontSizePx);
        charWidth = paint.measureText("M");
        Paint.FontMetrics fm = paint.getFontMetrics();
        lineHeight = (fm.descent - fm.ascent) * 1.05f;
        requestLayout();
        updateSize(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        postDelayed(blinkRunnable, 530);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(blinkRunnable);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateSize(w, h);
    }

    private void updateSize(int w, int h) {
        if (w <= 0 || h <= 0 || charWidth <= 0 || lineHeight <= 0) return;
        int newCols = Math.max(10, (int) (w / charWidth));
        int newRows = Math.max(4, (int) (h / lineHeight));
        if (newCols != cols || newRows != rows) {
            cols = newCols;
            rows = newRows;
            emulator.resize(cols, rows);
            if (listener != null) listener.onSizeChanged(cols, rows);
        }
    }

    public void scrollToBottom() {
        if (scrollOffset != 0) {
            scrollOffset = 0;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(VtEmulator.DEFAULT_BG);
        synchronized (emulator) {
            int total = emulator.displayLineCount();
            int start = Math.max(0, total - rows - scrollOffset);
            Paint.FontMetrics fm = paint.getFontMetrics();
            for (int screenRow = 0; screenRow < rows; screenRow++) {
                int lineIdx = start + screenRow;
                if (lineIdx >= total) break;
                VtEmulator.Cell[] row = emulator.displayRow(lineIdx);
                if (row == null) continue;
                float top = screenRow * lineHeight;
                float baseline = top - fm.ascent;
                int maxX = Math.min(cols, row.length);
                for (int x = 0; x < maxX; x++) {
                    VtEmulator.Cell cell = row[x];
                    if (cell.wideContinuation) continue;
                    int fg = cell.fg, bg = cell.bg;
                    if ((cell.flags & VtEmulator.F_REVERSE) != 0) {
                        int t = fg; fg = bg; bg = t;
                    }
                    if ((cell.flags & VtEmulator.F_DIM) != 0) {
                        fg = dim(fg);
                    }
                    int cellCols = (x + 1 < maxX && row[x + 1].wideContinuation) ? 2 : 1;
                    if (bg != VtEmulator.DEFAULT_BG) {
                        bgPaint.setColor(bg);
                        canvas.drawRect(x * charWidth, top,
                                (x + cellCols) * charWidth, top + lineHeight, bgPaint);
                    }
                    if ((cell.flags & VtEmulator.F_INVISIBLE) == 0
                            && cell.text != null && !cell.text.equals(" ")
                            && !cell.text.isEmpty()) {
                        paint.setColor(fg);
                        paint.setFakeBoldText((cell.flags & VtEmulator.F_BOLD) != 0);
                        paint.setTextSkewX((cell.flags & VtEmulator.F_ITALIC) != 0 ? -0.25f : 0f);
                        paint.setUnderlineText((cell.flags & VtEmulator.F_UNDERLINE) != 0);
                        paint.setStrikeThruText((cell.flags & VtEmulator.F_STRIKE) != 0);
                        canvas.drawText(cell.text, x * charWidth, baseline, paint);
                    }
                }
            }
            // Cursor
            if (scrollOffset == 0 && emulator.isCursorVisible() && cursorBlinkOn) {
                int cx = emulator.getCursorX();
                int cy = emulator.getCursorY();
                bgPaint.setColor(0xAAE95420);
                canvas.drawRect(cx * charWidth, cy * lineHeight,
                        (cx + 1) * charWidth, (cy + 1) * lineHeight, bgPaint);
                VtEmulator.Cell[] row = emulator.displayRow(emulator.scrollbackSize() + cy);
                if (row != null && cx < row.length) {
                    VtEmulator.Cell cell = row[cx];
                    if (!cell.wideContinuation && cell.text != null
                            && !cell.text.equals(" ") && !cell.text.isEmpty()) {
                        paint.setColor(0xFF000000);
                        paint.setFakeBoldText(true);
                        paint.setTextSkewX(0f);
                        paint.setUnderlineText(false);
                        paint.setStrikeThruText(false);
                        canvas.drawText(cell.text, cx * charWidth,
                                cy * lineHeight - fm.ascent, paint);
                    }
                }
            }
        }
    }

    private int dim(int color) {
        int r = ((color >> 16) & 0xff) / 2;
        int g = ((color >> 8) & 0xff) / 2;
        int b = (color & 0xff) / 2;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ---------- touch: tap = keyboard, drag = scrollback ----------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchY = event.getY();
                downY = event.getY();
                downTime = System.currentTimeMillis();
                touchAccum = 0;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dy = event.getY() - lastTouchY;
                lastTouchY = event.getY();
                touchAccum += dy;
                int lines = (int) (touchAccum / lineHeight);
                if (lines != 0) {
                    touchAccum -= lines * lineHeight;
                    int maxOffset = emulator.scrollbackSize();
                    scrollOffset = Math.max(0, Math.min(maxOffset, scrollOffset + lines));
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (System.currentTimeMillis() - downTime < 250
                        && Math.abs(event.getY() - downY) < lineHeight) {
                    requestFocus();
                    InputMethodManager imm = (InputMethodManager)
                            getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    // ---------- keyboard input ----------

    @Override
    public boolean onCheckIsTextEditor() { return true; }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        return new BaseInputConnection(this, false) {
            @Override
            public boolean commitText(CharSequence text, int newCursorPosition) {
                sendText(text.toString());
                return true;
            }

            @Override
            public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                for (int i = 0; i < beforeLength; i++) sendBytes(new byte[]{0x7f});
                return true;
            }

            @Override
            public boolean sendKeyEvent(KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    return handleKey(event.getKeyCode(), event);
                }
                return true;
            }
        };
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (handleKey(keyCode, event)) return true;
        return super.onKeyDown(keyCode, event);
    }

    private boolean handleKey(int keyCode, KeyEvent event) {
        boolean ctrl = ctrlArmed || event.isCtrlPressed();
        switch (keyCode) {
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                sendBytes(new byte[]{'\r'}); return true;
            case KeyEvent.KEYCODE_DEL:
                sendBytes(new byte[]{0x7f}); return true;
            case KeyEvent.KEYCODE_FORWARD_DEL:
                sendSequence("\u001b[3~"); return true;
            case KeyEvent.KEYCODE_TAB:
                sendBytes(new byte[]{'\t'}); return true;
            case KeyEvent.KEYCODE_ESCAPE:
                sendBytes(new byte[]{0x1b}); return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                sendSequence(emulator.applicationCursorKeys ? "\u001bOA" : "\u001b[A"); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                sendSequence(emulator.applicationCursorKeys ? "\u001bOB" : "\u001b[B"); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                sendSequence(emulator.applicationCursorKeys ? "\u001bOC" : "\u001b[C"); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                sendSequence(emulator.applicationCursorKeys ? "\u001bOD" : "\u001b[D"); return true;
            case KeyEvent.KEYCODE_MOVE_HOME:
                sendSequence(emulator.applicationCursorKeys ? "\u001bOH" : "\u001b[H"); return true;
            case KeyEvent.KEYCODE_MOVE_END:
                sendSequence(emulator.applicationCursorKeys ? "\u001bOF" : "\u001b[F"); return true;
            case KeyEvent.KEYCODE_PAGE_UP:
                sendSequence("\u001b[5~"); return true;
            case KeyEvent.KEYCODE_PAGE_DOWN:
                sendSequence("\u001b[6~"); return true;
            default:
                int unicode = event.getUnicodeChar(event.getMetaState()
                        & ~(KeyEvent.META_CTRL_MASK | KeyEvent.META_CTRL_LEFT_ON
                        | KeyEvent.META_CTRL_RIGHT_ON));
                if (unicode != 0) {
                    if (ctrl) {
                        int b = ctrlByte((char) unicode);
                        if (b >= 0) { sendBytes(new byte[]{(byte) b}); ctrlArmed = false; return true; }
                    }
                    sendText(new String(Character.toChars(unicode)));
                    return true;
                }
                return false;
        }
    }

    static int ctrlByte(char c) {
        char lower = Character.toLowerCase(c);
        if (lower >= 'a' && lower <= 'z') return lower - 'a' + 1;
        switch (c) {
            case ' ': case '@': return 0;
            case '[': return 0x1b;
            case '\\': return 0x1c;
            case ']': return 0x1d;
            case '^': return 0x1e;
            case '_': case '/': return 0x1f;
            case '?': return 0x7f;
            default: return -1;
        }
    }

    public void sendText(String text) {
        if (text == null || text.isEmpty()) return;
        scrollToBottom();
        if (ctrlArmed && text.length() == 1) {
            int b = ctrlByte(text.charAt(0));
            ctrlArmed = false;
            if (b >= 0) { sendBytes(new byte[]{(byte) b}); return; }
        }
        if (altArmed) {
            altArmed = false;
            sendBytes(("\u001b" + text).getBytes(StandardCharsets.UTF_8));
            return;
        }
        sendBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    public void sendSequence(String seq) {
        scrollToBottom();
        sendBytes(seq.getBytes(StandardCharsets.UTF_8));
    }

    public void sendBytes(byte[] data) {
        scrollToBottom();
        if (listener != null) listener.onInput(data);
    }
}
