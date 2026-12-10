package com.nova5bike.dashboard;

/** Presentation state only; official vehicle readings are never changed. */
final class VehicleDisplay {
    final String battery, range;
    final int percent;
    final boolean old, batteryLow, rangeLow, batteryCritical, rangeCritical;

    VehicleDisplay(boolean connected, int percent, String range, boolean old) {
        this.percent = connected && percent >= 0 && percent <= 100 ? percent : -1;
        boolean rangeKnown = connected && range != null && !range.trim().isEmpty();
        this.battery = this.percent < 0 ? "-%" : this.percent + "%";
        this.range = rangeKnown ? range.trim() : "-km";
        this.old = connected && old;
        batteryLow = this.percent >= 0 && this.percent < 20 && !this.old;
        rangeLow = batteryLow && rangeKnown;
        batteryCritical = batteryLow && this.percent < 10;
        rangeCritical = batteryCritical && rangeKnown;
    }

    static float glow(long elapsedMs) {
        double phase = (Math.max(0, elapsedMs) % 1600) / 1600.;
        return (float) ((1 - Math.cos(phase * 2 * Math.PI)) / 2);
    }
}
