package com.nova5bike.dashboard.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.io.PrintWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Exercises the real settings UI and logger, with a temporary isolated log directory. */
public final class LogStorageDeviceTest extends Instrumentation {
    private Activity activity;
    private Class<?> loggerClass;
    private Object originalLogger, testLogger, originalTheme;
    private File output, fixture, sentinel;
    private final ArrayList<String> checks = new ArrayList<>();
    private CountDownLatch releaseWriter;
    private interface Action { void run() throws Exception; }

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        Throwable failure = null;
        try {
            output = getTargetContext().getExternalFilesDir("qa-log-settings");
            if (output == null || (!output.isDirectory() && !output.mkdirs())) throw new Exception("No QA output");
            getUiAutomation();
            Intent launch = getTargetContext().getPackageManager().getLaunchIntentForPackage(getTargetContext().getPackageName());
            activity = startActivitySync(launch);
            Thread.sleep(1000);
            loggerClass = Class.forName("com.nova5bike.dashboard.RideLog", true, activity.getClassLoader());
            originalLogger = get(loggerClass, null, "shared");
            originalTheme = get(activity.getClass(), activity, "theme");
            fixture = Files.createTempDirectory(getTargetContext().getCacheDir().toPath(), "qa-log-storage-").toFile();
            sentinel = new File(fixture, "do-not-delete.txt");
            Files.write(sentinel.toPath(), "preserve".getBytes(StandardCharsets.UTF_8));
            Context isolated = new ContextWrapper(getTargetContext()) {
                @Override public File getExternalFilesDir(String type) { return fixture; }
            };
            Constructor<?> constructor = loggerClass.getDeclaredConstructor(Context.class);
            constructor.setAccessible(true);
            testLogger = constructor.newInstance(isolated);
            set(loggerClass, null, "shared", testLogger);
            check(originalLogger != null && originalLogger != testLogger, "real log storage preserved separately");
            writerAndQueueChecks();
            for (String theme : new String[]{"DAY", "NIGHT"}) settingsChecks(theme);
            check(sentinel.isFile() && new String(Files.readAllBytes(sentinel.toPath()), StandardCharsets.UTF_8).equals("preserve"), "unrelated files preserved after UI clears");
            ui(() -> check((Boolean) get(get(activity.getClass(), activity, "rideSensors").getClass(),
                    get(activity.getClass(), activity, "rideSensors"), "running"), "sensors still running"));
        } catch (Throwable error) {
            failure = error;
        } finally {
            if (releaseWriter != null) releaseWriter.countDown();
            try {
                if (loggerClass != null && originalLogger != null) set(loggerClass, null, "shared", originalLogger);
                if (testLogger != null) {
                    ThreadPoolExecutor writer = (ThreadPoolExecutor) get(loggerClass, testLogger, "writer");
                    writer.shutdown();
                    writer.awaitTermination(3, TimeUnit.SECONDS);
                    FileOutputStream stream = (FileOutputStream) get(loggerClass, testLogger, "output");
                    if (stream != null) stream.close();
                }
                if (activity != null && originalTheme != null) ui(() -> {
                    set(activity.getClass(), activity, "theme", originalTheme);
                    call(activity, "applyTheme", new Class<?>[0]);
                });
                if (fixture != null) {
                    File[] files = fixture.listFiles();
                    if (files != null) for (File file : files) if (!file.delete()) throw new Exception("Fixture cleanup failed");
                    if (!fixture.delete()) throw new Exception("Fixture directory cleanup failed");
                }
            } catch (Throwable cleanup) { if (failure == null) failure = cleanup; }
        }
        try (PrintWriter report = new PrintWriter(new File(output, "checks.txt"))) {
            for (String check : checks) report.println("PASS " + check);
            if (failure != null) failure.printStackTrace(report);
        } catch (Exception error) { if (failure == null) failure = error; }
        if (failure != null) {
            result.putString("stream", "FAIL " + failure.toString());
            finish(1, result);
        } else {
            result.putString("stream", "Passed " + checks.size() + " checks; original logs preserved and logger restored");
            finish(-1, result);
        }
    }

    private void writerAndQueueChecks() throws Exception {
        event("qa.before", "{\"phase\":\"before\"}");
        Object usage = storage(false);
        check(get(usage.getClass(), usage, "error") == null, "storage read succeeds");
        Object details = get(usage.getClass(), usage, "usage");
        check((Long) get(details.getClass(), details, "bytes") > 0, "usage includes live writer output");
        File old = (File) get(loggerClass, testLogger, "current");
        check(old != null && old.isFile(), "active segment exists before clear");
        for (int i = 0; i < 80; i++) event("qa.queued-before", "{}");
        Object cleared = storage(true);
        check(get(cleared.getClass(), cleared, "error") == null && !old.exists(), "clear follows queued writes and deletes the active segment");
        for (int i = 0; i < 80; i++) event("qa.queued-after", "{}");
        storage(false);
        File current = (File) get(loggerClass, testLogger, "current");
        check(current != null && current.isFile() && !current.equals(old), "writer opens a fresh segment after clear");
        String text = new String(Files.readAllBytes(current.toPath()), StandardCharsets.UTF_8);
        check(text.contains("qa.queued-after") && !text.contains("qa.queued-before"), "new writes are reachable and old events stay cleared");
        for (String line : text.split("\n")) if (!line.isEmpty()) new org.json.JSONObject(line);
        check(true, "new segment contains valid JSONL");
        check(sentinel.isFile(), "clear preserves foreign files");

        ThreadPoolExecutor writer = (ThreadPoolExecutor) get(loggerClass, testLogger, "writer");
        CountDownLatch started = new CountDownLatch(1);
        releaseWriter = new CountDownLatch(1);
        writer.execute(() -> {
            started.countDown();
            try { releaseWriter.await(5, TimeUnit.SECONDS); } catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        });
        check(started.await(2, TimeUnit.SECONDS), "queue backpressure fixture starts");
        for (int i = 0; i < 256; i++) writer.execute(() -> {});
        Object busy = storage(false);
        check(get(busy.getClass(), busy, "error") != null, "full queue returns an error instead of losing the UI callback");
        releaseWriter.countDown();
        releaseWriter = null;
        storage(false);
    }

    private void settingsChecks(String theme) throws Exception {
        File seeded = new File(fixture, "ride-123456789-42-10.jsonl");
        try (RandomAccessFile file = new RandomAccessFile(seeded, "rw")) { file.setLength(1572864); }
        ui(() -> {
            set(activity.getClass(), activity, "theme", Enum.valueOf((Class) originalTheme.getClass(), theme));
            call(activity, "applyTheme", new Class<?>[0]);
            call(activity, "showSettings", new Class<?>[0]);
        });
        waitText("日志");
        AtomicReference<String> measured = new AtomicReference<>("");
        for (int attempt = 0; attempt < 30; attempt++) {
            ui(() -> {
                TextView value = (TextView) get(activity.getClass(), activity, "logUsageValue");
                measured.set(value == null ? "<null>" : value.getText().toString());
            });
            if (measured.get().contains("MB")) break;
            Thread.sleep(100);
        }
        screenshot(theme + "-settings.png");
        ui(() -> {
            TextView value = (TextView) get(activity.getClass(), activity, "logUsageValue");
            check(value != null && value.getText().toString().contains("MB"), theme + " settings shows measured usage: " + measured.get());
        });
        tap("日志");
        waitText("已用");
        check(contains(getUiAutomation().getRootInActiveWindow(), "个日志文件"), theme + " detail shows file count");
        screenshot(theme + "-logs.png");
        tap("清理日志");
        waitText("清理日志？");
        screenshot(theme + "-confirm.png");
        tap("取消");
        check(seeded.isFile(), theme + " cancel preserves diagnostic files");
        tap("清理日志");
        waitText("清理日志？");
        tap("清理");
        long end = System.currentTimeMillis() + 4000;
        while (seeded.exists() && System.currentTimeMillis() < end) Thread.sleep(50);
        check(!seeded.exists(), theme + " confirmed UI action deletes old logs");
        Thread.sleep(300);
        check(sentinel.isFile(), theme + " confirmed clear is limited to log segments");
        event("qa.after-ui-clear", "{}");
        Object result = storage(false), usage = get(result.getClass(), result, "usage");
        long bytes = (Long) get(usage.getClass(), usage, "bytes");
        check(bytes > 0 && bytes < 100000, theme + " ongoing logging resumes with small fresh usage");
        Thread.sleep(2100);
        screenshot(theme + "-after.png");
        check(!contains(getUiAutomation().getRootInActiveWindow(), "1.5 MB"), theme + " usage refreshes after clear");
        tap("返回");
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
    }

    private Object storage(boolean clear) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Object> result = new AtomicReference<>();
        AtomicReference<Boolean> onMain = new AtomicReference<>();
        Consumer<Object> callback = value -> { result.set(value); onMain.set(Looper.myLooper() == Looper.getMainLooper()); done.countDown(); };
        Method method = loggerClass.getDeclaredMethod("storage", boolean.class, Consumer.class);
        method.setAccessible(true);
        method.invoke(null, clear, callback);
        if (!done.await(5, TimeUnit.SECONDS)) throw new AssertionError("storage callback timed out");
        check(!onMain.get(), "storage does not run file operations on UI thread");
        return result.get();
    }
    private void event(String name, String json) throws Exception {
        Method method = loggerClass.getDeclaredMethod("json", String.class, String.class);
        method.setAccessible(true); method.invoke(null, name, json);
    }
    private void ui(Action action) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        runOnMainSync(() -> { try { action.run(); } catch (Throwable error) { failure.set(error); } });
        if (failure.get() != null) throw new Exception(failure.get());
    }
    private static Object get(Class<?> type, Object instance, String name) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(instance);
    }
    private static void set(Class<?> type, Object instance, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(instance, value);
    }
    private static Object call(Object instance, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = instance.getClass().getDeclaredMethod(name, types); method.setAccessible(true); return method.invoke(instance, args);
    }
    private static boolean contains(AccessibilityNodeInfo node, String text) {
        if (node == null) return false;
        if (node.getText() != null && node.getText().toString().contains(text)) return true;
        for (int i = 0; i < node.getChildCount(); i++) if (contains(node.getChild(i), text)) return true;
        return false;
    }
    private AccessibilityNodeInfo exact(AccessibilityNodeInfo node, String text) {
        if (node == null) return null;
        if (text.contentEquals(node.getText() == null ? "" : node.getText())) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = exact(node.getChild(i), text); if (found != null) return found;
        }
        return null;
    }
    private void waitText(String text) throws Exception {
        for (int attempt = 0; attempt < 40; attempt++) {
            if (contains(getUiAutomation().getRootInActiveWindow(), text)) return;
            Thread.sleep(100);
        }
        throw new AssertionError("Missing UI text: " + text);
    }
    private void tap(String text) throws Exception {
        for (int attempt = 0; attempt < 30; attempt++) {
            AccessibilityNodeInfo node = exact(getUiAutomation().getRootInActiveWindow(), text);
            while (node != null && !node.isClickable()) node = node.getParent();
            if (node != null && node.isEnabled() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { Thread.sleep(150); return; }
            Thread.sleep(100);
        }
        throw new AssertionError("Cannot tap: " + text);
    }
    private void screenshot(String name) throws Exception {
        Bitmap bitmap = getUiAutomation().takeScreenshot();
        if (bitmap == null) throw new Exception("Screenshot unavailable");
        try (FileOutputStream file = new FileOutputStream(new File(output, name))) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, file); }
        bitmap.recycle();
    }
    private void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks.add(message);
    }
}
