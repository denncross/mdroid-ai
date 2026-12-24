package com.mdroid.ai;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.content.Context;

/** Mdroid AI's own modern line icons, drawn in code.
 *  One consistent stroke style replaces emoji icons app-wide. */
final class Icons {
    private Icons() { }

    static String nameFor(String emoji) {
        if (emoji == null) return "node";
        // Callers may pass an icon NAME directly ("menu", "mic",
        // "sliders", "squareplus"). v0.2 shell did that, but this
        // method only matched emoji glyphs, so every lookup fell
        // through to the default white "dot" on the phone.
        // Accept known names as-is.
        if (isIconName(emoji)) return emoji;
        switch (emoji) {
            case "🐧": return "terminal";
            case "🤖": return "bot";
            case "🌐": return "globe";
            case "📱": return "phone";
            case "⚙": return "gear";
            case "♻": return "recycle";
            case "🎙": case "🎤": return "mic";
            case "🛠": return "wrench";
            case "🔌": return "plug";
            case "📚": return "book";
            case "💾": return "save";
            case "🔔": return "bell";
            case "ℹ": return "info";
            case "☰": return "menu";
            case "✏": return "pencil";
            case "🗑": return "trash";
            case "+": case "✚": return "plus";
            case "📁": return "folder";
            case "📎": return "paperclip";
            case "🗨": case "💬": return "chat";
            case "🔀": return "switch";
            case "↑": return "send";
            case "■": return "stop";
            case "📊": return "chart";
            case "🌡": return "thermo";
            case "🔁": return "retry";
            case "✅": case "🛡": return "shield";
            case "⏱": return "clock";
            case "🔤": return "text";
            case "⌨": return "keyboard";
            case "🔗": return "link";
            case "📦": return "package";
            case "🧠": return "memory";
            case "🧰": return "wrench";
            case "📌": return "pin";
            case "⧉": return "copy";
            case "↗": return "share";
            case "🔍": return "search";
            case "📷": return "camera";
            case "🔊": return "speaker";
            case "🖼": return "image";
            case "↻": return "retry";
            case "👥": return "team";
            case "📅": return "calendar";
            case "💰": return "coin";
            case "▶": return "play";
            case "🎨": return "palette";
            case "🐛": return "bug";
            case "🧩": return "puzzle";
            case "◫": return "split";
            case "☁": return "cloud";
            case "🔑": return "key";
            case "💽": return "storage";
            case "⬇": return "download";
            case "</>": return "code";
            case "👁": return "eye";
            case "🎚": return "sliders";
            case "📄": return "file";
            case "💻": case "🖥": return "code";
            case "🎬": return "video";
            case "🧪": return "flask";
            case "📥": return "download";
            case "🔄": case "⟳": return "retry";
            case "➕": case "＋": return "plus";
            case "📂": return "folder";
            case "🎵": return "speaker";
            case "🙈": return "eye";
            case "⚠": return "warning";
            case "⬆": return "send";
            case "✦": return "star";
            case "✓": case "✔": return "check";
            case "✕": case "✗": return "close";
            case "←": return "back";
            case "●": case "○": return "node";
            default: return "node";
        }
    }

    private static boolean isIconName(String s) {
        switch (s) {
            case "warning": case "terminal": case "bot":
            case "globe": case "phone": case "gear":
            case "recycle": case "mic": case "wrench":
            case "plug": case "book": case "save": case "bell":
            case "info": case "menu": case "pencil": case "trash":
            case "plus": case "folder": case "chat": case "send":
            case "stop": case "switch": case "chart":
            case "thermo": case "retry": case "shield":
            case "clock": case "text": case "keyboard":
            case "link": case "package": case "pin": case "copy":
            case "share": case "search": case "camera":
            case "speaker": case "image": case "team":
            case "calendar": case "memory": case "coin":
            case "play": case "palette": case "bug":
            case "puzzle": case "split": case "cloud":
            case "key": case "storage": case "download":
            case "code": case "eye": case "sliders": case "file":
            case "paperclip": case "squareplus": case "check":
            case "close": case "back": case "flask":
            case "video": case "star": case "node":
                return true;
            default:
                return false;
        }
    }

