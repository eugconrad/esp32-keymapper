package com.diy.keymapper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** 全螢幕鍵位編輯畫布：拖動移動，拖小方塊改大小，點一下開設定。 */
final class EditorView extends View {
    static final Object JOYSTICK = "joystick", LOOK = "look", CURSOR = "cursor";
    interface OnSelect { void select(Object item); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final int[] loc = new int[2];
    private final Profile p;
    private final OnSelect onSelect;
    private final Runnable onMoved;
    private final int screenW, screenH;
    final boolean preview;
    Object selected;
    private Object drag;
    private boolean handle, moved, sprint, range, sprintSize, lookStart;
    private float downX, downY, lastX, lastY;

    EditorView(Context c, Profile p, int screenW, int screenH, OnSelect s, Runnable moved) {
        this(c, p, screenW, screenH, s, moved, false);
    }

    EditorView(Context c, Profile p, int screenW, int screenH) {
        this(c, p, screenW, screenH, null, null, true);
    }

    private EditorView(Context c, Profile p, int screenW, int screenH, OnSelect s, Runnable moved, boolean preview) {
        super(c);
        this.screenW = screenW;
        this.screenH = screenH;
        this.p = p;
        this.preview = preview;
        onSelect = s;
        onMoved = moved;
        dp = getResources().getDisplayMetrics().density;
    }

    // 螢幕比例 <-> 視窗內像素（視窗可能因瀏海而不從 0,0 開始）
    private float px(float fx) { return fx * screenW - loc[0]; }
    private float py(float fy) { return fy * screenH - loc[1]; }

    float dim = 1;                                       // 畫布壓暗的程度（收進懸浮球時先淡掉）

