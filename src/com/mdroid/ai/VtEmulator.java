package com.mdroid.ai;

import java.util.ArrayList;
import java.util.List;

/**
 * A small VT100/xterm terminal emulator: enough for bash, apt, nano, vim,
 * top, less and friends. Pure Java (no Android imports) so it can be unit
 * tested on a desktop JVM.
 */
public class VtEmulator {

    public static final int DEFAULT_FG = 0xFFD8D8D8;
    public static final int DEFAULT_BG = 0xFF101010;

    public static final int F_BOLD = 1;
    public static final int F_DIM = 2;
    public static final int F_ITALIC = 4;
    public static final int F_UNDERLINE = 8;
    public static final int F_REVERSE = 16;
    public static final int F_INVISIBLE = 32;
    public static final int F_STRIKE = 64;

    private static final int MAX_SCROLLBACK = 1000;

    public static class Cell {
        public String text = " ";
        public int fg = DEFAULT_FG;
        public int bg = DEFAULT_BG;
        public int flags = 0;
        public boolean wideContinuation = false;

        Cell copy() {
            Cell c = new Cell();
            c.text = text; c.fg = fg; c.bg = bg; c.flags = flags;
            c.wideContinuation = wideContinuation;
            return c;
        }
        void reset(int fgColor, int bgColor) {
            text = " "; fg = fgColor; bg = bgColor; flags = 0; wideContinuation = false;
        }
    }

    public interface Listener {
        void onScreenChanged();
        void onTitleChanged(String title);
    }

    private int cols;
    private int rows;
    private Cell[][] screen;
    private Cell[][] altScreen = null;
    private final List<Cell[]> scrollback = new ArrayList<>();

    private int cursorX = 0, cursorY = 0;
    private int savedX = 0, savedY = 0;
    private int altSavedX = 0, altSavedY = 0;
    private int scrollTop = 0, scrollBottom;
    private boolean insertMode = false;
    private boolean autowrap = true;
    private boolean wrapPending = false;
    private boolean cursorVisible = true;
    public boolean applicationCursorKeys = false;
    public boolean bracketedPaste = false;

    private int curFg = DEFAULT_FG, curBg = DEFAULT_BG, curFlags = 0;
    private boolean decGraphicsG0 = false, decGraphicsG1 = false, useG1 = false;

    // Parser state
    private static final int S_GROUND = 0, S_ESC = 1, S_CSI = 2, S_OSC = 3,
            S_CHARSET = 4, S_ESC_INTER = 5;
    private int state = S_GROUND;
    private final StringBuilder csiBuf = new StringBuilder();
    private final StringBuilder oscBuf = new StringBuilder();
    private char charsetTarget = 0;
    private boolean oscEscPending = false;

    private Listener listener;
    private String title = "";

    public VtEmulator(int cols, int rows) {
        this.cols = Math.max(10, cols);
        this.rows = Math.max(4, rows);
        this.scrollBottom = this.rows - 1;
        this.screen = newGrid(this.cols, this.rows);
    }

    public void setListener(Listener l) { listener = l; }
    public int getCols() { return cols; }
    public int getRows() { return rows; }
    public int getCursorX() { return cursorX; }
    public int getCursorY() { return cursorY; }
    public boolean isCursorVisible() { return cursorVisible; }
    public String getTitle() { return title; }
    public int scrollbackSize() { return scrollback.size(); }

    private Cell[][] newGrid(int c, int r) {
        Cell[][] g = new Cell[r][];
        for (int y = 0; y < r; y++) g[y] = newRow(c);
        return g;
    }

    private Cell[] newRow(int c) {
        Cell[] row = new Cell[c];
        for (int x = 0; x < c; x++) row[x] = new Cell();
        return row;
    }

    /** Row for display: index 0 = oldest scrollback line. */
    public synchronized Cell[] displayRow(int index) {
        if (index < scrollback.size()) return scrollback.get(index);
        int y = index - scrollback.size();
        if (y < 0 || y >= rows) return null;
        return screen[y];
    }

    public synchronized int displayLineCount() {
        return scrollback.size() + rows;
    }

