package com.nova5bike.dashboard.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

/** Device-only temporary fixtures. No fixture branch or override is shipped in the application. */
public final class VehicleDeviceTest extends Instrumentation {
    private Activity activity;
    private Object ninebot, originalReading, originalTheme;
    private boolean originalCompact;
    private File output;
    private final ArrayList<String> checks = new ArrayList<>();
    private interface Action { void run() throws Exception; }

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Throwable failure = null;
        try {
            output = getTargetContext().getExternalFilesDir("qa-battery");
            if (output == null || (!output.isDirectory() && !output.mkdirs())) throw new Exception("No QA output directory");
            getUiAutomation();
            Intent launch = getTargetContext().getPackageManager().getLaunchIntentForPackage(getTargetContext().getPackageName());
            activity = startActivitySync(launch);
            Thread.sleep(1300);
            ui(() -> {
                ninebot = get(activity, "ninebot");
                originalReading = get(ninebot, "reading");
                originalTheme = get(activity, "theme");
                originalCompact = (Boolean) get(activity, "compactDashboard");
                call(ninebot, "setForeground", new Class<?>[]{boolean.class}, false);
                check((Boolean) get(get(activity, "rideSensors"), "running"), "main baseline fusion sensors start normally");
                check(call(activity, "onRetainNonConfigurationInstance", new Class<?>[0]).getClass().getSimpleName().equals("HeadingReading"), "retained state is the original fusion state");
            });
            ui(() -> call(activity, "showSettings", new Class<?>[0]));
            AccessibilityNodeInfo root = null;
            for (int attempt = 0; attempt < 20; attempt++) {
                Thread.sleep(150);
                root = getUiAutomation().getRootInActiveWindow();
                if (root != null && contains(root, "家的地址") && contains(root, "版本号")) break;
            }
            screenshot("settings.png");
            check(root != null && contains(root, "家的地址") && contains(root, "版本号"), "settings dialog opens");
            check(!contains(root, "九号APP关联"), "Ninebot association switch removed");
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);

