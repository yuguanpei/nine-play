package com.nova5bike.dashboard;

import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;
import android.widget.TextView;

/** A shared text-shadow pulse. It never changes text opacity or draws around the screen. */
final class VehicleTextGlow {
    private final TextView[] targets = new TextView[4];
    private boolean rangeCritical, batteryCritical, foreground;
    private int color;
    private float level;
    private ValueAnimator animator;

    void update(int color, boolean rangeCritical, boolean batteryCritical, TextView range, TextView battery,
            TextView compactRange, TextView compactBattery) {
        this.color = color;
        this.rangeCritical = rangeCritical;
        this.batteryCritical = batteryCritical;
        targets[0] = range; targets[1] = battery;
        targets[2] = compactRange; targets[3] = compactBattery;
        sync();
    }

    void foreground(boolean visible) {
        foreground = visible;
        sync();
    }

    private void sync() {
        if (!foreground || (!rangeCritical && !batteryCritical)) {
            if (animator != null) animator.cancel();
            animator = null;
            clear();
            return;
        }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            if (animator != null) animator.cancel();
            animator = null;
            level = .4f;
        } else if (animator == null) {
            animator = ValueAnimator.ofFloat(0, 1600);
            animator.setDuration(1600);
            animator.setInterpolator(new LinearInterpolator());
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.addUpdateListener(value -> {
                level = VehicleDisplay.glow(((Number) value.getAnimatedValue()).longValue());
                paint();
            });
            animator.start();
        }
        paint();
    }

    private void clear() {
        for (TextView target : targets) if (target != null) target.setShadowLayer(0, 0, 0, 0);
    }

    private void paint() {
        int shadow = (Math.round(28 + 112 * level) << 24) | (color & 0x00ffffff);
        for (int i = 0; i < targets.length; i++) {
            TextView target = targets[i];
            if (target == null) continue;
            boolean critical = i % 2 == 0 ? rangeCritical : batteryCritical;
            float radius = critical ? (1.5f + 4.5f * level) * target.getResources().getDisplayMetrics().density : 0;
            target.setShadowLayer(radius, 0, 0, critical ? shadow : 0);
        }
    }
}