    public synchronized void resize(int newCols, int newRows) {
        newCols = Math.max(10, newCols);
        newRows = Math.max(4, newRows);
        if (newCols == cols && newRows == rows) return;
        screen = resized(screen, newCols, newRows);
        if (altScreen != null) altScreen = resized(altScreen, newCols, newRows);
        cols = newCols;
        rows = newRows;
        scrollTop = 0;
        scrollBottom = rows - 1;
        cursorX = Math.min(cursorX, cols - 1);
        cursorY = Math.min(cursorY, rows - 1);
        wrapPending = false;
        notifyChanged();
    }

    private Cell[][] resized(Cell[][] old, int c, int r) {
        Cell[][] g = newGrid(c, r);
        for (int y = 0; y < Math.min(r, old.length); y++) {
            for (int x = 0; x < Math.min(c, old[y].length); x++) {
                g[y][x] = old[y][x].copy();
            }
        }
        return g;
    }

    // ---------- input ----------

    public synchronized void feed(String s) {
        int i = 0;
        while (i < s.length()) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            process(cp);
        }
        notifyChanged();
    }

    private void notifyChanged() {
        if (listener != null) listener.onScreenChanged();
    }

    private void process(int cp) {
        switch (state) {
            case S_GROUND: ground(cp); break;
            case S_ESC: escape(cp); break;
            case S_CSI:
                if (cp >= 0x40 && cp <= 0x7e) {
                    handleCsi((char) cp);
                    state = S_GROUND;
                } else if (cp < 0x20) {
                    ground(cp);
                } else {
                    csiBuf.appendCodePoint(cp);
                }
                break;
            case S_OSC:
                if (oscEscPending) {
                    oscEscPending = false;
                    if (cp == '\\') { handleOsc(); state = S_GROUND; }
                    else { oscBuf.append('\u001b'); oscBuf.appendCodePoint(cp); }
                } else if (cp == 0x07) {
                    handleOsc(); state = S_GROUND;
                } else if (cp == 0x1b) {
                    oscEscPending = true;
                } else {
                    oscBuf.appendCodePoint(cp);
                }
                break;
            case S_CHARSET: {
                boolean dec = (cp == '0');
                if (charsetTarget == '(') decGraphicsG0 = dec;
                else if (charsetTarget == ')') decGraphicsG1 = dec;
                state = S_GROUND;
                break;
            }
            case S_ESC_INTER:
                state = S_GROUND;
                break;
            default:
                state = S_GROUND;
        }
    }

    private void ground(int cp) {
        switch (cp) {
            case 0x1b: state = S_ESC; return;
            case '\r': cursorX = 0; wrapPending = false; return;
            case '\n': case 0x0b: case 0x0c: lineFeed(); return;
            case '\b': cursorX = Math.max(0, cursorX - 1); wrapPending = false; return;
            case '\t': {
                int next = ((cursorX / 8) + 1) * 8;
                cursorX = Math.min(next, cols - 1);
                wrapPending = false;
                return;
            }
            case 0x07: return; // bell
            case 0x0e: useG1 = true; return;
            case 0x0f: useG1 = false; return;
            case 0x00: return;
            default:
                if (cp < 0x20 || cp == 0x7f) return;
                putChar(cp);
        }
    }

    private void escape(int cp) {
        state = S_GROUND;
        switch (cp) {
            case '[': csiBuf.setLength(0); state = S_CSI; break;
            case ']': oscBuf.setLength(0); oscEscPending = false; state = S_OSC; break;
            case '(': case ')': case '*': case '+':
                charsetTarget = (char) cp; state = S_CHARSET; break;
            case '7': savedX = cursorX; savedY = cursorY; break;
            case '8': cursorX = Math.min(savedX, cols - 1); cursorY = Math.min(savedY, rows - 1); break;
            case 'D': lineFeed(); break;
            case 'E': cursorX = 0; lineFeed(); break;
            case 'M': reverseIndex(); break;
            case 'c': resetAll(); break;
            case '=': case '>': break; // keypad modes
            case '#': case '%': state = S_ESC_INTER; break;
            default: break;
        }
    }

    private void resetAll() {
        screen = newGrid(cols, rows);
        altScreen = null;
        cursorX = cursorY = 0;
        scrollTop = 0; scrollBottom = rows - 1;
        curFg = DEFAULT_FG; curBg = DEFAULT_BG; curFlags = 0;
        insertMode = false; wrapPending = false; cursorVisible = true;
        applicationCursorKeys = false; bracketedPaste = false;
        decGraphicsG0 = decGraphicsG1 = useG1 = false;
    }

    private void lineFeed() {
        wrapPending = false;
        if (cursorY == scrollBottom) {
            scrollUp(scrollTop, scrollBottom, 1);
        } else if (cursorY < rows - 1) {
            cursorY++;
        }
    }

    private void reverseIndex() {
        wrapPending = false;
        if (cursorY == scrollTop) {
            scrollDown(scrollTop, scrollBottom, 1);
        } else if (cursorY > 0) {
            cursorY--;
        }
    }

    private void scrollUp(int top, int bottom, int n) {
        n = Math.min(n, bottom - top + 1);
        for (int i = 0; i < n; i++) {
            if (altScreen == null && top == 0) {
                Cell[] gone = screen[top];
                Cell[] copy = new Cell[gone.length];
                for (int x = 0; x < gone.length; x++) copy[x] = gone[x].copy();
                scrollback.add(copy);
                while (scrollback.size() > MAX_SCROLLBACK) scrollback.remove(0);
            }
            System.arraycopy(screen, top + 1, screen, top, bottom - top);
            screen[bottom] = newRow(cols);
        }
    }

    private void scrollDown(int top, int bottom, int n) {
        n = Math.min(n, bottom - top + 1);
        for (int i = 0; i < n; i++) {
            System.arraycopy(screen, top, screen, top + 1, bottom - top);
            screen[top] = newRow(cols);
        }
    }

    private static final String DEC_GRAPHICS =
            "◆▒␉␌␍␊°±␤␋┘┐┌└┼⎺⎻─⎼⎽├┤┴┬│≤≥π≠£·";

    private void putChar(int cp) {
        if ((useG1 ? decGraphicsG1 : decGraphicsG0) && cp >= 0x60 && cp <= 0x7e) {
            String mapped = DEC_GRAPHICS.substring(cp - 0x60, cp - 0x60 + 1);
            cp = mapped.codePointAt(0);
        }
        int width = charWidth(cp);
        if (width == 0) {
            // Combining mark: attach to previous cell if possible.
            int px = wrapPending ? cols - 1 : cursorX - 1;
            if (px >= 0 && px < cols) {
                Cell prev = screen[cursorY][px];
                if (!prev.wideContinuation) prev.text += new String(Character.toChars(cp));
            }
            return;
        }
        if (wrapPending) {
            if (autowrap) {
                cursorX = 0;
                lineFeed();
            }
            wrapPending = false;
        }
        if (cursorX + width > cols) {
            if (autowrap) {
                cursorX = 0;
                lineFeed();
            } else {
                cursorX = cols - width;
            }
        }
        if (insertMode) insertChars(width);
        Cell cell = screen[cursorY][cursorX];
        cell.text = new String(Character.toChars(cp));
        cell.fg = curFg; cell.bg = curBg; cell.flags = curFlags;
        cell.wideContinuation = false;
        if (width == 2 && cursorX + 1 < cols) {
            Cell cont = screen[cursorY][cursorX + 1];
            cont.text = "";
            cont.fg = curFg; cont.bg = curBg; cont.flags = curFlags;
            cont.wideContinuation = true;
        }
        cursorX += width;
        if (cursorX >= cols) {
            cursorX = cols - 1;
            wrapPending = true;
        }
    }

    static int charWidth(int cp) {
        if (cp == 0) return 0;
        if (cp < 0x20 || (cp >= 0x7f && cp < 0xa0)) return 0;
        if (cp >= 0x300 && cp <= 0x36f) return 0; // combining diacritics
        if ((cp >= 0x1100 && cp <= 0x115f) || (cp >= 0x2e80 && cp <= 0xa4cf)
                || (cp >= 0xac00 && cp <= 0xd7a3) || (cp >= 0xf900 && cp <= 0xfaff)
                || (cp >= 0xfe30 && cp <= 0xfe6f) || (cp >= 0xff00 && cp <= 0xff60)
                || (cp >= 0x1f300 && cp <= 0x1f9ff) || (cp >= 0x20000 && cp <= 0x3fffd)) {
            return 2;
        }
        return 1;
    }

    private void insertChars(int n) {
        Cell[] row = screen[cursorY];
        n = Math.min(n, cols - cursorX);
        System.arraycopy(row, cursorX, row, cursorX + n, cols - cursorX - n);
        for (int i = 0; i < n; i++) {
            row[cursorX + i] = new Cell();
            row[cursorX + i].reset(curFg, curBg);
        }
    }

    private void deleteChars(int n) {
        Cell[] row = screen[cursorY];
        n = Math.min(n, cols - cursorX);
        System.arraycopy(row, cursorX + n, row, cursorX, cols - cursorX - n);
        for (int i = cols - n; i < cols; i++) {
            row[i] = new Cell();
            row[i].reset(curFg, curBg);
        }
    }

    private void eraseRange(int y, int fromX, int toX) {
        if (y < 0 || y >= rows) return;
        for (int x = Math.max(0, fromX); x <= Math.min(cols - 1, toX); x++) {
            screen[y][x].reset(DEFAULT_FG, curBg);
        }
    }

    // ---------- CSI / OSC ----------

    private int[] parseParams(String s, boolean[] privOut) {
        String t = s;
        privOut[0] = t.startsWith("?");
        if (privOut[0]) t = t.substring(1);
        // Strip intermediate bytes (space, !, ", ', $, etc.)
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if ((c >= '0' && c <= '9') || c == ';' || c == ':') clean.append(c);
        }
        t = clean.toString();
        if (t.isEmpty()) return new int[0];
        String[] parts = t.split(";", -1);
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            int colon = p.indexOf(':');
            if (colon >= 0) p = p.substring(0, colon);
            try { out[i] = p.isEmpty() ? -1 : Integer.parseInt(p); }
            catch (NumberFormatException e) { out[i] = -1; }
        }
        return out;
    }

    private int param(int[] p, int idx, int def) {
        if (idx >= p.length || p[idx] <= 0) return def;
        return p[idx];
    }

    private void handleCsi(char fin) {
        boolean[] priv = new boolean[1];
        int[] p = parseParams(csiBuf.toString(), priv);
        int n = param(p, 0, 1);
        switch (fin) {
            case 'A': cursorY = Math.max(0, cursorY - n); wrapPending = false; break;
            case 'B': case 'e': cursorY = Math.min(rows - 1, cursorY + n); wrapPending = false; break;
            case 'C': case 'a': cursorX = Math.min(cols - 1, cursorX + n); wrapPending = false; break;
            case 'D': cursorX = Math.max(0, cursorX - n); wrapPending = false; break;
            case 'E': cursorY = Math.min(rows - 1, cursorY + n); cursorX = 0; break;
            case 'F': cursorY = Math.max(0, cursorY - n); cursorX = 0; break;
            case 'G': case '`': cursorX = Math.min(cols - 1, n - 1); break;
            case 'd': cursorY = Math.min(rows - 1, n - 1); break;
            case 'H': case 'f':
                cursorY = Math.min(rows - 1, param(p, 0, 1) - 1);
                cursorX = Math.min(cols - 1, param(p, 1, 1) - 1);
                wrapPending = false;
                break;
            case 'I': for (int i = 0; i < n; i++) ground('\t'); break;
            case 'J': {
                int mode = p.length > 0 && p[0] >= 0 ? p[0] : 0;
                if (mode == 0) {
                    eraseRange(cursorY, cursorX, cols - 1);
                    for (int y = cursorY + 1; y < rows; y++) eraseRange(y, 0, cols - 1);
                } else if (mode == 1) {
                    for (int y = 0; y < cursorY; y++) eraseRange(y, 0, cols - 1);
                    eraseRange(cursorY, 0, cursorX);
                } else if (mode == 2 || mode == 3) {
                    for (int y = 0; y < rows; y++) eraseRange(y, 0, cols - 1);
                    if (mode == 3) scrollback.clear();
                }
                break;
            }
            case 'K': {
                int mode = p.length > 0 && p[0] >= 0 ? p[0] : 0;
                if (mode == 0) eraseRange(cursorY, cursorX, cols - 1);
                else if (mode == 1) eraseRange(cursorY, 0, cursorX);
                else eraseRange(cursorY, 0, cols - 1);
                break;
            }
            case 'L':
                if (cursorY >= scrollTop && cursorY <= scrollBottom)
                    scrollDown(cursorY, scrollBottom, n);
                break;
            case 'M':
                if (cursorY >= scrollTop && cursorY <= scrollBottom)
                    scrollUp(cursorY, scrollBottom, n);
                break;
            case 'P': deleteChars(n); break;
            case '@': insertChars(n); break;
            case 'X': eraseRange(cursorY, cursorX, cursorX + n - 1); break;
            case 'S': scrollUp(scrollTop, scrollBottom, n); break;
            case 'T': scrollDown(scrollTop, scrollBottom, n); break;
            case 'Z': cursorX = Math.max(0, ((cursorX - 1) / 8) * 8); break;
            case 'b': break; // repeat char: rare, ignore
            case 'c': break; // device attributes: host does not reply
            case 'g': break;
            case 'h': setMode(p, priv[0], true); break;
            case 'l': setMode(p, priv[0], false); break;
            case 'm': handleSgr(p); break;
            case 'n': break;
            case 'q': break; // cursor style
            case 'r':
                scrollTop = Math.min(rows - 1, param(p, 0, 1) - 1);
                scrollBottom = Math.min(rows - 1, param(p, 1, rows) - 1);
                if (scrollBottom < scrollTop) { scrollTop = 0; scrollBottom = rows - 1; }
                cursorX = 0; cursorY = 0;
                break;
            case 's': savedX = cursorX; savedY = cursorY; break;
            case 'u': cursorX = Math.min(savedX, cols - 1); cursorY = Math.min(savedY, rows - 1); break;
            default: break;
        }
    }

    private void setMode(int[] p, boolean priv, boolean on) {
        for (int mode : p) {
            if (mode < 0) continue;
            if (!priv) {
                if (mode == 4) insertMode = on;
                else if (mode == 20) { /* newline mode */ }
                continue;
            }
            switch (mode) {
                case 1: applicationCursorKeys = on; break;
                case 7: autowrap = on; break;
                case 12: break;
                case 25: cursorVisible = on; break;
                case 47: case 1047:
                    if (on) enterAlt(false); else exitAlt(false);
                    break;
                case 1048:
                    if (on) { savedX = cursorX; savedY = cursorY; }
                    else { cursorX = Math.min(savedX, cols - 1); cursorY = Math.min(savedY, rows - 1); }
                    break;
                case 1049:
                    if (on) enterAlt(true); else exitAlt(true);
                    break;
                case 2004: bracketedPaste = on; break;
                default: break;
            }
        }
    }

    private void enterAlt(boolean saveCursor) {
        if (altScreen != null) return;
        if (saveCursor) { altSavedX = cursorX; altSavedY = cursorY; }
        altScreen = screen;
        screen = newGrid(cols, rows);
        cursorX = 0; cursorY = 0;
        scrollTop = 0; scrollBottom = rows - 1;
    }

    private void exitAlt(boolean restoreCursor) {
        if (altScreen == null) return;
        screen = altScreen;
        altScreen = null;
        if (restoreCursor) {
            cursorX = Math.min(altSavedX, cols - 1);
            cursorY = Math.min(altSavedY, rows - 1);
        }
        scrollTop = 0; scrollBottom = rows - 1;
    }

    private void handleOsc() {
        String s = oscBuf.toString();
        int semi = s.indexOf(';');
        if (semi > 0) {
            String code = s.substring(0, semi);
            if (code.equals("0") || code.equals("1") || code.equals("2")) {
                title = s.substring(semi + 1);
                if (listener != null) listener.onTitleChanged(title);
            }
        }
    }

    private static final int[] PALETTE16 = {
            0xFF000000, 0xFFCD0000, 0xFF00CD00, 0xFFCDCD00,
            0xFF0000EE, 0xFFCD00CD, 0xFF00CDCD, 0xFFE5E5E5,
            0xFF7F7F7F, 0xFFFF0000, 0xFF00FF00, 0xFFFFFF00,
            0xFF5C5CFF, 0xFFFF00FF, 0xFF00FFFF, 0xFFFFFFFF
    };

    static int palette256(int idx) {
        idx = Math.max(0, Math.min(255, idx));
        if (idx < 16) return PALETTE16[idx];
        if (idx >= 232) {
            int v = 8 + (idx - 232) * 10;
            return 0xFF000000 | (v << 16) | (v << 8) | v;
        }
        int n = idx - 16;
        int r = n / 36, g = (n % 36) / 6, b = n % 6;
        int[] levels = {0, 95, 135, 175, 215, 255};
        return 0xFF000000 | (levels[r] << 16) | (levels[g] << 8) | levels[b];
    }

    private void handleSgr(int[] p) {
        if (p.length == 0) p = new int[]{0};
        for (int i = 0; i < p.length; i++) {
            int code = p[i] < 0 ? 0 : p[i];
            switch (code) {
                case 0: curFg = DEFAULT_FG; curBg = DEFAULT_BG; curFlags = 0; break;
                case 1: curFlags |= F_BOLD; break;
                case 2: curFlags |= F_DIM; break;
                case 3: curFlags |= F_ITALIC; break;
                case 4: curFlags |= F_UNDERLINE; break;
                case 5: case 6: break;
                case 7: curFlags |= F_REVERSE; break;
                case 8: curFlags |= F_INVISIBLE; break;
                case 9: curFlags |= F_STRIKE; break;
                case 21: case 22: curFlags &= ~(F_BOLD | F_DIM); break;
                case 23: curFlags &= ~F_ITALIC; break;
                case 24: curFlags &= ~F_UNDERLINE; break;
                case 27: curFlags &= ~F_REVERSE; break;
                case 28: curFlags &= ~F_INVISIBLE; break;
                case 29: curFlags &= ~F_STRIKE; break;
                case 39: curFg = DEFAULT_FG; break;
                case 49: curBg = DEFAULT_BG; break;
                case 38: case 48: {
                    boolean isFg = code == 38;
                    if (i + 2 < p.length && p[i + 1] == 5) {
                        int color = palette256(Math.max(0, p[i + 2]));
                        if (isFg) curFg = color; else curBg = color;
                        i += 2;
                    } else if (i + 4 < p.length && p[i + 1] == 2) {
                        int r = clamp255(p[i + 2]), g = clamp255(p[i + 3]), b = clamp255(p[i + 4]);
                        int color = 0xFF000000 | (r << 16) | (g << 8) | b;
                        if (isFg) curFg = color; else curBg = color;
                        i += 4;
                    }
                    break;
                }
                default:
                    if (code >= 30 && code <= 37) curFg = PALETTE16[code - 30];
                    else if (code >= 40 && code <= 47) curBg = PALETTE16[code - 40];
                    else if (code >= 90 && code <= 97) curFg = PALETTE16[code - 90 + 8];
                    else if (code >= 100 && code <= 107) curBg = PALETTE16[code - 100 + 8];
                    break;
            }
        }
    }

    private int clamp255(int v) { return Math.max(0, Math.min(255, v)); }

    /** Plain-text snapshot of the visible screen (for tests / debugging). */
    public synchronized String screenText() {
        StringBuilder sb = new StringBuilder();
        for (int y = 0; y < rows; y++) {
            StringBuilder line = new StringBuilder();
            for (int x = 0; x < cols; x++) {
                Cell c = screen[y][x];
                if (!c.wideContinuation) line.append(c.text);
            }
            sb.append(line.toString().replaceAll("\\s+$", ""));
            if (y < rows - 1) sb.append('\n');
        }
        return sb.toString();
    }
}