            for (String theme : new String[]{"DAY", "NIGHT"}) {
                for (boolean compact : new boolean[]{false, true}) {
                    ui(() -> {
                        set(activity, "theme", Enum.valueOf((Class) originalTheme.getClass(), theme));
                        call(activity, "applyTheme", new Class<?>[0]);
                        call(get(activity, "dashboardStage"), "showCompact", new Class<?>[]{boolean.class, boolean.class}, compact, false);
                    });
                    Thread.sleep(300);
                    for (int percent : new int[]{-1, 0, 9, 10, 19, 20, 100}) {
                        fixture(percent, percent < 0 ? "" : "18 km", false);
                        Thread.sleep(150);
                        final String name = theme + "/" + compact + "/" + percent;
                        ui(() -> assertDisplay(compact, theme.equals("NIGHT"), percent, name));
                        if (percent == 9) {
                            float[] bounds = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
                            for (int i = 0; i < 7; i++) {
                                Thread.sleep(160);
                                ui(() -> {
                                    TextView value = views(compact)[1];
                                    bounds[0] = Math.min(bounds[0], value.getShadowRadius());
                                    bounds[1] = Math.max(bounds[1], value.getShadowRadius());
                                    check(value.getCurrentTextColor() == (theme.equals("NIGHT") ? 0xffff8078 : 0xffbe2534), name + " body text stays red while shadow breathes");
                                });
                            }
                            check(bounds[1] - bounds[0] > 1, name + " native text shadow actually animates");
                            for (int attempt = 0; attempt < 24; attempt++) {
                                boolean[] peak = {false};
                                ui(() -> {
                                    TextView value = views(compact)[1];
                                    peak[0] = value.getShadowRadius() >= 5 * value.getResources().getDisplayMetrics().density;
                                });
                                if (peak[0]) break;
                                Thread.sleep(80);
                            }
                            screenshot(theme.toLowerCase() + (compact ? "-compact" : "-expanded") + "-9.png");
                        } else if (percent == -1 && theme.equals("DAY")) {
                            screenshot(compact ? "unknown-compact.png" : "unknown-expanded.png");
                        }
                    }
                }
            }
            fixture(9, "18 km", false);
            ui(() -> call(get(activity, "vehicleTextGlow"), "foreground", new Class<?>[]{boolean.class}, false));
            ui(() -> check(views(true)[1].getShadowRadius() == 0 && get(get(activity, "vehicleTextGlow"), "animator") == null, "background clears shadows and stops animator"));
            ui(() -> call(get(activity, "vehicleTextGlow"), "foreground", new Class<?>[]{boolean.class}, true));
            ui(() -> check(get(get(activity, "vehicleTextGlow"), "animator") != null, "foreground resumes critical text pulse"));
            fixture(9, "18 km", true);
            ui(() -> check(views(true)[1].getShadowRadius() == 0, "stale cached low battery cannot keep pulsing"));
            fixture(9, "", false);
            ui(() -> check(views(true)[0].getShadowRadius() == 0 && views(true)[1].getShadowRadius() > 0, "missing range placeholder stays quiet while known low battery glows"));
        } catch (Throwable error) { failure = error; }
        finally {
            if (activity != null && originalReading != null) {
                try {
                    ui(() -> {
                        set(ninebot, "reading", originalReading);
                        set(activity, "theme", originalTheme);
                        call(activity, "applyTheme", new Class<?>[0]);
                        call(get(activity, "dashboardStage"), "showCompact", new Class<?>[]{boolean.class, boolean.class}, originalCompact, false);
                        call(activity, "refreshVehicle", new Class<?>[0]);
                        call(ninebot, "setForeground", new Class<?>[]{boolean.class}, true);
                    });
                } catch (Throwable restoreError) { if (failure == null) failure = restoreError; }
            }
        }
        try (PrintWriter file = new PrintWriter(new File(output, "device-checks.txt"))) {
            for (String check : checks) file.println("PASS " + check);
            file.println("Passed checks: " + checks.size());
            if (failure != null) failure.printStackTrace(file);
            else file.println("RESTORED official vehicle reading, original theme and layout; no fixture data persisted.");
        } catch (Throwable error) { if (failure == null) failure = error; }
        result.putString("stream", failure == null ? "\nPassed " + checks.size() + " checks; real data restored\n" : "\nFAILED: " + failure + "\n");
        finish(failure == null ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void fixture(int percent, String range, boolean old) {
        ui(() -> {
            Constructor<?> constructor = originalReading.getClass().getDeclaredConstructor(int.class, String.class, long.class);
            constructor.setAccessible(true);
            set(ninebot, "reading", constructor.newInstance(percent, range, System.currentTimeMillis() - (old ? 120000 : 0)));
            call(activity, "refreshVehicle", new Class<?>[0]);
        });
    }

    private void assertDisplay(boolean compact, boolean dark, int percent, String name) throws Exception {
        TextView[] views = views(compact);
        check(views[1].getText().toString().equals(percent < 0 ? "-%" : percent + "%"), name + " battery text");
        check(views[0].getText().toString().equals(percent < 0 ? "-km" : "18 km"), name + " range text");
        int red = dark ? 0xffff8078 : 0xffbe2534;
        for (TextView view : views) {
            check(view.isShown(), name + " readout remains visible");
            check((view.getCurrentTextColor() == red) == (percent >= 0 && percent < 20), name + " red threshold");
            check((view.getShadowRadius() > 0) == (percent >= 0 && percent < 10), name + " glow threshold");
            check(view.getWidth() > 0 && view.getHeight() > 0, name + " readout has layout bounds");
            if (percent < 0) check(view.getContentDescription().toString().contains("未知"), name + " unknown accessibility label");
        }
    }

    private TextView[] views(boolean compact) throws Exception {
        return compact ? new TextView[]{(TextView) get(get(activity, "compactRange"), "value"), (TextView) get(get(activity, "compactBattery"), "value")}
                : new TextView[]{(TextView) get(activity, "vehicleRange"), (TextView) get(activity, "vehicleBattery")};
    }
    private void screenshot(String name) throws Exception {
        Bitmap bitmap = getUiAutomation().takeScreenshot();
        if (bitmap == null) throw new Exception("Screenshot unavailable");
        try (FileOutputStream file = new FileOutputStream(new File(output, name))) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, file); }
        bitmap.recycle();
    }
    private void ui(Action action) {
        Throwable[] failure = {null};
        runOnMainSync(() -> { try { action.run(); } catch (Throwable error) { failure[0] = error; } });
        if (failure[0] != null) throw new AssertionError("UI assertion failed", failure[0]);
    }
    private void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        checks.add(description);
    }
    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types); method.setAccessible(true); return method.invoke(target, args);
    }
    private static boolean contains(AccessibilityNodeInfo node, String text) {
        if (node == null) return false;
        if (node.getText() != null && text.contentEquals(node.getText())) return true;
        for (int i = 0; i < node.getChildCount(); i++) if (contains(node.getChild(i), text)) return true;
        return false;
    }
}
