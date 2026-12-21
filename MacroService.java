package com.macroflow.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;

import org.json.*;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import rikka.shizuku.Shizuku;

public class MacroService extends Service {

    private WindowManager wm;

    private final ArrayList<Bubble> bubbles =
            new ArrayList<>();

    private volatile IInputService input;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private Shizuku.UserServiceArgs args;

    private final ServiceConnection connection =
            new ServiceConnection() {

        @Override
        public void onServiceConnected(
                ComponentName name,
                IBinder binder
        ) {
            input = IInputService.Stub.asInterface(binder);
        }

        @Override
        public void onServiceDisconnected(
                ComponentName name
        ) {
            input = null;

            handler.post(() -> {
                for (Bubble bubble : bubbles) {
                    bubble.stop();
                }
            });
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();

        wm = (WindowManager)
                getSystemService(WINDOW_SERVICE);

        NotificationManager nm =
                getSystemService(NotificationManager.class);

        NotificationChannel channel =
                new NotificationChannel(
                        "macro",
                        "MacroFlow",
                        NotificationManager.IMPORTANCE_LOW
                );

        nm.createNotificationChannel(channel);

        Intent open = new Intent(this, MainActivity.class);

        PendingIntent openIntent = PendingIntent.getActivity(
                this,
                10,
                open,
                PendingIntent.FLAG_IMMUTABLE
                        | PendingIntent.FLAG_UPDATE_CURRENT
        );

        Intent stop = new Intent(this, MacroService.class);
        stop.setAction("STOP_ALL");

        PendingIntent stopIntent = PendingIntent.getService(
                this,
                11,
                stop,
                PendingIntent.FLAG_IMMUTABLE
                        | PendingIntent.FLAG_UPDATE_CURRENT
        );

        Notification notification =
                new Notification.Builder(this, "macro")
                        .setContentTitle("MacroFlow")
                        .setContentText("Плавающие кнопки активны")
                        .setSmallIcon(
                                android.R.drawable.ic_media_play
                        )
                        .setContentIntent(openIntent)
                        .setOngoing(true)
                        .addAction(
                                android.R.drawable.ic_delete,
                                "Остановить",
                                stopIntent
                        )
                        .build();

        startForeground(100, notification);

        try {
            args = new Shizuku.UserServiceArgs(
                    new ComponentName(this, InputService.class)
            )
                    .daemon(false)
                    .processNameSuffix("macro_input")
                    .debuggable(false)
                    .version(1);

            Shizuku.bindUserService(args, connection);

        } catch (Exception e) {
            Toast.makeText(
                    this,
                    "Ошибка подключения Shizuku",
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId
    ) {
        if (intent != null &&
                "STOP_ALL".equals(intent.getAction())) {

            disableAll();
            stopSelf();

            return START_NOT_STICKY;
        }

        refresh();

        return START_NOT_STICKY;
    }

    private void disableAll() {
        try {
            SharedPreferences prefs =
                    getSharedPreferences("macros", MODE_PRIVATE);

            JSONArray data = new JSONArray(
                    prefs.getString("items", "[]")
            );

            for (int i = 0; i < data.length(); i++) {
                data.getJSONObject(i).put("enabled", false);
            }

            prefs.edit().putString(
                    "items",
                    data.toString()
            ).apply();

        } catch (Exception ignored) {
        }
    }

    private void refresh() {
        clear();

        if (!android.provider.Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }

        try {
            SharedPreferences prefs =
                    getSharedPreferences("macros", MODE_PRIVATE);

            JSONArray data = new JSONArray(
                    prefs.getString("items", "[]")
            );

            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.getJSONObject(i);

                if (item.optBoolean("enabled", false)) {
                    Bubble bubble = new Bubble(item, i);
                    bubbles.add(bubble);
                }
            }

            if (bubbles.isEmpty()) {
                stopSelf();
            }

        } catch (Exception e) {
            stopSelf();
        }
    }

    private void clear() {
        for (Bubble bubble : bubbles) {
            bubble.remove();
        }

        bubbles.clear();
    }

    private int dp(int value) {
        return (int) (
                value * getResources()
                        .getDisplayMetrics().density
        );
    }

    private class Bubble {

        final JSONObject data;

        final TextView view;

        final WindowManager.LayoutParams params;

        final AtomicBoolean running =
                new AtomicBoolean(false);

        volatile Thread worker;

        int startX;
        int startY;

        float touchX;
        float touchY;

        boolean moved;

        final int mode;

        final String id;

        Bubble(JSONObject data, int index) {
            this.data = data;

            this.id = data.optString(
                    "id",
                    String.valueOf(index)
            );

            mode = data.optInt("mode", 0);

            int size = dp(data.optInt("size", 64));

            view = new TextView(MacroService.this);

            view.setGravity(Gravity.CENTER);
            view.setTextColor(Color.WHITE);
            view.setTextSize(13);
            view.setTypeface(Typeface.DEFAULT_BOLD);

            view.setText(data.optString("label", "M"));

            view.setAlpha(
                    data.optInt("opacity", 85) / 100f
            );

            params = new WindowManager.LayoutParams(
                    size,
                    size,
                    WindowManager.LayoutParams
                            .TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams
                            .FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams
                            .FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT
            );

            params.gravity = Gravity.TOP | Gravity.LEFT;

            SharedPreferences positions =
                    getSharedPreferences("positions", MODE_PRIVATE);

            params.x = positions.getInt(
                    id + "_x",
                    dp(20)
            );

            params.y = positions.getInt(
                    id + "_y",
                    dp(120 + index * 80)
            );

            paint(false);

            view.setOnTouchListener((v, event) -> {

                switch (event.getActionMasked()) {

                    case MotionEvent.ACTION_DOWN:

                        startX = params.x;
                        startY = params.y;

                        touchX = event.getRawX();
                        touchY = event.getRawY();

                        moved = false;

                        if (mode == 0) {
                            start();
                        }

                        return true;

                    case MotionEvent.ACTION_MOVE:

                        float dx = event.getRawX() - touchX;
                        float dy = event.getRawY() - touchY;

                        if (!data.optBoolean("locked", false)
                                && (Math.abs(dx) > dp(9)
                                || Math.abs(dy) > dp(9))) {

                            moved = true;

                            stop();

                            params.x = Math.max(
                                    0,
                                    startX + (int) dx
                            );

                            params.y = Math.max(
                                    0,
                                    startY + (int) dy
                            );

                            try {
                                wm.updateViewLayout(view, params);
                            } catch (Exception ignored) {
                            }
                        }

                        return true;

                    case MotionEvent.ACTION_UP:

                        if (moved) {
                            positions.edit()
                                    .putInt(id + "_x", params.x)
                                    .putInt(id + "_y", params.y)
                                    .apply();

                        } else if (mode == 1) {

                            if (running.get()) {
                                stop();
                            } else {
                                start();
                            }

                        } else if (mode == 2) {
                            start();
                        }

                        if (mode == 0) {
                            stop();
                        }

                        return true;

                    case MotionEvent.ACTION_CANCEL:

                        if (mode == 0) {
                            stop();
                        }

                        return true;
                }

                return false;
            });

            wm.addView(view, params);
        }

        private void paint(boolean active) {
            GradientDrawable shape =
                    new GradientDrawable();

            shape.setShape(GradientDrawable.OVAL);

            int color;

            try {
                color = Color.parseColor(
                        data.optString("color", "#7C3AED")
                );
            } catch (Exception e) {
                color = Color.parseColor("#7C3AED");
            }

            shape.setColor(
                    active
                            ? Color.parseColor("#16A34A")
                            : color
            );

            shape.setStroke(
                    dp(2),
                    active
                            ? Color.WHITE
                            : Color.parseColor("#B8A3FF")
            );

            view.setBackground(shape);
        }

        synchronized void start() {

            if (input == null) {
                Toast.makeText(
                        MacroService.this,
                        "Shizuku не подключён",
                        Toast.LENGTH_SHORT
                ).show();

                return;
            }

            if (worker != null && worker.isAlive()) {
                return;
            }

            running.set(true);

            paint(true);

            worker = new Thread(() -> {

                try {
                    long started = SystemClock.elapsedRealtime();

                    int delay = data.optInt("delay", 0);

                    if (delay > 0) {
                        Thread.sleep(delay);
                    }

                    int count = 0;

                    int repeats = data.optInt("repeat", 0);

                    int interval = Math.max(
                            20,
                            data.optInt("interval", 100)
                    );

                    int timeout = data.optInt("timeout", 0);

                    while (running.get()) {

                        if (timeout > 0 &&
                                SystemClock.elapsedRealtime()
                                        - started >= timeout * 1000L) {
                            break;
                        }

                        performActions();

                        count++;

                        if (mode == 2) {
                            break;
                        }

                        if (repeats > 0 && count >= repeats) {
                            break;
                        }

                        Thread.sleep(interval);
                    }

                } catch (InterruptedException ignored) {

                } catch (Exception e) {

                    handler.post(() ->
                            Toast.makeText(
                                    MacroService.this,
                                    "Ошибка выполнения макроса",
                                    Toast.LENGTH_SHORT
                            ).show()
                    );

                } finally {

                    running.set(false);

                    handler.post(() ->
                            paint(running.get())
                    );
                }
            }, "Macro-" + id);

            worker.start();
        }

        private void performActions() throws Exception {

            String actions = data.optString("actions", "");

            String[] lines = actions.split("\n");

            for (String line : lines) {

                if (!running.get()
                        || Thread.currentThread().isInterrupted()) {
                    return;
                }

                line = line.trim();

                if (line.isEmpty()) {
                    continue;
                }

                String[] parts = line.split("\\s+");

                IInputService service = input;

                if (service == null) {
                    throw new Exception("Shizuku disconnected");
                }

                boolean success = true;

                switch (parts[0]) {

                    case "TAP":
                        success = service.tap(
                                Integer.parseInt(parts[1]),
                                Integer.parseInt(parts[2])
                        );
                        break;

                    case "KEY":
                        success = service.key(
                                Integer.parseInt(parts[1])
                        );
                        break;

                    case "WAIT":
                        Thread.sleep(
                                Math.max(
                                        0,
                                        Math.min(
                                                60000,
                                                Integer.parseInt(parts[1])
                                        )
                                )
                        );
                        break;

                    case "SWIPE":
                        success = service.swipe(
                                Integer.parseInt(parts[1]),
                                Integer.parseInt(parts[2]),
                                Integer.parseInt(parts[3]),
                                Integer.parseInt(parts[4]),
                                Integer.parseInt(parts[5])
                        );
                        break;

                    case "MOUSE":
                        success = service.mouseTap(
                                Integer.parseInt(parts[1]),
                                Integer.parseInt(parts[2])
                        );
                        break;

                    default:
                        throw new Exception("Unknown action");
                }

                if (!success) {
                    throw new Exception("Input failed");
                }
            }
        }

        synchronized void stop() {
            running.set(false);

            if (worker != null) {
                worker.interrupt();
            }

            paint(false);
        }

        void remove() {
            stop();

            try {
                wm.removeView(view);
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onDestroy() {
        clear();

        try {
            if (args != null) {
                Shizuku.unbindUserService(
                        args,
                        connection,
                        true
                );
            }
        } catch (Exception ignored) {
        }

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
