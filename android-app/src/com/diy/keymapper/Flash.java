package com.diy.keymapper;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * APP 燒錄：從伺服器拿固件，經 USB 寫進板子。整個 APP 只有一份（轉螢幕、重建頁面時工作照跑）。
 *
 *   S3-B：手機平常就接著 S3-B 的 USB 口 → 送廠商請求讓它重開進 ROM 下載模式（USB-Serial-JTAG，303A:1001）→ 同一條線燒
 *   S3-A：手機接 S3-A 的 COM 口（CH343，CDC 串口）→ DTR／RTS 自動進下載模式 → 115200 燒（S3-A 的 USB 口會對外輸出 5V，不能接手機）
 *   已經在下載模式的板子（按住 BOOT 開機）也直接燒
 */
final class Flash {
    static final int IDLE = 0, RUNNING = 1, DONE = 2, FAILED = 3;
    static final String[] STEPS = {"Загрузка", "Связь", "Стирание", "Запись", "Проверка", "Рестарт"};
    static final int S_DOWNLOAD = 0, S_CONNECT = 1, S_ERASE = 2, S_WRITE = 3, S_VERIFY = 4, S_RESET = 5;
    private static final float[] WEIGHT = {.10f, .05f, .12f, .63f, .08f, .02f};
    private static final String PERMISSION = "com.diy.keymapper.FLASH_PERMISSION";
    private static final String PREFS = "flash";

    interface Listener { void changed(); }

    private static Flash instance;
    private final Context ctx;
    private final UsbManager usb;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.CopyOnWriteArrayList<Listener> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    // 給畫面讀（主執行緒）
    volatile int state = IDLE, step;
    volatile float fraction;                            // 目前這一步完成多少（0..1）
    volatile boolean indeterminate;                     // 不知道進度（ROM 擦除時）
    volatile String title = "", detail = "";
    volatile boolean targetB = true;
    volatile int mode = EspRom.AUTO;                    // 自動／更新／全量
    List<Firmware> firmwares;
    String listError;
    private boolean loading;
    private long lastPost;

    static synchronized Flash get(Context c) {
        if (instance == null) instance = new Flash(c.getApplicationContext());
        return instance;
    }

    private Flash(Context c) {
        ctx = c;
        usb = (UsbManager) c.getSystemService(Context.USB_SERVICE);
    }

    void add(Listener l) { listeners.add(l); }
    void remove(Listener l) { listeners.remove(l); }

