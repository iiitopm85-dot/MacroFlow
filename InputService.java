package com.macroflow.app;

import java.util.concurrent.TimeUnit;

public class InputService extends IInputService.Stub {

    public InputService() {
    }

    private synchronized boolean execute(String... args) {
        Process process = null;

        try {
            process = new ProcessBuilder(args)
                    .redirectErrorStream(true)
                    .start();

            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }

            return process.exitValue() == 0;

        } catch (Exception e) {
            return false;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private int coordinate(int value) {
        return Math.max(0, Math.min(20000, value));
    }

    @Override
    public boolean tap(int x, int y) {
        return execute(
                "/system/bin/input",
                "tap",
                String.valueOf(coordinate(x)),
                String.valueOf(coordinate(y))
        );
    }

    @Override
    public boolean key(int code) {
        if (code < 0 || code > 400) {
            return false;
        }

        return execute(
                "/system/bin/input",
                "keyevent",
                String.valueOf(code)
        );
    }

    @Override
    public boolean swipe(
            int x1,
            int y1,
            int x2,
            int y2,
            int duration
    ) {
        duration = Math.max(20, Math.min(5000, duration));

        return execute(
                "/system/bin/input",
                "swipe",
                String.valueOf(coordinate(x1)),
                String.valueOf(coordinate(y1)),
                String.valueOf(coordinate(x2)),
                String.valueOf(coordinate(y2)),
                String.valueOf(duration)
        );
    }

    @Override
    public boolean mouseTap(int x, int y) {
        return execute(
                "/system/bin/input",
                "mouse",
                "tap",
                String.valueOf(coordinate(x)),
                String.valueOf(coordinate(y))
        );
    }

    @Override
    public void destroy() {
        System.exit(0);
    }
}
