package com.nova5bike.dashboard;

import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.EditText;

import java.util.ArrayList;
import java.util.List;

/** Closes any dashboard dialog after 15 seconds without user input. */
final class DialogIdleTimeout implements Window.Callback {
    private static final long IDLE_MS = 15_000;
    private final AlertDialog dialog;
    private final Window.Callback delegate;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<EditText> editors = new ArrayList<>();
    private final Runnable close;
    private boolean attached, touching;
    private final TextWatcher typing = new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
        @Override public void afterTextChanged(Editable text) { restart(); }
    };

    static void install(AlertDialog dialog) {
        Window window = dialog.getWindow();
        window.setCallback(new DialogIdleTimeout(dialog, window.getCallback()));
    }

    private DialogIdleTimeout(AlertDialog dialog, Window.Callback delegate) {
        this.dialog = dialog;
        this.delegate = delegate;
        close = () -> {
            if (dialog.isShowing()) dialog.dismiss();
        };
    }

    private void restart() {
        handler.removeCallbacks(close);
        if (attached && !touching) handler.postDelayed(close, IDLE_MS);
    }

    private void watchEditors(View view) {
        // Software keyboards can commit text without dispatching a key event to the dialog.
        if (view instanceof EditText) {
            EditText editor = (EditText) view;
            editors.add(editor);
            editor.addTextChangedListener(typing);
        }
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); i++) watchEditors(parent.getChildAt(i));
        }
    }

    @Override public void onAttachedToWindow() {
        delegate.onAttachedToWindow();
        attached = true;
        touching = false;
        watchEditors(dialog.getWindow().getDecorView());
        restart();
    }

    @Override public void onDetachedFromWindow() {
        attached = false;
        touching = false;
        handler.removeCallbacks(close);
        for (EditText editor : editors) editor.removeTextChangedListener(typing);
        editors.clear();
        delegate.onDetachedFromWindow();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) touching = true;
        else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touching = false;
        restart();
        return delegate.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        restart();
        return delegate.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchKeyShortcutEvent(KeyEvent event) {
        restart();
        return delegate.dispatchKeyShortcutEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        restart();
        return delegate.dispatchGenericMotionEvent(event);
    }

    @Override public boolean dispatchTrackballEvent(MotionEvent event) {
        restart();
        return delegate.dispatchTrackballEvent(event);
    }

    @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) {
        return delegate.dispatchPopulateAccessibilityEvent(event);
    }
    @Override public void onContentChanged() { delegate.onContentChanged(); }
    @Override public void onWindowFocusChanged(boolean focused) { delegate.onWindowFocusChanged(focused); }
    @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) { delegate.onWindowAttributesChanged(attrs); }
    @Override public View onCreatePanelView(int feature) { return delegate.onCreatePanelView(feature); }
    @Override public boolean onCreatePanelMenu(int feature, Menu menu) { return delegate.onCreatePanelMenu(feature, menu); }
    @Override public boolean onPreparePanel(int feature, View view, Menu menu) { return delegate.onPreparePanel(feature, view, menu); }
    @Override public boolean onMenuOpened(int feature, Menu menu) { return delegate.onMenuOpened(feature, menu); }
    @Override public boolean onMenuItemSelected(int feature, MenuItem item) { return delegate.onMenuItemSelected(feature, item); }
    @Override public void onPanelClosed(int feature, Menu menu) { delegate.onPanelClosed(feature, menu); }
    @Override public boolean onSearchRequested() { return delegate.onSearchRequested(); }
    @Override public boolean onSearchRequested(SearchEvent event) { return delegate.onSearchRequested(event); }
    @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return delegate.onWindowStartingActionMode(callback); }
    @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return delegate.onWindowStartingActionMode(callback, type); }
    @Override public void onActionModeStarted(ActionMode mode) { delegate.onActionModeStarted(mode); }
    @Override public void onActionModeFinished(ActionMode mode) { delegate.onActionModeFinished(mode); }
    @Override public void onProvideKeyboardShortcuts(List<KeyboardShortcutGroup> groups, Menu menu, int deviceId) {
        delegate.onProvideKeyboardShortcuts(groups, menu, deviceId);
    }
    @Override public void onPointerCaptureChanged(boolean captured) { delegate.onPointerCaptureChanged(captured); }
}
