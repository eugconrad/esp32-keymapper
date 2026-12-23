package com.diy.keymapper;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.util.Map;
import java.util.function.IntConsumer;

/** 懸浮球和全螢幕編輯器。視窗不搶焦點，遊戲不會因此暫停。 */
public class OverlayService extends Service implements UsbLink.Listener {
    static final String EDIT = "edit", STOP = "stop", APPEARANCE = "appearance";
    static boolean running;

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private DisplayManager dm;
    private Display display;
    private UsbLink usb;
    private Store store;
    private BubbleView bubble;
    // 遊戲游標與預覽層共用單一不接收觸控的透明視窗，避免兩個疊加視窗透明度相加超過 Android 12+ 的 0.80 上限而擋住點擊
    private FrameLayout hudLayer;
    private GameCursor cursor;
    private EditorView previewView;
    private int cursorX, cursorY, cursorFlags;
    private boolean cursorFrame;
    private final Runnable expireCursor = this::hideCursor;
    private final android.view.Choreographer.FrameCallback drawCursor = t -> { cursorFrame = false; placeCursor(); };

    private void updateHudWindow() {
        if (previewView == null && cursor == null) {
            if (hudLayer != null) { wm.removeView(hudLayer); hudLayer = null; }
            return;
        }
        float pAlpha = Math.max(.1f, Math.min(.75f, store.previewAlpha));
        float winAlpha = cursor != null ? .75f : pAlpha;
        if (previewView != null) previewView.setAlpha(cursor != null ? pAlpha / .75f : 1f);
        float fps = cursor != null ? store.cursorFps : 0f;
        if (hudLayer == null) {
            hudLayer = new FrameLayout(this);
            if (previewView != null) hudLayer.addView(previewView, 0, new FrameLayout.LayoutParams(-1, -1));
            if (cursor != null) {
                int size = Math.round(store.cursorSize * dp);
                hudLayer.addView(cursor, new FrameLayout.LayoutParams(size, size));
            }
            WindowManager.LayoutParams lp = params(-1, -1);
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            lp.alpha = winAlpha;
            if (fps > 0) lp.preferredRefreshRate = fps;
            wm.addView(hudLayer, lp);
        } else {
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) hudLayer.getLayoutParams();
            if (lp.alpha != winAlpha || lp.preferredRefreshRate != fps) {
                lp.alpha = winAlpha;
                lp.preferredRefreshRate = fps;
                wm.updateViewLayout(hudLayer, lp);
            }
        }
    }

    private void hideCursor() {
        h.removeCallbacks(expireCursor);
        if (cursor == null) return;
        if (hudLayer != null) hudLayer.removeView(cursor);
        cursor = null;
        updateHudWindow();
        if (editor == null) bubble.setVisibility(View.VISIBLE);
    }

    @Override public void onCursor(int flags, int x, int y) {
        if ((flags & 1) == 0 || closing != null) { hideCursor(); return; }
        cursorX = x; cursorY = y; cursorFlags = flags;
        if (cursor == null) {
            cursor = new GameCursor(this);
            int size = Math.round(store.cursorSize * dp);
            cursor.setLayoutParams(new FrameLayout.LayoutParams(size, size));
            if (hudLayer != null) hudLayer.addView(cursor);
            placeCursor();
            updateHudWindow();
        }
        if (!cursorFrame) { cursorFrame = true; android.view.Choreographer.getInstance().postFrameCallback(drawCursor); }
        h.removeCallbacks(expireCursor);
        h.postDelayed(expireCursor, 1000);
    }

    /** 箭頭尖端對準觸點，靠近右下邊緣時翻轉，保持整支箭頭可見。 */
    private void placeCursor() {
        if (cursor == null) return;
        Point screen = new Point();
        display.getRealSize(screen);
        int size = cursor.getLayoutParams().width;
        float px = cursorX / 65535f * (screen.x - 1), py = cursorY / 65535f * (screen.y - 1);
        boolean flipX = px + size >= screen.x, flipY = py + size >= screen.y;
        float tip = size * 2f / 28;
        cursor.setTranslationX(px - (flipX ? size - tip : tip));
        cursor.setTranslationY(py - (flipY ? size - tip : tip));
        cursor.setScaleX(flipX ? -1 : 1);
        cursor.setScaleY(flipY ? -1 : 1);
        boolean pressed = (cursorFlags & 2) != 0;
        if (cursor.isPressed() != pressed) { cursor.setPressed(pressed); cursor.invalidate(); }
    }
    private FrameLayout editor;
    private EditorView canvas;
    private LinearLayout panel;
    private ScrollView panelScroll;
    private GlassView panelBox;
    private final Point editSize = new Point();
    private long confirmUntil;
    private TextView status;
    private IntConsumer capture;                 // 正在等待綁定的欄位
    private Button captureButton;
    private LinearLayout undo;
    private View picker;
    private TextView panelTitle;
    private LinearLayout bar;
    private Spring barShow, panelShow;                   // 工具列和面板的出現／收起
    private int panelSide = Gravity.LEFT;
    private final Map<Button, Runnable> fields = new java.util.LinkedHashMap<>();   // 面板上的按鍵欄位 -> 重畫
    private final java.util.ArrayDeque<String> history = new java.util.ArrayDeque<>();
    private String last;
    private Ui ui;
    private boolean waitingResult;
    private float dp;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            usb.poll();
            sendRotation();
            usb.send(UsbLink.CURSOR_ENABLE, (byte) 1);
            usb.send(UsbLink.CURSOR_RATE, (byte) store.cursorFps);
            // 收起動畫期間 editor 還在，但已經送過「結束編輯」，不能再續命，否則 S3-B 會一直停在編輯模式不映射
            if (editor != null && closing == null) usb.send(UsbLink.SET_EDIT, (byte) 1);
            h.postDelayed(this, 500);                    // S3-B 3 秒沒收到心跳會先藏起游標，間隔短一點才不會因為偶爾延遲就消失
        }
    };

    private final DisplayManager.DisplayListener rotation = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) {
            if (id != Display.DEFAULT_DISPLAY) return;
            sendRotation();
            refreshBubble();
            Point now = new Point();
            display.getRealSize(now);
            refreshPreview();
            if (editor != null && !now.equals(editSize)) { closeEditor(); openEditor(); }   // 編輯中轉屏：重新排版
        }
    };

    private void sendRotation() { usb.send(UsbLink.SET_ROTATION, (byte) display.getRotation()); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        dp = getResources().getDisplayMetrics().density;
        ui = new Ui(new ContextThemeWrapper(this, android.R.style.Theme_Material), true);   // 疊在遊戲上，固定深色
        ui.overGame = true;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        dm = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        display = dm.getDisplay(Display.DEFAULT_DISPLAY);
        usb = UsbLink.get(this);
        store = Store.get(this);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("run", "Keymapper", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "run").setSmallIcon(R.drawable.icon).setContentTitle("Keymapper активен")
                .addAction(action("Редактор", EDIT, 1)).addAction(action("Стоп", STOP, 2)).build());
        showBubble();
        usb.add(this);
        dm.registerDisplayListener(rotation, h);
        h.post(tick);
        h.postDelayed(this::sendRotation, 500);
    }

    private Notification.Action action(String text, String act, int id) {
        PendingIntent pi = PendingIntent.getService(this, id, new Intent(this, OverlayService.class).setAction(act), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, text, pi).build();
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        String a = i == null ? null : i.getAction();
        if (STOP.equals(a)) stopSelf();
        else if (APPEARANCE.equals(a)) { hideCursor(); refreshBubble(); refreshPreview(); }
        else if (EDIT.equals(a)) { if (editor != null) closeEditor(true); else openEditor(); }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        hideCursor();
        hidePreview();
        usb.send(UsbLink.CURSOR_ENABLE, (byte) 0);
        closeEditor();
        for (View v : dying) wm.removeView(v);           // 還在等移除的編輯畫面
        dying.clear();
        usb.send(UsbLink.SET_ROTATION, (byte) store.current().rotation);   // 之後沒人通知方向，恢復成保存時的方向
        h.removeCallbacksAndMessages(null);
        dm.unregisterDisplayListener(rotation);
        usb.remove(this);
        if (bubble != null) wm.removeView(bubble);
        running = false;
        super.onDestroy();
    }

    private WindowManager.LayoutParams params(int w, int hh) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, hh, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            p.setFitInsetsTypes(0);
        } else if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    private void showBubble() {
        bubble = new BubbleView(this, dp);
        bubble.setContentDescription("Редактировать раскладку");
        WindowManager.LayoutParams p = params(1, 1);
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy, lx, ly, vx, vy; long lt; int ox, oy; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    sx = e.getRawX(); sy = e.getRawY(); ox = p.x; oy = p.y; moved = false;
                    lx = sx; ly = sy; lt = e.getEventTime();
                    bubble.press(true);
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    long dtm = e.getEventTime() - lt;
                    if (dtm > 0) {                       // 拖動速度：水滴沿速度方向拉長
                        float k = Math.min(1, dtm / 50f);
                        vx += ((e.getRawX() - lx) * 1000f / dtm - vx) * k;
                        vy += ((e.getRawY() - ly) * 1000f / dtm - vy) * k;
                        lx = e.getRawX(); ly = e.getRawY(); lt = e.getEventTime();
                        if (moved) bubble.drag(vx, vy);
                    }
                    if (Math.hypot(e.getRawX() - sx, e.getRawY() - sy) > 8 * dp) moved = true;
                    if (moved) {
                        Point free = bubbleSpace(p.width);
                        p.x = Math.max(0, Math.min(free.x, ox + (int) (e.getRawX() - sx)));
                        p.y = Math.max(0, Math.min(free.y, oy + (int) (e.getRawY() - sy)));
                        store.bubbleX = p.x / (float) free.x;
                        store.bubbleY = p.y / (float) free.y;
                        wm.updateViewLayout(v, p);
                    }
                } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                    bubble.press(false);
                    bubble.drag(0, 0);                   // 放手：像果凍一樣晃回圓形
                    vx = vy = 0;
                    if (e.getAction() == MotionEvent.ACTION_CANCEL) return true;
                    if (moved) store.saveOverlay(); else openEditor();
                }
                return true;
            }
        });
        styleBubble(p);
        refreshPreview();
        wm.addView(bubble, p);
    }

    private void hidePreview() {
        if (previewView == null) return;
        if (hudLayer != null) hudLayer.removeView(previewView);
        previewView = null;
        updateHudWindow();
    }

    private void refreshPreview() {
        if (!store.previewOn || (editor != null && closing == null)) { hidePreview(); return; }
        Point s = new Point();
        display.getRealSize(s);
        if (previewView == null || previewView.getWidth() != s.x || previewView.getHeight() != s.y) {
            if (previewView != null && hudLayer != null) hudLayer.removeView(previewView);
            previewView = new EditorView(this, store.current(), s.x, s.y);
            if (hudLayer != null) hudLayer.addView(previewView, 0, new FrameLayout.LayoutParams(-1, -1));
            updateHudWindow();
        } else {
            updateHudWindow();
            previewView.invalidate();
        }
    }

    private Point bubbleSpace(int size) {
        Point s = new Point();
        display.getRealSize(s);
        return new Point(Math.max(1, s.x - size), Math.max(1, s.y - size));
    }

    /** 套用大小、不透明度和記住的位置。 */
    private void styleBubble(WindowManager.LayoutParams p) {
        p.width = p.height = Math.round(store.bubbleSize * dp);
        Point free = bubbleSpace(p.width);
        p.x = Math.round(store.bubbleX * free.x);
        p.y = Math.round(store.bubbleY * free.y);
        bubble.setAlpha(store.bubbleAlpha);
    }

    private void refreshBubble() {
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) bubble.getLayoutParams();
        styleBubble(p);
        wm.updateViewLayout(bubble, p);
    }

    // ------------------------------------------------------------ 編輯器

    private void openEditor() {
        if (closing != null) finishClose(false);        // 收起途中又點了懸浮球
        if (editor != null) return;
        hideCursor();
        hidePreview();
        Profile p = store.current();
        display.getRealSize(editSize);
        boolean narrow = editSize.x < 620 * dp;
        // 狀態列和導航列在懸浮窗上層，會搶走觸控，所以按鈕要避開
        int top = systemSize("status_bar_height"), bottom = systemSize("navigation_bar_height");
        if (editSize.x < editSize.y) toast("Сейчас портретный режим. Для альбомной игры сначала откройте её экран");
        else if (usb.webChanged(p)) toast("Раскладка на S3-B изменена через веб-интерфейс. Нажмите «Считать» на главном экране, чтобы загрузить её");

        history.clear();
        last = snapshot(p);
        editor = new FrameLayout(this);
        canvas = new EditorView(this, p, editSize.x, editSize.y, this::select, this::commit);
        editor.addView(canvas, new FrameLayout.LayoutParams(-1, -1));
        ui.wall = canvas;                                // 取不到遊戲畫面，玻璃只折射編輯畫布上的按鍵圈，遊戲直接透過來

        bar = ui.column();
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout tools = ui.line(), main = ui.line();
        tools.addView(ui.iconButton(R.drawable.ic_plus, "Кнопка", ui.text, () -> addNode(Profile.HOLD)));
        tools.addView(ui.iconButton(R.drawable.ic_swipe, "Свайп", ui.text, () -> addNode(Profile.SWIPE)));
        tools.addView(ui.iconButton(R.drawable.ic_game, "Мульти", ui.text, () -> addNode(Profile.MENU)));
        tools.addView(ui.iconButton(R.drawable.ic_bolt, "Макрос", ui.text, () -> addNode(Profile.MACRO)));
        tools.addView(ui.iconButton(R.drawable.ic_bag, "Рюкзак", ui.text, () -> addNode(Profile.BAG)));
        tools.addView(ui.iconButton(R.drawable.ic_cursor, "Своб.", ui.text, () -> addNode(Profile.FREELOOK)));
        tools.addView(ui.iconButton(R.drawable.ic_stick, "Стик", ui.text, () -> { p.joyOn = true; select(EditorView.JOYSTICK); }));
        tools.addView(ui.iconButton(R.drawable.ic_eye, "Обзор", ui.text, () -> { p.lookOn = true; select(EditorView.LOOK); }));
        undo = ui.iconButton(R.drawable.ic_undo, "Отмена", ui.text, this::undo);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        bp.topMargin = top + ui.px(4);
        bp.bottomMargin = bottom + ui.px(4);
        LinearLayout flip = ui.iconButton(R.drawable.ic_flip, "Сторона", ui.text, () -> {
            int before = bar.getTop();
            bp.gravity = Gravity.CENTER_HORIZONTAL | ((bp.gravity & Gravity.BOTTOM) == Gravity.BOTTOM ? Gravity.TOP : Gravity.BOTTOM);
            bar.setLayoutParams(bp);
            // 排版完、畫出來之前，先放回原位再用彈簧滑過去
            bar.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    bar.getViewTreeObserver().removeOnPreDrawListener(this);
                    Spring slide = new Spring(.5f, .8f, .5f, bar::setTranslationY);
                    slide.snap(before - bar.getTop());
                    slide.to(0);
                    return true;
                }
            });
        });
        flip.setContentDescription("Переместить панель на другую сторону");
        LinearLayout previewBtn = ui.iconButton(R.drawable.ic_eye, "Показ", store.previewOn ? 0xFF42A5F5 : ui.text, null);
        previewBtn.setOnClickListener(v -> {
            store.previewOn = !store.previewOn;
            store.saveOverlay();
            int col = store.previewOn ? 0xFF42A5F5 : ui.text;
            ((ImageView) previewBtn.getChildAt(0)).setImageTintList(android.content.res.ColorStateList.valueOf(col));
            ((TextView) previewBtn.getChildAt(1)).setTextColor(col);
            toast(store.previewOn ? "Предпросмотр поверх игры включён" : "Предпросмотр выключен");
        });
        main.addView(previewBtn);
        main.addView(undo);
        main.addView(flip);
        main.addView(ui.iconButton(R.drawable.ic_close, "Закрыть", ui.text, () -> closeEditor(true)));
        Button save = ui.button("Сохранить", true, this::saveAndSend);
        GlassView.springy(save);
        LinearLayout.LayoutParams vp = Ui.lp(-2, -2, 0);
        vp.leftMargin = ui.px(6);
        main.addView(save, vp);
        // 新增工具和編輯動作各一組玻璃；窄螢幕排成兩行
        LinearLayout rows = narrow ? ui.column() : ui.line();
        rows.setGravity(Gravity.CENTER);
        for (LinearLayout group : new LinearLayout[]{tools, main}) {
            group.setPadding(ui.px(5), ui.px(3), ui.px(5), ui.px(3));
            GlassView g = new GlassView(ui, canvas, -1, ui.glassTop).floating();
            g.addView(group, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL));
            LinearLayout.LayoutParams gp = Ui.lp(-2, -2, 0);
            gp.setMargins(ui.px(4), ui.px(3), ui.px(4), ui.px(3));
            rows.addView(g, gp);
        }
        bar.addView(rows, Ui.lp(-2, -2, 0));
        status = ui.text("", 13, ui.text, false);         // 一切正常時不顯示
        status.setGravity(Gravity.CENTER);
        status.setMaxWidth(Math.min(editSize.x - ui.px(32), ui.px(480)));
        status.setPadding(ui.px(14), ui.px(5), ui.px(14), ui.px(5));
        ui.glass(status, 16, ui.glassTop);
        LinearLayout.LayoutParams tp = Ui.lp(-2, -2, 0);
        tp.topMargin = ui.px(3);
        bar.addView(status, tp);
        editor.addView(bar, bp);

        // 浮動面板：高度跟著內容，少擋一點遊戲畫面
        panel = ui.column();
        panel.setPadding(ui.px(18), 0, ui.px(18), ui.px(18));
        panelScroll = new BounceScroll(this);
        panelScroll.setVerticalFadingEdgeEnabled(true);
        panelScroll.addView(panel);
        panelBox = new GlassView(ui, canvas, 28, ui.glassTop).floating();
        panelBox.setClickable(true);                      // 點到空白處不要穿透到畫布
        LinearLayout box = ui.column(), head = ui.line();
        head.setPadding(ui.px(18), ui.px(6), ui.px(6), 0);
        panelTitle = ui.text("", 19, ui.text, true);
        head.addView(panelTitle, Ui.lp(0, -2, 1));
        head.addView(ui.button("Готово", false, () -> select(null)));
        box.addView(head);
        box.addView(panelScroll, Ui.lp(-1, 0, 1));
        panelBox.addView(box, new FrameLayout.LayoutParams(-1, -2));
        panelBox.setVisibility(View.GONE);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams((int) Math.min(320 * dp, editSize.x * .85f), -2, Gravity.LEFT | Gravity.CENTER_VERTICAL);
        pp.setMargins(ui.px(12), Math.max(top, ui.px(8)), ui.px(12), Math.max(bottom, ui.px(8)));
        editor.addView(panelBox, pp);
        barShow = new Spring(.42f, .78f, .002f, v -> {
            bar.setAlpha(Math.max(0, Math.min(1, v)));
            bar.setScaleX(.9f + .1f * v);
            bar.setScaleY(.9f + .1f * v);
            boolean bottomBar = (((FrameLayout.LayoutParams) bar.getLayoutParams()).gravity & Gravity.BOTTOM) == Gravity.BOTTOM;
            bar.setPivotY(bottomBar ? bar.getHeight() : 0);
            bar.setVisibility(v <= .01f && barShow != null && barShow.target == 0 ? View.INVISIBLE : View.VISIBLE);
        });
        panelShow = new Spring(.42f, .82f, .002f, v -> {
            panelBox.setAlpha(Math.max(0, Math.min(1, v)));
            panelBox.setScaleX(.92f + .08f * v);
            panelBox.setScaleY(.92f + .08f * v);
            panelBox.setPivotX(panelSide == Gravity.LEFT ? 0 : panelBox.getWidth());
            panelBox.setPivotY(panelBox.getHeight() / 2f);
            panelBox.setTranslationX((1 - v) * ui.px(20) * (panelSide == Gravity.LEFT ? -1 : 1));
        });
        barShow.snap(1);                                 // 工具列跟著整個畫面從懸浮球湧出來

        wm.addView(editor, params(-1, -1));
        FrameLayout opened = editor;
        editor.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {       // 排版完、第一次畫之前：先全部縮在懸浮球裡
                opened.getViewTreeObserver().removeOnPreDrawListener(this);
                if (editor == opened) flow(false, null);
                return true;
            }
        });
        popBubble(false);
        usb.connect(true);
        usb.send(UsbLink.SET_EDIT, (byte) 1);
        commit();
    }

    private int systemSize(String name) {
        int id = getResources().getIdentifier(name, "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : (int) (28 * dp);
    }

    private void closeEditor() { closeEditor(false); }

    /** animate：關閉鍵收起時，整個編輯畫面像液體一樣流回懸浮球；轉屏、停止服務時直接拿掉。 */
    private void closeEditor(boolean animate) {
        if (editor == null) return;
        if (closing != null) { if (!animate) finishClose(false); return; }
        store.save();
        if (usb.boardKnown() && !usb.onBoard(store.current())) toast("Изменения сохранены на телефоне. Нажмите «Сохранить» для записи в S3-B");
        usb.send(UsbLink.SET_EDIT, (byte) 0);
        capture = null;
        closing = editor;
        if (!animate || Spring.instant) { finishClose(false); return; }
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) editor.getLayoutParams();
        lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;   // 收起途中觸控直接交給遊戲
        wm.updateViewLayout(editor, lp);
        flow(true, this::finishClose);
    }

    private void finishClose() { finishClose(true); }

    /**
     * 拿掉收起的編輯畫面。later：先把內容藏起來、視窗設成全透明，隔一下再移除，
     * 否則有些手機移除視窗時會用沒套效果的畫面多畫一幀，看起來像整個編輯畫面閃一下。
     */
    private void finishClose(boolean later) {
        if (closing == null) return;
        FrameLayout gone = closing;
        for (Spring s : flows) s.stop();
        flows.clear();                                   // 還沒出發的彈簧看到自己不在清單裡就不動
        ui.wall = null;
        if (editor == closing) editor = null;
        closing = null;
        refreshPreview();
        if (later) {
            gone.setVisibility(View.INVISIBLE);
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) gone.getLayoutParams();
            lp.alpha = 0;
            lp.windowAnimations = 0;
            wm.updateViewLayout(gone, lp);
            dying.add(gone);
            h.postDelayed(() -> { if (dying.remove(gone)) wm.removeView(gone); }, 150);
        } else wm.removeView(gone);
        bubble.setScaleX(1);
        bubble.setScaleY(1);
        bubble.setAlpha(store.bubbleAlpha);
        bubble.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------ 液體動效：編輯畫面和懸浮球之間

    private final java.util.List<Spring> flows = new java.util.ArrayList<>();
    private final java.util.List<View> dying = new java.util.ArrayList<>();   // 已藏起來、等著移除的編輯畫面
    private FrameLayout closing;                         // 正在收起的編輯畫面
    private Spring bubblePop;

    /**
     * 把編輯畫面拆成幾塊（按鍵畫布、每組工具列、狀態、面板），各自用彈簧縮向懸浮球的中心。
     * 離懸浮球越遠的越晚出發，看起來像一灘液體被吸進去；往懸浮球方向的那一軸收得慢，被拉長成水滴狀，
     * 越接近終點越模糊、越透明。in = true 收進去，false 從懸浮球湧出來。
     */
    private void flow(boolean in, Runnable done) {
        for (Spring s : flows) s.stop();
        flows.clear();
        if (drop(in, done)) return;                      // Android 13+：整個畫面變成一滴液態玻璃
        WindowManager.LayoutParams bp = (WindowManager.LayoutParams) bubble.getLayoutParams();
        float bx = bp.x + bp.width / 2f, by = bp.y + bp.height / 2f, size = bp.width;
        java.util.List<View> parts = new java.util.ArrayList<>();
        parts.add(canvas);
        ViewGroup rows = (ViewGroup) bar.getChildAt(0);
        for (int i = 0; i < rows.getChildCount(); i++) parts.add(rows.getChildAt(i));
        if (status.getVisibility() == View.VISIBLE) parts.add(status);
        if (panelBox.getVisibility() == View.VISIBLE) parts.add(panelBox);
        float diag = (float) Math.hypot(editSize.x, editSize.y);
        int[] at = new int[2], left = {parts.size()};
        EditorView board = canvas;
        for (View v : parts) {
            v.getLocationOnScreen(at);
            float w = Math.max(1, v.getWidth()), hh = Math.max(1, v.getHeight());
            float px = bx - at[0], py = by - at[1];
            v.setPivotX(px);
            v.setPivotY(py);
            float end = Math.min(size / w, size / hh) * .5f;  // 最後比懸浮球還小，被它蓋住
            float dx = Math.abs(px - w / 2), dy = Math.abs(py - hh / 2);
            boolean wide = dx >= dy;                         // 主要往左右流：橫向收得慢
            float dist = (float) Math.hypot(dx, dy);
            Spring sp = new Spring(in ? .48f : .55f, in ? .86f : .8f, .001f, p -> {
                float q = Math.max(0, Math.min(1, p));
                float lead = (float) Math.pow(q, .7), lag = (float) Math.pow(q, 1.35);
                v.setScaleX(1 + (end - 1) * (wide ? lag : lead));
                v.setScaleY(1 + (end - 1) * (wide ? lead : lag));
                v.setAlpha(1 - smooth(.55f, 1, q));
                if (v == board) { board.dim = 1 - Math.min(1, q * 2.2f); board.invalidate(); }
                if (Build.VERSION.SDK_INT >= 31 && !Ui.safe) {
                    float r = q * 14 * dp;
                    v.setRenderEffect(r > .5f ? android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.DECAL) : null);
                }
            });
            sp.snap(in ? 0 : 1);
            flows.add(sp);
            Runnable each = () -> { if (--left[0] == 0) { if (done != null) done.run(); else settleFlow(parts); } };
            long wait = Math.round(dist / diag * (in ? 140 : 90));
            h.postDelayed(() -> { if (flows.contains(sp)) sp.then(each).to(in ? 1 : 0); }, wait);
        }
        if (in) h.postDelayed(() -> popBubble(true), 200);   // 液體流到時懸浮球鼓一下
    }

    /**
     * 液態玻璃水滴（AGSL）。t = 0 時原樣輸出；t 增加時，整個編輯畫面的矩形一邊縮小一邊變圓，
     * 中心像透鏡一樣放大、邊緣被壓縮並帶色散，往懸浮球方向拉長成水滴，表面輕微起伏，
     * 加上邊緣光和左上角的高光，最後流到懸浮球中心、縮成懸浮球大小後淡出。
     * 做法是反向映射：每個輸出像素算出它來自原畫面的哪一點。
     */
    private static final String DROP =
        "uniform shader src; uniform float2 size; uniform float2 target; uniform float r0; uniform float t;\n" +
        "float ss(float a, float b, float x) { float k = clamp((x - a) / (b - a), 0., 1.); return k * k * (3. - 2. * k); }\n" +
        "float edgeLen(float2 d, float2 hs) { float2 a = abs(d) + 1e-4; return min(hs.x / a.x, hs.y / a.y); }\n" +
        "half4 main(float2 p) {\n" +
        "  float2 hs = size * .5, C = hs;\n" +
        "  float k = ss(0., 1., t), w = ss(0., .55, t), wob = sin(3.14159 * t);\n" +
        "  float2 O = mix(C, target, k);\n" +                                    // 水滴的中心從畫面中央流向懸浮球
        "  float2 m = target - C; float ml = length(m); m = ml > 1. ? m / ml : float2(0., 1.);\n" +
        "  float st = .6 * wob;\n" +
        "  float2 v = p - O;\n" +
        "  v -= m * dot(v, m) * (st / (1. + st));\n" +                            // 沿流動方向拉長
        "  float d = length(v);\n" +
        "  float2 dir = d > 1e-3 ? v / d : float2(0., -1.);\n" +
        "  float th = atan(dir.y, dir.x);\n" +
        "  float Lr = edgeLen(dir, hs);\n" +                                   // 原畫面在這個方向的邊界
        "  float B = mix(mix(Lr, min(hs.x, hs.y), w), r0, k);\n" +              // 矩形 → 圓 → 懸浮球大小
        "  B *= 1. + .07 * wob * sin(3. * th + 9. * t) + .03 * wob * sin(5. * th - 13. * t);\n" +   // 液面起伏
        "  float u = d / B;\n" +
        "  float cover = clamp((1. - u) * B + .5, 0., 1.);\n" +
        "  if (cover <= 0.) return half4(0.);\n" +
        "  float q = min(u, 1.) * (1. - .55 * w * (1. - min(u, 1.)));\n" +    // 中心放大約 2 倍、邊緣壓縮：透鏡
        "  float disp = .04 * w * u * u * u;\n" +
        "  half4 c = src.eval(C + dir * q * Lr);\n" +
        "  c.r = src.eval(C + dir * q * (1. + disp) * Lr).r;\n" +              // 邊緣色散
        "  c.b = src.eval(C + dir * q * (1. - disp) * Lr).b;\n" +
        "  float body = .12 * w;\n" +                                          // 玻璃本體淡淡的白
        "  c += half4(half3(body), body) * (1. - c.a);\n" +
        "  float rim = ss(.84, 1., u) * w * (.45 + .55 * max(0., dot(dir, float2(-.6, -.8))));\n" +
        "  c += half4(half3(rim * .7), rim * .7);\n" +                         // 邊緣光，左上亮
        "  float sp = ss(B * .34, 0., length(p - O - float2(-.32, -.42) * B)) * w * .4;\n" +
        "  c += half4(half3(sp), sp);\n" +                                     // 高光
        "  return min(c, half4(1.)) * cover * (1. - ss(.8, 1., t));\n" +
        "}";

    /** 用水滴著色器收起或湧出；這台手機做不到時回傳 false，改用分塊縮小。 */
    private boolean drop(boolean in, Runnable done) {
        if (Build.VERSION.SDK_INT < 33 || Ui.safe) return false;
        View v = in ? closing : editor;
        android.graphics.RuntimeShader s;
        try { s = new android.graphics.RuntimeShader(DROP); }
        catch (RuntimeException e) { android.util.Log.w("OverlayService", "Drop shader unavailable", e); return false; }
        WindowManager.LayoutParams bp = (WindowManager.LayoutParams) bubble.getLayoutParams();
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        s.setFloatUniform("size", v.getWidth(), v.getHeight());
        s.setFloatUniform("target", bp.x + bp.width / 2f - at[0], bp.y + bp.height / 2f - at[1]);
        s.setFloatUniform("r0", bp.width * BubbleView.BODY);
        Spring.Out apply = p -> {
            float t = Math.max(0, Math.min(1, p));
            s.setFloatUniform("t", t);
            v.setRenderEffect(t < .0005f ? null : android.graphics.RenderEffect.createRuntimeShaderEffect(s, "src"));
        };
        Spring sp = new Spring(in ? .62f : .6f, in ? 1 : .9f, .0005f, apply);
        sp.snap(in ? 0 : 1);
        apply.set(in ? 0 : 1);                           // 湧出：第一幀就是縮在懸浮球裡
        flows.add(sp);
        sp.then(() -> { if (done != null) done.run(); else { flows.remove(sp); v.setRenderEffect(null); } }).to(in ? 1 : 0);
        if (in) h.postDelayed(() -> { if (flows.contains(sp)) { popBubble(true); bubble.splash(); } }, 420);   // 水滴流到時懸浮球鼓一下
        return true;
    }

    /** 湧出結束：清掉動畫留下的軸心、模糊。 */
    private void settleFlow(java.util.List<View> parts) {
        flows.clear();
        for (View v : parts) {
            v.setScaleX(1);
            v.setScaleY(1);
            v.setAlpha(1);
            if (Build.VERSION.SDK_INT >= 31) v.setRenderEffect(null);
        }
        if (canvas != null) { canvas.dim = 1; canvas.invalidate(); }
    }

    private static float smooth(float a, float b, float x) {
        float t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /** show = true：懸浮球從小鼓起來（帶一點回彈）；false：縮小消失。 */
    private void popBubble(boolean show) {
        if (bubblePop != null) bubblePop.stop();
        bubblePop = new Spring(show ? .42f : .22f, show ? .52f : 1, .002f, k -> {
            bubble.setScaleX(k);
            bubble.setScaleY(k);
            bubble.setAlpha(store.bubbleAlpha * Math.max(0, Math.min(1, k * 1.6f)));
        });
        bubble.setVisibility(View.VISIBLE);
        bubblePop.snap(show ? .35f : 1);
        if (show) bubblePop.to(1);
        else bubblePop.then(() -> { if (editor != null) bubble.setVisibility(View.GONE); }).to(0);
    }

    private void saveAndSend() {
        Profile p = store.current();
        boolean portrait = editSize.x < editSize.y;
        if (portrait && p.screenW > p.screenH && android.os.SystemClock.elapsedRealtime() > confirmUntil) {
            confirmUntil = android.os.SystemClock.elapsedRealtime() + 5000;
            toast("Раскладка для альбомного режима. Для сохранения в портретном нажмите ещё раз в течение 5 сек");
            return;
        }
        commit();
        // 只有按保存才更新螢幕方向，只是打開看看不會改壞鍵位
        p.screenW = editSize.x;
        p.screenH = editSize.y;
        p.rotation = display.getRotation();
        last = snapshot(p);                              // 螢幕方向不算一步可復原的修改
        store.save();
        if (!usb.connected()) { toast("Сохранено на телефоне, но S3-B не подключена"); return; }
        waitingResult = true;
        usb.sendProfile(p);
        h.postDelayed(() -> { if (waitingResult) { waitingResult = false; toast("S3-B не отвечает, нажмите «Сохранить» ещё раз"); } }, 2000);
    }

    @Override public void onProfileResult(int r) {
        if (!waitingResult) return;
        waitingResult = false;
        toast(r == 1 ? "Записано в S3-B" : r == 2 ? "Применено, но ошибка записи во flash S3-B"
                : store.current().hasBag() ? "Старая прошивка S3-B не поддерживает «Рюкзак» — обновите её" : "S3-B отклонила раскладку");
    }

    private void addNode(int type) {
        Profile p = store.current();
        if (p.nodes.size() >= Profile.MAX_NODES) { toast("Максимум " + Profile.MAX_NODES + " кнопок"); return; }
        Profile.Node n = new Profile.Node(type, 0, .5f, .5f);
        p.nodes.add(n);
        select(n);
    }

    private void select(Object item) { commit(); canvas.selected = item; canvas.invalidate(); showPanel(item); }

    // ---- 復原：每次改完和上一份比較，不同就記下

    private static String snapshot(Profile p) {
        try { return Store.toJson(p).toString(); } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }

    private void commit() {
        String now = snapshot(store.current());
        if (!now.equals(last)) {
            history.push(last);
            if (history.size() > 100) history.removeLast();
            last = now;
        }
        undo.setEnabled(!history.isEmpty());
        undo.setAlpha(history.isEmpty() ? .4f : 1);
        onStatus();
    }

    private void undo() {
        commit();
        if (history.isEmpty()) return;
        last = history.pop();
        try { store.current().copyFrom(Store.fromJson(new org.json.JSONObject(last))); }
        catch (org.json.JSONException e) { throw new IllegalStateException(e); }
        select(null);                                    // 節點物件已換新，關掉面板
    }

    // ---- 面板

    private void showPanel(Object item) {
        capture = null;
        captureButton = null;
        picker = null;
        fields.clear();
        panel.removeAllViews();
        boolean was = panelBox.getVisibility() == View.VISIBLE && panelShow.target == 1;
        barShow.to(item == null ? 1 : 0);                // 面板會蓋住工具列，先收起來
        if (item == null) {
            panelShow.then(() -> { if (panelShow.target == 0) panelBox.setVisibility(View.GONE); }).to(0);
            return;
        }
        panelBox.setVisibility(View.VISIBLE);
        Profile p = store.current();

        // 面板放在選中項目的另一側，避免擋住它
        float cx = item instanceof Profile.Node ? ((Profile.Node) item).x : item == EditorView.JOYSTICK ? p.joyX
                : item == EditorView.CURSOR ? p.cursorX : p.lookX + p.lookW / 2;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panelBox.getLayoutParams();
        int side = cx < .5f ? Gravity.RIGHT : Gravity.LEFT;
        lp.gravity = Gravity.CENTER_VERTICAL | side;
        panelBox.setLayoutParams(lp);
        if (!was || side != panelSide) { panelSide = side; panelShow.then(null).snap(0); panelShow.to(1); }
        panelTitle.setText(item instanceof Profile.Node ? "Кнопка" : item == EditorView.JOYSTICK ? "Стик движения" : item == EditorView.CURSOR ? "Курсор" : "Обзор");
        float screenH = editSize.y;

        if (item instanceof Profile.Node) {
            Profile.Node n = (Profile.Node) item;
            Button key = keyField("Клавиша", n.code, c -> n.code = c);
            Runnable again = () -> h.post(() -> { if (canvas != null && canvas.selected == n) showPanel(n); });
            ui.segments(panel, "Тип действия", new String[]{"Удерж.", "Перекл.", "Свайп", "Мульти"}, n.type <= 4 ? n.type - 1 : -1,
                    k -> { n.type = k + 1; canvas.invalidate(); commit(); again.run(); });
            ui.segments(panel, "Доп. типы", new String[]{"Рюкзак", "Макрос", "Своб.обзор"}, n.type >= 5 ? n.type - 5 : -1,
                    k -> { n.type = k + 5; canvas.invalidate(); commit(); again.run(); });
            ui.note(panel, n.type == Profile.MENU ? "Удержание: сразу переводит мышь в управление пальцем внутри пунктирного круга; отпускание — убирает палец."
                    : n.type == Profile.FREELOOK ? "Свободный обзор: при нажатии сразу двигает палец от центра кнопки по всему экрану; при отпускании убирает палец."
                    : n.type == Profile.MACRO ? "Макрос из 2 касаний: при нажатии тапает точку 1, ждёт заданную паузу и тапает точку 2 (1 раз за нажатие)."
                    : n.type == Profile.BAG ? (n.bagHold ? "Удержание: нажимает «Откр» и показывает курсор. Отпускание: нажимает «Выкл» и скрывает курсор." : "Нажатие: нажимает «Откр» и показывает курсор. Повторное нажатие: нажимает «Выкл» и скрывает курсор.")
                      + " Совместите «Откр» с кнопкой рюкзака, а «Выкл» — с крестиком закрытия."
                    : "Удерж.: пока нажата клавиша. Перекл.: нажал — держит, нажал — отпустил. Свайп: проводит к синей точке.", ui.sub);
            boolean wheel = n.code == 0xF5 || n.code == 0xF6;
            if (n.type == Profile.BAG)
                ui.segments(panel, "Режим рюкзака", new String[]{"Переключение", "Удержание"}, n.bagHold ? 1 : 0, k -> { n.bagHold = k == 1; commit(); again.run(); });
            if (n.type == Profile.MACRO) {
                ui.slider(panel, "Задержка между 1 и 2", "%.0f ms", n.holdMs, 20, 2000, false, v -> n.holdMs = Math.round(v / 10) * 10, this::commit);
            }
            if (n.type == Profile.HOLD && !wheel) {
                ui.segments(panel, "При нажатии", new String[]{"Удерж.", "Тап+удерж.", "Турбо", "По отпуску"}, n.mode,
                        k -> { n.mode = k; commit(); again.run(); });
                ui.note(panel, MODE_NOTES[n.mode], ui.sub);
                if (n.mode == Profile.MODE_REPEAT)
                    ui.slider(panel, "Интервал повтора", "%.0f ms", n.repeatMs, Profile.REPEAT_MIN, 1000, true, v -> n.repeatMs = Math.round(v), this::commit);
                if (n.mode != Profile.MODE_TAP_RELEASE) {
                    ui.slider(panel, "Задержка нажатия", "%.0f ms", n.holdMs, 0, 2000, false, v -> n.holdMs = Math.round(v / 10) * 10, this::commit);
                    ui.note(panel, "Если отпустить клавишу раньше этой задержки — касание отменится. 0 = мгновенно.", ui.sub);
                }
                if (n.mode == Profile.MODE_HOLD || n.mode == Profile.MODE_TAP_PRESS) {
                    ui.slider(panel, "Задержка отпускания", "%.0f ms", n.releaseMs, 0, 2000, false, v -> n.releaseMs = Math.round(v / 10) * 10, this::commit);
                }
            }
            float shortSide = Math.min(editSize.x, editSize.y);
            ui.slider(panel, "Размер кнопки", "%.0f dp", n.size * shortSide * 2 / dp, 16, 120, false,
                    v -> { n.size = v * dp / 2 / shortSide; canvas.invalidate(); }, this::commit);
            ui.slider(panel, "Разброс касания", "%.0f px", n.radius, 1, 30, false, v -> n.radius = Math.round(v), this::commit);
            ui.note(panel, "Случайное смещение точки нажатия в пикселях от центра (анти-детект). По умолчанию 5.", ui.sub);
            if (n.type == Profile.MENU || n.type == Profile.FREELOOK) {
                if (n.type == Profile.MENU) {
                    ui.slider(panel, "Радиус колеса", "%.0f dp", n.menuR * screenH / dp, 30, 400, false,
                            v -> { n.menuR = v * dp / screenH; canvas.invalidate(); }, this::commit);
                    ui.note(panel, "Пунктирный круг ограничивает максимальный ход пальца при выборе сектора.", ui.sub);
                }
                ui.slider(panel, "Чувствительность обзора", "%.2f", n.menuSens, .2f, 5, true, v -> n.menuSens = v, this::commit);
            }
            ui.toggle(panel, "Сброс пальца камеры", "При нажатии клавиши отпускает палец камеры и возвращает его через заданную паузу.", n.resetLook,
                    v -> { n.resetLook = v; commit(); again.run(); });
            if (n.resetLook)
                ui.slider(panel, "Пауза возврата камеры", "%.0f ms", n.resetLookMs, 0, 1000, false, v -> n.resetLookMs = Math.round(v / 10) * 10, this::commit);
            ui.toggle(panel, "Сброс пальца джойстика", "При нажатии клавиши отпускает джойстик и нажимает снова через заданную паузу.", n.resetJoy,
                    v -> { n.resetJoy = v; commit(); again.run(); });
            if (n.resetJoy)
                ui.slider(panel, "Пауза возврата джойстика", "%.0f ms", n.resetJoyMs, 0, 1000, false, v -> n.resetJoyMs = Math.round(v / 10) * 10, this::commit);
            ui.toggle(panel, "Переключить курсор мыши", "При нажатии клавиши включает или выключает виртуальный курсор.", n.toggleCur,
                    v -> { n.toggleCur = v; commit(); again.run(); });
            if (n.toggleCur)
                ui.slider(panel, "Задержка откл. курсора", "%.0f ms", n.curOffMs, 0, 1000, false, v -> n.curOffMs = Math.round(v / 10) * 10, this::commit);
            ui.segments(panel, "Группа вытеснения", new String[]{"Нет", "Гр. 1", "Гр. 2", "Гр. 3"}, n.group,
                    k -> { n.group = k; commit(); again.run(); });
            if (n.group > 0) {
                ui.slider(panel, "Зазор переключения", "%.0f ms", p.groupGapMs, 0, 200, false,
                        v -> p.groupGapMs = Math.round(v / 5) * 5, this::commit);
                ui.note(panel, "В группе активна только последняя нажатая кнопка. При её отпускании возвращается зажатая ранее.", ui.sub);
            }
            remove("Удалить кнопку", () -> p.nodes.remove(n));
            if (n.code == 0) key.performClick();          // 新按鍵直接等待綁定
        } else if (item == EditorView.JOYSTICK) {
            String[] names = {"Вверх", "Влево", "Вниз", "Вправо"};
            for (int i = 0; i < 4; i++) { int k = i; keyField(names[i], p.joyCodes[i], c -> p.joyCodes[k] = c); }
            ui.slider(panel, "Размер стика", "%.0f dp", p.joyR * screenH * 2 / dp, 60, 600, false,
                    v -> { p.setJoyR(Math.max(.04f, Math.min(.4f, v * dp / 2 / screenH))); canvas.invalidate(); }, this::commit);
            ui.toggle(panel, "Бег на Shift", "Совместите зелёный круг со стиком в игре, а кнопку бега перетащите на иконку спринта. " + (p.sprintToggle ? "Нажмите Shift для включения/выключения бега при движении вперёд." : "Удерживайте Shift + вперёд для бега."), p.sprintOn,
                    v -> { p.sprintOn = v; canvas.invalidate(); commit(); h.post(() -> { if (canvas != null) showPanel(EditorView.JOYSTICK); }); });
            if (p.sprintOn) {
                ui.segments(panel, "Режим бега", new String[]{"Удерживать Shift", "Переключать"}, p.sprintToggle ? 1 : 0,
                        k -> { p.sprintToggle = k == 1; commit(); h.post(() -> { if (canvas != null) showPanel(EditorView.JOYSTICK); }); });
                ui.slider(panel, "Размер кнопки бега", "%.0f dp", p.sprintR() * screenH * 2 / dp, 20, 240, false,
                        v -> { p.sprintSize = Math.max(.012f, Math.min(.3f, v * dp / 2 / screenH)); canvas.invalidate(); }, this::commit);
                ui.note(panel, "Размеры кругов задаются раздельно (можно тянуть за синие точки справа). При беге палец ведётся точно в центр кнопки бега.", ui.sub);
                ui.slider(panel, "Угол при диагонали", "%.0f°", p.sprintAngle, 0, 80, false, v -> p.sprintAngle = Math.round(v), this::commit);
                ui.note(panel, "Угол отклонения при нажатии «влево/вправо» во время бега. Если персонаж останавливается — уменьшите угол.", ui.sub);
            }
            ui.toggle(panel, "Случайный центр стика", "Для игр с плавающим стиком: центр выбирается случайно внутри пунктирной рамки. Не включайте для фиксированного стика.", p.joyRangeOn,
                    v -> { p.joyRangeOn = v; if (v) p.fitRange(); canvas.invalidate(); commit();
                           h.post(() -> { if (canvas != null) showPanel(EditorView.JOYSTICK); }); });
            if (p.joyRangeOn) ui.note(panel, "Перетащите пунктирную рамку, размер меняется за правый нижний угол.", ui.sub);
            remove("Удалить стик", () -> p.joyOn = false);
        } else if (item == EditorView.CURSOR) {
            ui.note(panel, (p.cursorHold ? "Удерживайте «" + Keys.name(p.toggleCode) + "» для показа курсора." : "Нажмите «" + Keys.name(p.toggleCode) + "» чтобы показать/скрыть курсор.")
                    + " Курсор всегда появляется из этого перекрестия (его можно перетащить). Клавиша и режим меняются в настройках.", ui.text);
            ui.slider(panel, "Чувствительность курсора", "%.2f", p.cursorSens, .3f, 3.5f, true, v -> p.cursorSens = Profile.snapCursorSens(v), this::commit);
            ui.note(panel, "1.00 = перемещение 1:1 с мышью. Настраивается отдельно для каждой игры (для iOS скорость задаётся в AssistiveTouch).", ui.sub);
            Button center = ui.button("В центр экрана", false, () -> { p.cursorX = p.cursorY = .5f; canvas.invalidate(); commit(); });
            LinearLayout.LayoutParams lp2 = Ui.lp(-1, -2, 0);
            lp2.topMargin = ui.px(10);
            panel.addView(center, lp2);
        } else {
            ui.lookSettings(panel, p, () -> {
                if (canvas != null) canvas.invalidate();
                commit();
                h.post(() -> { if (canvas != null && canvas.selected == EditorView.LOOK) showPanel(EditorView.LOOK); });
            });
            Button center = ui.button("Старт в центр зоны", false, () -> {
                if (p.lookZoneOn) {
                    p.lookStartX = Math.max(0, Math.min(1 - p.lookStartW, p.lookX + (p.lookW - p.lookStartW) / 2));
                    p.lookStartY = Math.max(0, Math.min(1 - p.lookStartH, p.lookY + (p.lookH - p.lookStartH) / 2));
                } else {
                    p.lookStartX = p.lookX + p.lookW / 2;
                    p.lookStartY = p.lookY + p.lookH / 2;
                }
                canvas.invalidate();
                commit();
            });
            LinearLayout.LayoutParams lp2 = Ui.lp(-1, -2, 0);
            lp2.topMargin = ui.px(10);
            panel.addView(center, lp2);
            remove("Удалить зону обзора", () -> p.lookOn = false);
        }
        panelScroll.scrollTo(0, 0);
    }

    private static final String[] MODE_NOTES = {
        "Палец удерживается, пока нажата клавиша.",
        "Сначала делает короткий тап, затем удерживает до отпускания.",
        "Многократно нажимает, пока клавиша удерживается.",
        "Срабатывает одиночным нажатием только в момент отпускания клавиши.",
    };

    /** 可以復原，所以不再跳確認視窗。 */
    private void remove(String name, Runnable r) {
        Button b = ui.button(name, false, () -> { r.run(); select(null); toast("Удалено — можно вернуть кнопкой «Отмена»"); });
        b.setTextColor(ui.danger);
        LinearLayout.LayoutParams lp = Ui.lp(-1, -2, 0);
        lp.topMargin = lp.bottomMargin = ui.px(12);
        panel.addView(b, lp);
    }

    /** 點一下開始等待，按鍵盤或從下方選，綁定一次就結束，之後誤按不會改掉。 */
    private Button keyField(String name, int code, IntConsumer set) {
        LinearLayout box = ui.column();
        Button b = ui.button(name + "　" + Keys.name(code), false, null);
        b.setTextColor(ui.text);
        TextView note = ui.text("", 14, ui.warn, false);
        LinearLayout.LayoutParams lp = Ui.lp(-1, -2, 0);
        lp.topMargin = ui.px(6);
        box.addView(b, lp);
        box.addView(note);
        panel.addView(box);
        int[] now = {code};
        Runnable show = () -> {
            java.util.List<String> u = store.current().uses(now[0]);
            b.setText(name + "　" + Keys.name(now[0]));
            b.setTextColor(ui.text);
            note.setText("⚠ Также назначено: " + String.join(", ", u));
            note.setVisibility(u.size() > 1 ? View.VISIBLE : View.GONE);
        };
        show.run();
        fields.put(b, show);
        b.setOnClickListener(v -> {
            boolean again = captureButton == b;
            endCapture();
            if (again) return;                           // 再點一次取消
            captureButton = b;
            b.setText(name + "  Нажмите клавишу или выберите");
            b.setTextColor(ui.accent);
            capture = c -> { set.accept(c); now[0] = c; endCapture(); canvas.invalidate(); commit(); };
            picker = keyPicker();
            box.addView(picker);
        });
        return b;
    }

    private void endCapture() {
        if (picker != null) ((ViewGroup) picker.getParent()).removeView(picker);
        picker = null;
        capture = null;
        captureButton = null;
        for (Runnable r : fields.values()) r.run();       // 重複提示可能影響其他欄位
    }

    private View keyPicker() {
        LinearLayout all = ui.column();
        ui.note(all, "Левая кнопка мыши (LMB) используется для интерфейса — её можно выбрать только здесь.", ui.sub);
        for (Map.Entry<String, int[]> g : Keys.GROUPS.entrySet()) {
            TextView t = ui.text(g.getKey(), 14, ui.sub, true);
            t.setPadding(0, ui.px(8), 0, ui.px(2));
            all.addView(t);
            GridLayout grid = new GridLayout(ui.c);
            grid.setColumnCount(4);
            for (int code : g.getValue()) {
                Button b = ui.button(Keys.name(code), false, () -> { if (capture != null) capture.accept(code); });
                b.setTextColor(ui.text);
                b.setTextSize(14);
                b.setPadding(0, 0, 0, 0);
                GridLayout.LayoutParams gp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
                gp.width = 0;
                gp.setMargins(ui.px(2), ui.px(2), ui.px(2), ui.px(2));
                grid.addView(b, gp);
            }
            all.addView(grid, Ui.lp(-1, -2, 0));
        }
        return all;
    }

    @Override public void onKey(int code, boolean down) {
        // 左鍵要用來操作介面，不自動綁定
        if (editor != null && capture != null && down && code != Keys.MOUSE_LEFT) capture.accept(code);
    }

    @Override public void onStatus() { if (!usb.connected()) hideCursor(); if (editor != null) showStatus(); }

    private void showStatus() {
        boolean unsaved = usb.boardKnown() && !usb.onBoard(store.current());
        String t = (usb.links() < 3 ? usb.describe() : "") + (unsaved ? (usb.links() < 3 ? "\n" : "") + "Есть несохранённые изменения (не записано в S3-B)" : "");
        status.setText(t);
        status.setVisibility(t.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