    static Bitmap bitmap(String name, int sizePx, int color) {
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx,
                Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(sizePx * 0.075f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        float u = sizePx / 24f;
        Path path = new Path();
        switch (name) {
            case "warning":
                path.moveTo(12*u,3.5f*u);
                path.lineTo(21*u,20*u);
                path.lineTo(3*u,20*u);
                path.close();
                c.drawPath(path,p);
                c.drawLine(12*u,10*u,12*u,14.5f*u,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12*u,17.3f*u,1.1f*u,p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case "terminal":
                c.drawRoundRect(new RectF(3*u,4*u,21*u,20*u),
                        3*u, 3*u, p);
                path.moveTo(7*u,9*u); path.lineTo(10.5f*u,12*u);
                path.lineTo(7*u,15*u);
                c.drawPath(path, p);
                c.drawLine(13*u,15.5f*u,17*u,15.5f*u,p);
                break;
            case "bot":
                c.drawRoundRect(new RectF(4*u,8*u,20*u,20*u),
                        4*u,4*u,p);
                c.drawLine(12*u,8*u,12*u,4.5f*u,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12*u,3.8f*u,1.3f*u,p);
                c.drawCircle(9*u,13*u,1.4f*u,p);
                c.drawCircle(15*u,13*u,1.4f*u,p);
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(9.5f*u,16.8f*u,14.5f*u,16.8f*u,p);
                break;
            case "globe":
                c.drawCircle(12*u,12*u,8.5f*u,p);
                c.drawLine(3.5f*u,12*u,20.5f*u,12*u,p);
                c.drawOval(new RectF(8*u,3.5f*u,16*u,20.5f*u),p);
                break;
            case "phone":
                c.drawRoundRect(new RectF(7*u,2.5f*u,17*u,21.5f*u),
                        2.5f*u,2.5f*u,p);
                c.drawLine(10.5f*u,18.5f*u,13.5f*u,18.5f*u,p);
                break;
            case "gear":
                c.drawCircle(12*u,12*u,3.2f*u,p);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    c.drawLine((float)(12+6.2*Math.cos(a))*u,
                            (float)(12+6.2*Math.sin(a))*u,
                            (float)(12+8.6*Math.cos(a))*u,
                            (float)(12+8.6*Math.sin(a))*u,p);
                }
                break;
            case "recycle":
                c.drawArc(new RectF(5*u,5*u,19*u,19*u),
                        -60, 260, false, p);
                path.moveTo(17.5f*u,3.8f*u); path.lineTo(19.2f*u,7*u);
                path.lineTo(15.8f*u,7.2f*u);
                c.drawPath(path,p);
                break;
            case "mic":
                c.drawRoundRect(new RectF(9*u,2.5f*u,15*u,14*u),
                        3*u,3*u,p);
                c.drawArc(new RectF(5.5f*u,7*u,18.5f*u,18*u),
                        0,180,false,p);
                c.drawLine(12*u,18*u,12*u,21.5f*u,p);
                break;
            case "wrench":
                path.moveTo(14.5f*u,4*u);
                path.lineTo(18*u,7.5f*u);
                path.lineTo(15.5f*u,10*u);
                path.lineTo(18.5f*u,13*u);
                path.lineTo(10*u,21.5f*u);
                path.lineTo(5.5f*u,17*u);
                path.lineTo(14*u,8.5f*u);
                path.lineTo(11*u,5.5f*u);
                path.close();
                c.drawPath(path,p);
                break;
            case "plug":
                c.drawLine(9*u,3*u,9*u,8*u,p);
                c.drawLine(15*u,3*u,15*u,8*u,p);
                path.moveTo(6*u,8*u); path.lineTo(18*u,8*u);
                path.lineTo(18*u,12*u);
                path.cubicTo(18*u,16*u,15*u,17*u,12*u,17*u);
                path.cubicTo(9*u,17*u,6*u,16*u,6*u,12*u);
                path.close(); c.drawPath(path,p);
                c.drawLine(12*u,17*u,12*u,21*u,p);
                break;
            case "book":
                path.moveTo(12*u,6*u);
                path.cubicTo(9*u,4*u,5.5f*u,4*u,4*u,4.5f*u);
                path.lineTo(4*u,19*u);
                path.cubicTo(5.5f*u,18.5f*u,9*u,18.5f*u,12*u,20*u);
                path.cubicTo(15*u,18.5f*u,18.5f*u,18.5f*u,20*u,19*u);
                path.lineTo(20*u,4.5f*u);
                path.cubicTo(18.5f*u,4*u,15*u,4*u,12*u,6*u);
                c.drawPath(path,p);
                c.drawLine(12*u,6*u,12*u,20*u,p);
                break;
            case "save":
                path.moveTo(5*u,3.5f*u); path.lineTo(16*u,3.5f*u);
                path.lineTo(20*u,7.5f*u); path.lineTo(20*u,20.5f*u);
                path.lineTo(5*u,20.5f*u); path.close();
                c.drawPath(path,p);
                c.drawRect(new RectF(8*u,3.5f*u,15*u,9*u),p);
                c.drawRect(new RectF(8*u,14*u,16*u,20.5f*u),p);
                break;
            case "bell":
                path.moveTo(6*u,16*u);
                path.cubicTo(6*u,10*u,8*u,5*u,12*u,5*u);
                path.cubicTo(16*u,5*u,18*u,10*u,18*u,16*u);
                path.lineTo(19.5f*u,18.5f*u);
                path.lineTo(4.5f*u,18.5f*u); path.close();
                c.drawPath(path,p);
                c.drawArc(new RectF(9.5f*u,18.5f*u,14.5f*u,22*u),
                        0,180,false,p);
                break;
            case "info":
                c.drawCircle(12*u,12*u,8.5f*u,p);
                c.drawLine(12*u,11*u,12*u,16.5f*u,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12*u,7.8f*u,1.3f*u,p);
                break;
            case "menu":
                c.drawLine(4.5f*u,7*u,19.5f*u,7*u,p);
                c.drawLine(4.5f*u,12*u,19.5f*u,12*u,p);
                c.drawLine(4.5f*u,17*u,19.5f*u,17*u,p);
                break;
            case "pencil":
                path.moveTo(4*u,20*u); path.lineTo(5*u,15.5f*u);
                path.lineTo(16.5f*u,4*u); path.lineTo(20*u,7.5f*u);
                path.lineTo(8.5f*u,19*u); path.close();
                c.drawPath(path,p);
                c.drawLine(14.5f*u,6*u,18*u,9.5f*u,p);
                break;
            case "trash":
                c.drawLine(4*u,6.5f*u,20*u,6.5f*u,p);
                path.moveTo(6.5f*u,6.5f*u); path.lineTo(7.5f*u,20*u);
                path.lineTo(16.5f*u,20*u); path.lineTo(17.5f*u,6.5f*u);
                c.drawPath(path,p);
                c.drawLine(9.5f*u,6.5f*u,9.5f*u,4*u,p);
                c.drawLine(14.5f*u,6.5f*u,14.5f*u,4*u,p);
                c.drawLine(9.5f*u,4*u,14.5f*u,4*u,p);
                c.drawLine(10*u,10.5f*u,10.4f*u,16.5f*u,p);
                c.drawLine(14*u,10.5f*u,13.6f*u,16.5f*u,p);
                break;
            case "plus":
                c.drawLine(12*u,5*u,12*u,19*u,p);
                c.drawLine(5*u,12*u,19*u,12*u,p);
                break;
            case "folder":
                path.moveTo(3.5f*u,6*u); path.lineTo(9.5f*u,6*u);
                path.lineTo(11.5f*u,8.5f*u); path.lineTo(20.5f*u,8.5f*u);
                path.lineTo(20.5f*u,18*u); path.lineTo(3.5f*u,18*u);
                path.close(); c.drawPath(path,p);
                break;
            case "chat":
                path.moveTo(4*u,5*u); path.lineTo(20*u,5*u);
                path.lineTo(20*u,16*u); path.lineTo(11*u,16*u);
                path.lineTo(6*u,20*u); path.lineTo(6*u,16*u);
                path.lineTo(4*u,16*u); path.close();
                c.drawPath(path,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(8.5f*u,10.5f*u,1.2f*u,p);
                c.drawCircle(12*u,10.5f*u,1.2f*u,p);
                c.drawCircle(15.5f*u,10.5f*u,1.2f*u,p);
                break;
            case "send":
                c.drawLine(12*u,19*u,12*u,5.5f*u,p);
                path.moveTo(6*u,11*u); path.lineTo(12*u,5*u);
                path.lineTo(18*u,11*u); c.drawPath(path,p);
                break;
            case "stop":
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(7*u,7*u,17*u,17*u),
                        2*u,2*u,p);
                break;
            case "switch":
                c.drawLine(4.5f*u,8*u,16*u,8*u,p);
                path.moveTo(13*u,4.5f*u);
                path.lineTo(17.5f*u,8*u);
                path.lineTo(13*u,11.5f*u);
                c.drawPath(path,p);
                path.reset();
                c.drawLine(19.5f*u,16*u,8*u,16*u,p);
                path.moveTo(11*u,12.5f*u);
                path.lineTo(6.5f*u,16*u);
                path.lineTo(11*u,19.5f*u);
                c.drawPath(path,p);
                break;
            case "chart":
                c.drawLine(4*u,4*u,4*u,20*u,p);
                c.drawLine(4*u,20*u,20.5f*u,20*u,p);
                c.drawLine(8*u,20*u,8*u,13*u,p);
                c.drawLine(12.5f*u,20*u,12.5f*u,8*u,p);
                c.drawLine(17*u,20*u,17*u,16*u,p);
                break;
            case "thermo":
                c.drawRoundRect(new RectF(10*u,3*u,14*u,16*u),
                        2*u,2*u,p);
                c.drawCircle(12*u,18*u,3.4f*u,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12*u,18*u,1.6f*u,p);
                c.drawRect(new RectF(11.2f*u,9*u,12.8f*u,17*u),p);
                break;
            case "retry":
                c.drawArc(new RectF(5*u,5*u,19*u,19*u),
                        -50, 280, false, p);
                path.moveTo(18.6f*u,3.6f*u);
                path.lineTo(19.4f*u,7.4f*u);
                path.lineTo(15.6f*u,7.2f*u);
                c.drawPath(path,p);
                break;
            case "shield":
                path.moveTo(12*u,3*u); path.lineTo(19*u,5.5f*u);
                path.lineTo(19*u,11*u);
                path.cubicTo(19*u,16.5f*u,16*u,19.5f*u,12*u,21*u);
                path.cubicTo(8*u,19.5f*u,5*u,16.5f*u,5*u,11*u);
                path.lineTo(5*u,5.5f*u); path.close();
                c.drawPath(path,p);
                path.reset();
                path.moveTo(8.8f*u,12*u);
                path.lineTo(11.2f*u,14.4f*u);
                path.lineTo(15.4f*u,9.4f*u);
                c.drawPath(path,p);
                break;
            case "clock":
                c.drawCircle(12*u,12*u,8.5f*u,p);
                c.drawLine(12*u,7.5f*u,12*u,12*u,p);
                c.drawLine(12*u,12*u,15.5f*u,14*u,p);
                break;
            case "text":
                c.drawLine(5*u,6*u,19*u,6*u,p);
                c.drawLine(12*u,6*u,12*u,19*u,p);
                c.drawLine(8.5f*u,19*u,15.5f*u,19*u,p);
                break;
            case "keyboard":
                c.drawRoundRect(new RectF(3*u,7*u,21*u,17*u),
                        2*u,2*u,p);
                p.setStyle(Paint.Style.FILL);
                for (int r = 0; r < 2; r++) {
                    for (int i = 0; i < 5; i++) {
                        c.drawCircle((6.5f + i * 2.8f) * u,
                                (10.2f + r * 3f) * u, 0.8f*u, p);
                    }
                }
                break;
            case "link":
                c.drawArc(new RectF(3.5f*u,9*u,12.5f*u,18*u),
                        90, 270, false, p);
                c.drawArc(new RectF(11.5f*u,6*u,20.5f*u,15*u),
                        -90, 270, false, p);
                c.drawLine(9*u,15*u,15*u,9*u,p);
                break;
            case "package":
                path.moveTo(12*u,3.5f*u); path.lineTo(20*u,7.5f*u);
                path.lineTo(20*u,16.5f*u); path.lineTo(12*u,20.5f*u);
                path.lineTo(4*u,16.5f*u); path.lineTo(4*u,7.5f*u);
                path.close(); c.drawPath(path,p);
                path.reset();
                path.moveTo(4*u,7.5f*u); path.lineTo(12*u,11.5f*u);
                path.lineTo(20*u,7.5f*u); c.drawPath(path,p);
                c.drawLine(12*u,11.5f*u,12*u,20.5f*u,p);
                break;
            case "pin":
                path.moveTo(9*u,3.5f*u); path.lineTo(15*u,3.5f*u);
                path.lineTo(15*u,10*u); path.lineTo(18*u,13*u);
                path.lineTo(6*u,13*u); path.lineTo(9*u,10*u);
                path.close(); c.drawPath(path,p);
                c.drawLine(12*u,13*u,12*u,20.5f*u,p);
                break;
            case "copy":
                c.drawRoundRect(new RectF(8*u,8*u,20*u,20*u),2.5f*u,2.5f*u,p);
                path.moveTo(16*u,8*u); path.lineTo(16*u,6.5f*u);
                path.cubicTo(16*u,5*u,15*u,4*u,13.5f*u,4*u);
                path.lineTo(6.5f*u,4*u);
                path.cubicTo(5*u,4*u,4*u,5*u,4*u,6.5f*u);
                path.lineTo(4*u,13.5f*u);
                path.cubicTo(4*u,15*u,5*u,16*u,6.5f*u,16*u);
                path.lineTo(8*u,16*u); c.drawPath(path,p);
                break;
            case "share":
                c.drawCircle(6*u,12*u,2.6f*u,p);
                c.drawCircle(17.5f*u,5.5f*u,2.6f*u,p);
                c.drawCircle(17.5f*u,18.5f*u,2.6f*u,p);
                c.drawLine(8.3f*u,10.8f*u,15.2f*u,6.7f*u,p);
                c.drawLine(8.3f*u,13.2f*u,15.2f*u,17.3f*u,p);
                break;
            case "search":
                c.drawCircle(10.5f*u,10.5f*u,6.5f*u,p);
                c.drawLine(15.5f*u,15.5f*u,20.5f*u,20.5f*u,p);
                break;
            case "camera":
                c.drawRoundRect(new RectF(3*u,7*u,21*u,19.5f*u),3*u,3*u,p);
                path.moveTo(8.5f*u,7*u); path.lineTo(10*u,4.5f*u);
                path.lineTo(14*u,4.5f*u); path.lineTo(15.5f*u,7*u);
                c.drawPath(path,p);
                c.drawCircle(12*u,13.2f*u,3.6f*u,p);
                break;
            case "speaker":
                path.moveTo(4*u,9.5f*u); path.lineTo(8*u,9.5f*u);
                path.lineTo(14*u,5*u); path.lineTo(14*u,19*u);
                path.lineTo(8*u,14.5f*u); path.lineTo(4*u,14.5f*u);
                path.close(); c.drawPath(path,p);
                c.drawArc(new RectF(14.5f*u,8.5f*u,20*u,15.5f*u),-55,110,false,p);
                break;
            case "image":
                c.drawRoundRect(new RectF(3.5f*u,5*u,20.5f*u,19*u),3*u,3*u,p);
                c.drawCircle(8.8f*u,10*u,1.7f*u,p);
                path.moveTo(4.5f*u,17.5f*u); path.lineTo(10*u,12.5f*u);
                path.lineTo(13.5f*u,15.5f*u); path.lineTo(16*u,13.5f*u);
                path.lineTo(19.5f*u,17.5f*u); c.drawPath(path,p);
                break;
            case "team":
                c.drawCircle(9*u,8.5f*u,3.4f*u,p);
                c.drawArc(new RectF(3.5f*u,13.5f*u,14.5f*u,21*u),180,180,false,p);
                c.drawCircle(16.8f*u,9.5f*u,2.7f*u,p);
                c.drawArc(new RectF(14.5f*u,14.5f*u,21.5f*u,20.5f*u),180,150,false,p);
                break;
            case "calendar":
                c.drawRoundRect(new RectF(4*u,5.5f*u,20*u,20*u),2.5f*u,2.5f*u,p);
                c.drawLine(4*u,10*u,20*u,10*u,p);
                c.drawLine(8*u,3.5f*u,8*u,7.5f*u,p);
                c.drawLine(16*u,3.5f*u,16*u,7.5f*u,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(8.5f*u,14*u,1.1f*u,p);
                c.drawCircle(12*u,14*u,1.1f*u,p);
                c.drawCircle(15.5f*u,14*u,1.1f*u,p);
                break;
            case "memory":
                c.drawArc(new RectF(4.5f*u,5*u,12.5f*u,19*u),90,270,false,p);
                c.drawArc(new RectF(11.5f*u,5*u,19.5f*u,19*u),-90,270,false,p);
                c.drawLine(12*u,5*u,12*u,19*u,p);
                break;
            case "coin":
                c.drawCircle(12*u,12*u,8.5f*u,p);
                c.drawLine(12*u,6.5f*u,12*u,17.5f*u,p);
                c.drawArc(new RectF(8.5f*u,7.5f*u,15.5f*u,12.5f*u),-90,270,false,p);
                c.drawArc(new RectF(8.5f*u,11.5f*u,15.5f*u,16.5f*u),90,270,false,p);
                break;
            case "play":
                path.moveTo(8*u,5*u); path.lineTo(19*u,12*u);
                path.lineTo(8*u,19*u); path.close();
                c.drawPath(path,p);
                break;
            case "palette":
                c.drawCircle(12*u,12*u,8.5f*u,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(8.5f*u,9.5f*u,1.4f*u,p);
                c.drawCircle(15.5f*u,9.5f*u,1.4f*u,p);
                c.drawCircle(9*u,15.5f*u,1.4f*u,p);
                c.drawCircle(16*u,15*u,1.4f*u,p);
                break;
            case "bug":
                c.drawOval(new RectF(7.5f*u,7*u,16.5f*u,20*u),p);
                c.drawLine(12*u,7*u,12*u,20*u,p);
                c.drawLine(7.5f*u,11*u,4*u,8.5f*u,p);
                c.drawLine(16.5f*u,11*u,20*u,8.5f*u,p);
                c.drawLine(7.5f*u,16*u,4*u,18.5f*u,p);
                c.drawLine(16.5f*u,16*u,20*u,18.5f*u,p);
                c.drawArc(new RectF(8.5f*u,3*u,15.5f*u,8.5f*u),180,180,false,p);
                break;
            case "puzzle":
                path.moveTo(9*u,4*u); path.lineTo(15*u,4*u);
                path.lineTo(15*u,9*u); path.lineTo(20*u,9*u);
                path.lineTo(20*u,15*u); path.lineTo(15*u,15*u);
                path.lineTo(15*u,20*u); path.lineTo(9*u,20*u);
                path.lineTo(9*u,15*u); path.lineTo(4*u,15*u);
                path.lineTo(4*u,9*u); path.lineTo(9*u,9*u);
                path.close(); c.drawPath(path,p);
                break;
            case "split":
                c.drawRoundRect(new RectF(3.5f*u,4.5f*u,20.5f*u,19.5f*u),2.5f*u,2.5f*u,p);
                c.drawLine(12*u,4.5f*u,12*u,19.5f*u,p);
                break;
            case "cloud":
                path.moveTo(7*u,18.5f*u);
                path.cubicTo(3.5f*u,18.5f*u,3.5f*u,12.5f*u,7.5f*u,11.5f*u);
                path.cubicTo(8.5f*u,7.5f*u,15.5f*u,6.5f*u,17.5f*u,10.5f*u);
                path.cubicTo(21*u,11.5f*u,21*u,18.5f*u,17.5f*u,18.5f*u);
                path.close(); c.drawPath(path,p);
                break;
            case "key":
                c.drawCircle(8*u,15*u,4.5f*u,p);
                c.drawLine(11.2f*u,11.8f*u,20*u,3*u,p);
                c.drawLine(16.5f*u,6.5f*u,19.5f*u,9.5f*u,p);
                c.drawLine(13.8f*u,9.2f*u,16.2f*u,11.6f*u,p);
                break;
            case "storage":
                c.drawOval(new RectF(4*u,4.5f*u,20*u,10.5f*u),p);
                path.moveTo(4*u,7.5f*u); path.lineTo(4*u,16.5f*u);
                path.cubicTo(4*u,19.5f*u,20*u,19.5f*u,20*u,16.5f*u);
                path.lineTo(20*u,7.5f*u); c.drawPath(path,p);
                c.drawArc(new RectF(4*u,9*u,20*u,15*u),0,180,false,p);
                break;
            case "download":
                c.drawLine(12*u,4*u,12*u,15.5f*u,p);
                path.moveTo(6.5f*u,10.5f*u); path.lineTo(12*u,16*u);
                path.lineTo(17.5f*u,10.5f*u); c.drawPath(path,p);
                c.drawLine(4.5f*u,20*u,19.5f*u,20*u,p);
                break;
            case "code":
                path.moveTo(8*u,7*u); path.lineTo(3.5f*u,12*u);
                path.lineTo(8*u,17*u); c.drawPath(path,p);
                path.reset();
                path.moveTo(16*u,7*u); path.lineTo(20.5f*u,12*u);
                path.lineTo(16*u,17*u); c.drawPath(path,p);
                c.drawLine(13.5f*u,4.5f*u,10.5f*u,19.5f*u,p);
                break;
            case "eye":
                path.moveTo(2.5f*u,12*u);
                path.cubicTo(6*u,5.5f*u,18*u,5.5f*u,21.5f*u,12*u);
                path.cubicTo(18*u,18.5f*u,6*u,18.5f*u,2.5f*u,12*u);
                path.close(); c.drawPath(path,p);
                c.drawCircle(12*u,12*u,3.4f*u,p);
                break;
            case "sliders":
                c.drawLine(4*u,7*u,20*u,7*u,p);
                c.drawLine(4*u,12*u,20*u,12*u,p);
                c.drawLine(4*u,17*u,20*u,17*u,p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.parseColor("#04150F"));
                c.drawCircle(15*u,7*u,2.4f*u,p);
                c.drawCircle(8*u,12*u,2.4f*u,p);
                c.drawCircle(17*u,17*u,2.4f*u,p);
                p.setColor(color);
                p.setStyle(Paint.Style.STROKE);
                c.drawCircle(15*u,7*u,2.4f*u,p);
                c.drawCircle(8*u,12*u,2.4f*u,p);
                c.drawCircle(17*u,17*u,2.4f*u,p);
                break;
            case "file":
                path.moveTo(6*u,3*u); path.lineTo(14*u,3*u);
                path.lineTo(18*u,7*u); path.lineTo(18*u,21*u);
                path.lineTo(6*u,21*u); path.close();
                c.drawPath(path,p);
                path.reset();
                path.moveTo(14*u,3*u); path.lineTo(14*u,7*u);
                path.lineTo(18*u,7*u); c.drawPath(path,p);
                break;
            case "paperclip":
                path.moveTo(19*u,11*u);
                path.lineTo(10.5f*u,19.5f*u);
                path.cubicTo(8*u,22*u,4.5f*u,20.5f*u,4.5f*u,17.5f*u);
                path.cubicTo(4.5f*u,15.5f*u,6*u,14*u,7.5f*u,12.5f*u);
                path.lineTo(15*u,5*u);
                path.cubicTo(17*u,3*u,20*u,4*u,20*u,6.5f*u);
                path.cubicTo(20*u,8.5f*u,18.5f*u,10*u,17*u,11.5f*u);
                path.lineTo(11*u,17.5f*u);
                c.drawPath(path,p);
                break;
            case "squareplus":
                // Attach model 6 (user pick): sharp square outline
                // in Matrix green, white plus inside.
                p.setColor(Color.parseColor("#00E6A0"));
                c.drawRect(new RectF(4*u,4*u,20*u,20*u),p);
                p.setColor(color);
                c.drawLine(12*u,8*u,12*u,16*u,p);
                c.drawLine(8*u,12*u,16*u,12*u,p);
                break;
            case "check":
                path.moveTo(5*u,12.5f*u);
                path.lineTo(10*u,17.5f*u);
                path.lineTo(19*u,6.5f*u);
                c.drawPath(path,p);
                break;
            case "close":
                c.drawLine(6*u,6*u,18*u,18*u,p);
                c.drawLine(18*u,6*u,6*u,18*u,p);
                break;
            case "back":
                c.drawLine(20*u,12*u,5*u,12*u,p);
                path.moveTo(11*u,5.5f*u);
                path.lineTo(4.5f*u,12*u);
                path.lineTo(11*u,18.5f*u);
                c.drawPath(path,p);
                break;
            case "flask":
                path.moveTo(10*u,3.5f*u); path.lineTo(14*u,3.5f*u);
                path.lineTo(14*u,9*u); path.lineTo(19*u,18.5f*u);
                path.cubicTo(19.5f*u,20*u,18.5f*u,21*u,17*u,21*u);
                path.lineTo(7*u,21*u);
                path.cubicTo(5.5f*u,21*u,4.5f*u,20*u,5*u,18.5f*u);
                path.lineTo(10*u,9*u); path.close();
                c.drawPath(path,p);
                c.drawLine(7.5f*u,15*u,16.5f*u,15*u,p);
                break;
            case "video":
                c.drawRoundRect(new RectF(3*u,6*u,16*u,18*u),
                        3*u,3*u,p);
                path.moveTo(16*u,10.5f*u);
                path.lineTo(21*u,7.5f*u);
                path.lineTo(21*u,16.5f*u);
                path.lineTo(16*u,13.5f*u);
                path.close(); c.drawPath(path,p);
                break;
            case "star":
                for (int i = 0; i < 5; i++) {
                    double a1 = -Math.PI / 2 + i * 2 * Math.PI / 5;
                    double a2 = a1 + Math.PI / 5;
                    float x1 = (float) (12 + 8.5 * Math.cos(a1)) * u;
                    float y1 = (float) (12 + 8.5 * Math.sin(a1)) * u;
                    float x2 = (float) (12 + 3.6 * Math.cos(a2)) * u;
                    float y2 = (float) (12 + 3.6 * Math.sin(a2)) * u;
                    if (i == 0) path.moveTo(x1, y1);
                    else path.lineTo(x1, y1);
                    path.lineTo(x2, y2);
                }
                path.close(); c.drawPath(path,p);
                break;
            case "node":
                // Real fallback icon: Matrix neural nodes,
                // never a blank box or plain dot.
                c.drawLine(7*u,17*u,12*u,6.5f*u,p);
                c.drawLine(12*u,6.5f*u,17.5f*u,16*u,p);
                c.drawLine(7*u,17*u,17.5f*u,16*u,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12*u,6.5f*u,2.6f*u,p);
                c.drawCircle(7*u,17*u,2.6f*u,p);
                c.drawCircle(17.5f*u,16*u,2.6f*u,p);
                break;
            default:
                // Unknown name: draw the node icon, not a dot.
                c.drawLine(7*u,17*u,12*u,6.5f*u,p);
                c.drawLine(12*u,6.5f*u,17.5f*u,16*u,p);
                c.drawLine(7*u,17*u,17.5f*u,16*u,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12*u,6.5f*u,2.6f*u,p);
                c.drawCircle(7*u,17*u,2.6f*u,p);
                c.drawCircle(17.5f*u,16*u,2.6f*u,p);
        }
        return bmp;
    }

    /** Icon centred inside an existing button background. */
    static Drawable layered(Context ctx, Drawable background,
                            String emoji, int iconPx, int insetPx) {
        Drawable icon = new BitmapDrawable(ctx.getResources(),
                bitmap(nameFor(emoji), iconPx, Color.WHITE));
        LayerDrawable layers = new LayerDrawable(
                new Drawable[]{background, icon});
        layers.setLayerInset(1, insetPx, insetPx, insetPx,
                insetPx);
        return layers;
    }
}