    @Override protected void onDraw(Canvas c) {
        getLocationOnScreen(loc);
        if (!preview) c.drawColor(Math.round(0x66 * Math.max(0, Math.min(1, dim))) << 24);
        paint.setTextAlign(Paint.Align.CENTER);
        if (p.lookOn) {
            float l = px(p.lookX), t = py(p.lookY), r = px(p.lookX + p.lookW), b = py(p.lookY + p.lookH);
            fill(selected == LOOK ? 0x6642A5F5 : 0x3342A5F5); c.drawRect(l, t, r, b, paint);
            stroke(0xFF42A5F5); c.drawRect(l, t, r, b, paint);
            text(c, "Зона обзора", (l + r) / 2, (t + b) / 2);
            grip(c, r, b);
            if (p.lookZoneOn) {
                float sl = px(p.lookStartX), st = py(p.lookStartY), sr = px(p.lookStartX + p.lookStartW), sb = py(p.lookStartY + p.lookStartH);
                fill(0x1A90CAF9); c.drawRect(sl, st, sr, sb, paint);
                stroke(0xCC90CAF9);
                paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{6 * dp, 5 * dp}, 0));
                c.drawRect(sl, st, sr, sb, paint);
                paint.setPathEffect(null);
                fill(0xFFE3F2FD); paint.setTextSize(10 * dp);
                c.drawText("Зона старта", (sl + sr) / 2, (st + sb) / 2 + 4 * dp, paint);
                grip(c, sr, sb);
            } else {
                float sx = px(p.lookStartX), sy = py(p.lookStartY), sk = 11 * dp;
                stroke(0xFF90CAF9);
                c.drawLine(sx - sk, sy, sx + sk, sy, paint);
                c.drawLine(sx, sy - sk, sx, sy + sk, paint);
                c.drawCircle(sx, sy, 6 * dp, paint);
                fill(0xFFE3F2FD); paint.setTextSize(10 * dp);
                c.drawText("Старт", sx, sy + sk + 11 * dp, paint);
            }
        }
        if (p.joyOn && p.joyRangeOn) {                  // 輪盤中心隨機出現的範圍
            float l = px(p.joyRangeX), t = py(p.joyRangeY), r = px(p.joyRangeX + p.joyRangeW), b = py(p.joyRangeY + p.joyRangeH);
            fill(0x1466BB6A); c.drawRect(l, t, r, b, paint);
            stroke(0xCC66BB6A);
            paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{6 * dp, 5 * dp}, 0));
            c.drawRect(l, t, r, b, paint);
            paint.setPathEffect(null);
            grip(c, r, b);
        }
        if (p.joyOn) {
            float x = px(p.joyX), y = py(p.joyY), r = p.joyR * screenH;
            fill(selected == JOYSTICK ? 0x6666BB6A : 0x3366BB6A); c.drawCircle(x, y, r, paint);
            stroke(0xFF66BB6A); c.drawCircle(x, y, r, paint);
            stroke(0xCCFFFFFF); c.drawCircle(x, y, r * .35f, paint);      // 遊戲輪盤中間的圓點，方便對準
            if (p.sprintOn) drawSprint(c, x, y - r, py(p.sprintY()), sprintR());
            text(c, "Колесо", x, y);
            grip(c, x + r, y);
            if (p.sprintOn) grip(c, x + sprintR(), py(p.sprintY()));   // 奔跑鈕自己的大小
        }
        for (Profile.Node n : p.nodes) {
            float x = px(n.x), y = py(n.y), r = radius(n);
            int color = n.type == Profile.SWIPE ? 0xFFAB47BC : n.type == Profile.TOGGLE ? 0xFFFFA726 : n.type == Profile.MENU ? 0xFF26C6DA
                    : n.type == Profile.BAG ? 0xFF8D6E63 : n.type == Profile.MACRO ? 0xFFEC407A : n.type == Profile.FREELOOK ? 0xFF26A69A : 0xFFEF5350;
            if (n.type == Profile.SWIPE) {
                stroke(color); c.drawLine(x, y, px(n.x2), py(n.y2), paint);
                grip(c, px(n.x2), py(n.y2));
            }
            if (n.type == Profile.BAG) drawPair(c, n, x, y, color, "Откр", "Выкл");
            if (n.type == Profile.MACRO) drawPair(c, n, x, y, color, "1", "2");
            if (n.type == Profile.MENU && (n == selected || p.nodes.size() < 12)) {   // 長按後手指能拖到的範圍
                stroke(color & 0x99FFFFFF);
                paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{6 * dp, 5 * dp}, 0));
                c.drawCircle(x, y, n.menuR * screenH, paint);
                paint.setPathEffect(null);
            }
            lens(c, x, y, r, color);
            if (n == selected && !preview) { stroke(Color.WHITE); c.drawCircle(x, y, r + 4 * dp, paint); }
            text(c, n.code == 0 ? "?" : Keys.name(n.code), x, y);
            if (!preview && p.uses(n.code).size() > 1) {                // 同一個鍵還用在別處
                float k = r * .76f;
                fill(0xFFFFB867); c.drawCircle(x + k, y - k, 8 * dp, paint);
                fill(0xFF14181D); paint.setTextSize(12 * dp); c.drawText("!", x + k, y - k + 4.2f * dp, paint);
            }
        }
        if (preview) return;
        // 游標出現的位置：十字準星，可拖動
        float cx = px(p.cursorX), cy = py(p.cursorY), k = 14 * dp;
        stroke(selected == CURSOR ? Color.WHITE : 0xCCFFFFFF);
        paint.setShadowLayer(3 * dp, 0, dp / 2, 0x99000000);
        c.drawLine(cx - k, cy, cx - 4 * dp, cy, paint); c.drawLine(cx + 4 * dp, cy, cx + k, cy, paint);
        c.drawLine(cx, cy - k, cx, cy - 4 * dp, paint); c.drawLine(cx, cy + 4 * dp, cx, cy + k, paint);
        c.drawCircle(cx, cy, 9 * dp, paint);
        paint.clearShadowLayer();
        fill(Color.WHITE); paint.setTextSize(11 * dp);
        paint.setShadowLayer(3 * dp, 0, dp / 2, 0xB3000000);
        c.drawText("Курсор", cx, cy + k + 13 * dp, paint);
        paint.clearShadowLayer();
    }

    private void drawPair(Canvas c, Profile.Node n, float x, float y, int color, String first, String second) {
        float cx = px(n.x2), cy = py(n.y2), r = 13 * dp;
        stroke(color & 0xCCFFFFFF);
        paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{5 * dp, 4 * dp}, 0));
        c.drawLine(x, y, cx, cy, paint);
        paint.setPathEffect(null);
        fill(color & 0xB3FFFFFF); c.drawCircle(cx, cy, r, paint);
        stroke(Color.WHITE); c.drawCircle(cx, cy, r, paint);
        float size = paint.getTextSize();
        fill(Color.WHITE); paint.setTextSize(12 * dp);
        c.drawText(second, cx, cy + 4.2f * dp, paint);
        paint.setShadowLayer(3 * dp, 0, dp / 2, 0xB3000000);
        c.drawText(first, x, y + radius(n) + 14 * dp, paint);
        paint.clearShadowLayer();
        paint.setTextSize(size);
    }

    /** 按鍵圓圈的半徑（像素），可在面板調整，對準遊戲裡的按鈕大小。 */
    private float radius(Profile.Node n) { return Math.max(12 * dp, n.size * Math.min(screenW, screenH)); }   // 以短邊為準，直屏預覽時不會變大

    private float sprintR() { return p.sprintR() * screenH; }

    /** 和遊戲一樣：輪盤頂端一條直線連到正上方的奔跑鈕。 */
    private void drawSprint(Canvas c, float x, float ringTop, float y, float b) {
        stroke(0xFFFFC04D);
        if (y + b < ringTop) c.drawLine(x, ringTop, x, y + b, paint);
        lens(c, x, y, b, 0xFFFFC04D);
        stroke(Color.WHITE);
        paint.setShadowLayer(3 * dp, 0, dp / 2, 0x99000000);
        paint.setStrokeWidth(b * .12f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (float[] s : RUNNER)
            for (int i = 0; i + 3 < s.length; i += 2) c.drawLine(x + s[i] * b, y + s[i + 1] * b, x + s[i + 2] * b, y + s[i + 3] * b, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        fill(Color.WHITE); c.drawCircle(x + .18f * b, y - .54f * b, .13f * b, paint);
        paint.clearShadowLayer();
    }

    /**
     * 清玻璃圓鈕：只提亮一點，看得到底下遊戲的按鈕圖示，方便對準。
     * 外圈是按鍵類別的顏色，裡面一圈細白邊在左上（光照方向）最亮。
     */
    private void lens(Canvas c, float x, float y, float r, int color) {
        fill(0x1FFFFFFF); c.drawCircle(x, y, r, paint);
        stroke(color); c.drawCircle(x, y, r - dp, paint);
        paint.setStrokeWidth(dp);
        paint.setShader(new android.graphics.LinearGradient(x - r, y - r, x + r, y + r,
                new int[]{0xB3FFFFFF, 0x14FFFFFF, 0x59FFFFFF}, new float[]{0, .55f, 1}, android.graphics.Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r - 2.5f * dp, paint);
        paint.setShader(null);
    }

    // 跑步小人：身體、前臂、後臂、前腿、後腿（相對鈕半徑）
    private static final float[][] RUNNER = {{.1f, -.32f, -.08f, .1f}, {.08f, -.25f, .34f, -.08f, .5f, -.25f},
        {.05f, -.25f, -.25f, -.22f, -.38f, .02f}, {-.08f, .1f, .22f, .2f, .14f, .52f}, {-.08f, .1f, -.2f, .38f, -.52f, .42f}};

    private void fill(int color) { paint.setStyle(Paint.Style.FILL); paint.setColor(color); }
    private void stroke(int color) { paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * dp); paint.setColor(color); }
    private void grip(Canvas c, float x, float y) {
        if (preview) return;
        fill(Color.WHITE); c.drawCircle(x, y, 9 * dp, paint);
        fill(0xFF0071E3); c.drawCircle(x, y, 6 * dp, paint);
    }
    private void text(Canvas c, String s, float x, float y) {
        fill(Color.WHITE);
        paint.setTextSize((s.length() > 3 ? 11 : 14) * dp);
        float w = paint.measureText(s);                   // 縮小的按鍵圈裡字也要放得下
        if (w > 0) paint.setTextSize(paint.getTextSize() * Math.min(1, Math.max(.6f, 30 * dp / w * .9f)));
        paint.setShadowLayer(3 * dp, 0, dp / 2, 0xB3000000);   // 清玻璃底下是遊戲畫面，字靠陰影分開
        c.drawText(s, x, y + 5 * dp, paint);
        paint.clearShadowLayer();
    }

    private boolean near(float x, float y, float tx, float ty, float r) { return Math.hypot(x - tx, y - ty) <= r * dp; }

    private void pick(float x, float y) {
        drag = null;
        handle = sprint = range = sprintSize = lookStart = false;
        for (int i = p.nodes.size() - 1; i >= 0; i--) {
            Profile.Node n = p.nodes.get(i);
            if (near(x, y, px(n.x), py(n.y), Math.max(24, radius(n) / dp + 3))) { drag = n; return; }
            if ((n.type == Profile.SWIPE || n.type == Profile.BAG || n.type == Profile.MACRO) && near(x, y, px(n.x2), py(n.y2), 20)) { drag = n; handle = true; return; }
        }
        if (p.lookOn) {
            if (p.lookZoneOn) {
                float sr = px(p.lookStartX + p.lookStartW), sb = py(p.lookStartY + p.lookStartH);
                if (near(x, y, sr, sb, 20)) { drag = LOOK; lookStart = handle = true; return; }
                if (x >= px(p.lookStartX) && x <= sr && y >= py(p.lookStartY) && y <= sb) { drag = LOOK; lookStart = true; return; }
            } else if (near(x, y, px(p.lookStartX), py(p.lookStartY), 22)) {
                drag = LOOK; lookStart = true; return;
            }
        }
        if (near(x, y, px(p.cursorX), py(p.cursorY), 22)) { drag = CURSOR; return; }
        if (p.joyOn) {
            float r = p.joyR * screenH;
            if (p.sprintOn && near(x, y, px(p.joyX) + sprintR(), py(p.sprintY()), 20)) { drag = JOYSTICK; sprintSize = true; return; }
            if (p.sprintOn && near(x, y, px(p.joyX), py(p.sprintY()), Math.max(24, sprintR() / dp))) { drag = JOYSTICK; sprint = true; return; }
            if (near(x, y, px(p.joyX) + r, py(p.joyY), 20)) { drag = JOYSTICK; handle = true; return; }
            if (Math.hypot(x - px(p.joyX), y - py(p.joyY)) <= r) { drag = JOYSTICK; return; }
            if (p.joyRangeOn) {
                float rr = px(p.joyRangeX + p.joyRangeW), rb = py(p.joyRangeY + p.joyRangeH);
                if (near(x, y, rr, rb, 20)) { drag = JOYSTICK; range = handle = true; return; }
                if (x >= px(p.joyRangeX) && x <= rr && y >= py(p.joyRangeY) && y <= rb) { drag = JOYSTICK; range = true; return; }
            }
        }
        if (p.lookOn) {
            float r = px(p.lookX + p.lookW), b = py(p.lookY + p.lookH);
            if (near(x, y, r, b, 20)) { drag = LOOK; handle = true; return; }
            if (x >= px(p.lookX) && x <= r && y >= py(p.lookY) && y <= b) drag = LOOK;
        }
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (preview) return false;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pick(x, y);
                moved = false;
                downX = lastX = x; downY = lastY = y;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!moved && Math.hypot(x - downX, y - downY) < 6 * dp) return true;
                moved = true;
                move((x - lastX) / screenW, (y - lastY) / screenH);
                lastX = x; lastY = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (moved) onMoved.run(); else onSelect.select(drag);
                return true;
            default:
                return true;
        }
    }

    private void move(float dx, float dy) {
        if (drag instanceof Profile.Node) {
            Profile.Node n = (Profile.Node) drag;
            if (handle) { n.x2 = clamp(n.x2 + dx, 0, 1); n.y2 = clamp(n.y2 + dy, 0, 1); }
            else { n.x = clamp(n.x + dx, 0, 1); n.y = clamp(n.y + dy, 0, 1); }
        } else if (drag == CURSOR) {
            p.cursorX = clamp(p.cursorX + dx, 0, 1); p.cursorY = clamp(p.cursorY + dy, 0, 1);
        } else if (drag == JOYSTICK) {
            if (range && handle) { p.joyRangeW = clamp(p.joyRangeW + dx, .03f, 1 - p.joyRangeX); p.joyRangeH = clamp(p.joyRangeH + dy, .03f, 1 - p.joyRangeY); }
            else if (range) { p.joyRangeX = clamp(p.joyRangeX + dx, 0, 1 - p.joyRangeW); p.joyRangeY = clamp(p.joyRangeY + dy, 0, 1 - p.joyRangeH); }
            else if (sprintSize) p.sprintSize = clamp(p.sprintR() + dx * screenW / screenH, .012f, .3f);
            else if (sprint) p.sprintReach = clamp((p.joyY - p.sprintY() - dy) / p.joyR, 1.1f, 8f);     // 只能上下移動
            else if (handle) p.setJoyR(clamp(p.joyR + dx * screenW / screenH, .04f, .4f));
            else { p.joyX = clamp(p.joyX + dx, 0, 1); p.joyY = clamp(p.joyY + dy, 0, 1); }
        } else if (drag == LOOK) {
            if (lookStart && p.lookZoneOn && handle) { p.lookStartW = clamp(p.lookStartW + dx, .03f, 1 - p.lookStartX); p.lookStartH = clamp(p.lookStartH + dy, .03f, 1 - p.lookStartY); }
            else if (lookStart && p.lookZoneOn) { p.lookStartX = clamp(p.lookStartX + dx, 0, 1 - p.lookStartW); p.lookStartY = clamp(p.lookStartY + dy, 0, 1 - p.lookStartH); }
            else if (lookStart) { p.lookStartX = clamp(p.lookStartX + dx, 0, 1); p.lookStartY = clamp(p.lookStartY + dy, 0, 1); }
            else if (handle) { p.lookW = clamp(p.lookW + dx, .08f, 1 - p.lookX); p.lookH = clamp(p.lookH + dy, .12f, 1 - p.lookY); }
            else {
                float ox = p.lookX, oy = p.lookY;
                p.lookX = clamp(p.lookX + dx, 0, 1 - p.lookW); p.lookY = clamp(p.lookY + dy, 0, 1 - p.lookH);
                p.lookStartX = clamp(p.lookStartX + (p.lookX - ox), 0, 1 - (p.lookZoneOn ? p.lookStartW : 0));
                p.lookStartY = clamp(p.lookStartY + (p.lookY - oy), 0, 1 - (p.lookZoneOn ? p.lookStartH : 0));
            }
        }
    }
}