    private void post(boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastPost < 33) return;      // 進度最多每秒 30 次
        lastPost = now;
        main.post(() -> { for (Listener l : listeners) l.changed(); });
    }

    /** 整體進度 0..1（各步驟按預估時間加權）。 */
    float overall() {
        if (state == DONE) return 1;
        float t = 0;
        for (int i = 0; i < step && i < WEIGHT.length; i++) t += WEIGHT[i];
        return t + WEIGHT[Math.min(step, WEIGHT.length - 1)] * Math.max(0, Math.min(1, fraction));
    }

    Firmware firmware(boolean b) {
        if (firmwares != null) for (Firmware f : firmwares) if (f.forBoard(b)) return f;
        return null;
    }

    /** 讀伺服器的固件清單（已經有就不再讀，除非 force）。 */
    void loadList(boolean force) {
        if (loading || (firmwares != null && !force)) return;
        loading = true;
        listError = null;
        new Thread(() -> {
            try { List<Firmware> l = Firmware.list(); main.post(() -> { firmwares = l; loading = false; post(true); }); }
            catch (IOException e) { String m = e.getMessage(); main.post(() -> { listError = m; loading = false; post(true); }); }
        }, "fw-list").start();
    }

    boolean loading() { return loading; }

    // ------------------------------------------------------------ 手機上接著什麼

    static final int NONE = 0, BOARD_B = 1, BOARD_B_IOS = 2, ROM = 3, SERIAL = 4;

    /** 目前接著的裝置（燒錄頁的狀態卡片用）。 */
    int attached() {
        int best = NONE;
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (UsbSerial.isEspRom(d)) return ROM;
            if (d.getVendorId() == UsbLink.VID && d.getProductId() == UsbLink.PID) best = BOARD_B;
            else if (d.getVendorId() == UsbLink.VID && d.getProductId() == UsbLink.PID_IOS && best != BOARD_B) best = BOARD_B_IOS;
            else if (best == NONE && UsbSerial.isSerial(d)) best = SERIAL;
        }
        return best;
    }

    private UsbDevice find(int kind) {
        for (UsbDevice d : usb.getDeviceList().values()) {
            boolean rom = UsbSerial.isEspRom(d);
            if (kind == ROM && rom) return d;
            if (kind == SERIAL && !rom && d.getVendorId() != UsbLink.VID && UsbSerial.isSerial(d)) return d;
            if (kind == BOARD_B && d.getVendorId() == UsbLink.VID && (d.getProductId() == UsbLink.PID || d.getProductId() == UsbLink.PID_IOS)) return d;
        }
        return null;
    }

    /** 記住的 S3-B（APP 連過的 S3-B 的 MAC），用來認出接在 COM 口上的是哪塊板。 */
    static void rememberB(Context c, String mac) {
        if (mac == null || mac.length() != 12) return;
        android.content.SharedPreferences p = c.getSharedPreferences(PREFS, 0);
        java.util.Set<String> s = new java.util.HashSet<>(p.getStringSet("b", java.util.Collections.emptySet()));
        if (s.add(mac.toUpperCase())) p.edit().putStringSet("b", s).apply();
    }

    private boolean knownB(String mac) { return ctx.getSharedPreferences(PREFS, 0).getStringSet("b", java.util.Collections.emptySet()).contains(mac); }

    // ------------------------------------------------------------ 燒錄

    void reset() {
        if (state == RUNNING) return;
        state = IDLE;
        post(true);
    }

    void start(Firmware fw, boolean b, int how) {
        if (state == RUNNING) return;
        targetB = b;
        mode = how;
        state = RUNNING;
        set(S_DOWNLOAD, 0, "Загрузка прошивки", fw.name + " · " + fw.version);
        new Thread(() -> run(fw), "flash").start();
    }

    private void set(int s, float f, String t, String d) {
        step = s;
        fraction = f;
        indeterminate = false;
        if (t != null) title = t;
        if (d != null) detail = d;
        post(true);
    }

    private void progress(float f, String d) {
        fraction = f;
        if (d != null) detail = d;
        post(false);
    }

    private static String kb(long n) { return n >= 1 << 20 ? String.format("%.1f MB", n / 1048576f) : (n / 1024) + " KB"; }

    private void run(Firmware fw) {
        UsbSerial port = null;
        boolean native_ = false;
        try {
            byte[] img = fw.fetch(ctx, (d, t) -> progress(t > 0 ? (float) d / t : 0, kb(d) + (t > 0 ? " / " + kb(t) : "")));
            if (fw.offset == 0 && (img.length < 16 || (img[0] & 0xFF) != 0xE9 || img[12] != EspRom.CHIP_S3))
                throw new IOException("Эта прошивка не для ESP32-S3");

            set(S_CONNECT, 0, "Подключение к плате", "");
            UsbDevice dev = find(ROM);
            boolean viaRequest = false;
            if (dev == null && targetB && find(BOARD_B) != null) {
                UsbDevice b = find(BOARD_B);
                progress(.2f, "Перевод S3-B в режим загрузки");
                if (!permit(b)) throw new IOException("Нет разрешения на USB");
                int r = UsbLink.get(ctx).requestDownload(b);
                if (r < 0) throw new IOException("Старая прошивка S3-B не поддерживает вход в загрузчик из приложения. Прошейте один раз через COM-порт, дальше можно по USB.");
                dev = waitFor(ROM, 8000);
                if (dev == null) throw new IOException("S3-B не перешла в режим загрузки. Переподключите кабель и повторите");
                viaRequest = true;
            }
            if (dev == null) dev = find(SERIAL);
            if (dev == null) throw new IOException(targetB
                    ? "S3-B не найдена. Подключите телефон к USB-порту или COM-порту S3-B"
                    : "S3-A не найдена. Подключите телефон к COM-порту S3-A (не к её USB-порту)");
            native_ = UsbSerial.isEspRom(dev);
            progress(.4f, native_ ? "Режим USB-загрузки" : "COM-порт, вход в режим загрузки");
            if (!permit(dev)) throw new IOException("Нет разрешения на USB");
            port = UsbSerial.open(usb, dev);
            EspRom rom = new EspRom(port);
            boolean synced;
            if (native_) {
                synced = rom.sync(20);
            } else {
                port.baud(115200);
                synced = false;
                for (int i = 0; i < 4 && !synced; i++) {
                    rom.resetIntoBootloader();
                    EspRom.sleep(150);
                    synced = rom.sync(6);
                }
            }
            if (!synced) throw new IOException(native_ ? "Плата не отвечает. Переподключите кабель и повторите"
                    : "Плата не вошла в режим загрузки. Зажмите BOOT, нажмите RST (или EN), отпустите BOOT и повторите");
            progress(.7f, "Подключено");
            int chip = rom.chipId();
            if (chip >= 0 && chip != EspRom.CHIP_S3) throw new IOException("Эта плата не ESP32-S3");
            String mac = rom.mac();
            boolean isB = viaRequest || knownB(mac);
            if (viaRequest) rememberB(ctx, mac);
            if (isB && !targetB) {
                reboot(rom, native_);
                throw new IOException("Подключена S3-B (" + pretty(mac) + "), прошивка S3-A не подходит. Плата не изменена");
            }
            if (native_) rom.disableWatchdogs();
            rom.attachFlash(16 << 20);
            progress(1, (isB ? "S3-B · " : "") + pretty(mac));

            progress(.85f, "Проверка прошивки на плате");
            int app = EspRom.appOffset(img);
            if (mode != EspRom.FULL && app > 0 && fw.offset == 0 && rom.boardIs(app, targetB ? "input_side" : "touch_side")) {
                reboot(rom, native_);
                throw new IOException("На плате прошивка от " + (targetB ? "S3-A" : "S3-B") + ", а выбрана «" + (targetB ? "S3-B" : "S3-A")
                        + "». Плата не изменена. Выберите нужную плату или режим «Полная», если хотите перезаписать.");
            }
            EspRom.Plan plan = rom.plan(img, fw.offset, mode);
            if (plan.same) {
                set(S_RESET, 0, "Перезагрузка", plan.why);
                reboot(rom, native_);
                finish(DONE, "Уже актуальная версия", "На плате уже установлена " + fw.version + ", без изменений");
                return;
            }
            String how = plan.full ? " (полная)" : " (обновление)";
            progress(1, plan.why);
            List<EspRom.Region> regions = plan.regions;
            long total = 0, done = 0;
            for (EspRom.Region r : regions) total += r.data.length;
            final long all = total;
            for (EspRom.Region r : regions) {
                long before = done;
                rom.write(r, before, all, (stage, d, t) -> {
                    if (stage == EspRom.STAGE_ERASE) {
                        if (step != S_ERASE) set(S_ERASE, 0, "Стирание" + how, plan.why);
                        indeterminate = true;
                        post(true);
                    } else {
                        if (step != S_WRITE) set(S_WRITE, 0, "Запись" + how, null);
                        progress((float) d / t, kb(d) + " / " + kb(t));
                    }
                });
                done += r.data.length;
            }
            set(S_VERIFY, 0, "Проверка", "Сверка записанных данных");
            for (int i = 0; i < regions.size(); i++) {
                rom.verify(regions.get(i));
                progress((i + 1f) / regions.size(), null);
            }
            set(S_RESET, 0, "Перезагрузка", "");
            reboot(rom, native_);
            String note = plan.full ? (plan.fresh && mode != EspRom.FULL ? "первая прошивка, полная запись" : "полная запись, раскладки сброшены")
                    : "обновлена только прошивка (" + kb(total) + "), раскладки сохранены";
            finish(DONE, "Прошивка завершена", fw.version + " · " + note);
        } catch (IOException | RuntimeException e) {
            String m = e.getMessage();
            finish(FAILED, "Прошивка не завершена", m == null ? e.toString() : m);
        } finally {
            if (port != null) port.close();
        }
    }

    private void reboot(EspRom rom, boolean native_) {
        if (native_) rom.watchdogReset();
        else try { rom.rtsReset(); } catch (IOException ignored) { }
    }

    private void finish(int s, String t, String d) {
        main.post(() -> {
            state = s;
            if (s == DONE) { step = S_RESET; fraction = 1; }
            indeterminate = false;
            title = t;
            detail = d;
            post(true);
        });
    }

    private static String pretty(String mac) { return mac.replaceAll("(..)(?!$)", "$1:").toLowerCase(); }

    private UsbDevice waitFor(int kind, long ms) {
        long end = SystemClock.uptimeMillis() + ms;
        while (SystemClock.uptimeMillis() < end) {
            UsbDevice d = find(kind);
            if (d != null) return d;
            EspRom.sleep(150);
        }
        return null;
    }

    /** 要 USB 權限並等使用者回應（最多一分鐘）。 */
    private boolean permit(UsbDevice d) {
        if (usb.hasPermission(d)) return true;
        String old = detail;
        progress(fraction, "Нажмите «Разрешить» во всплывающем окне");
        CountDownLatch done = new CountDownLatch(1);
        boolean[] ok = {false};
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                ok[0] = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                done.countDown();
            }
        };
        ctx.registerReceiver(r, new IntentFilter(PERMISSION));
        try {
            int fl = android.os.Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            usb.requestPermission(d, PendingIntent.getBroadcast(ctx, 1, new Intent(PERMISSION).setPackage(ctx.getPackageName()), fl));
            done.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        } finally {
            ctx.unregisterReceiver(r);
        }
        progress(fraction, old);
        return ok[0] || usb.hasPermission(d);
    }
}
