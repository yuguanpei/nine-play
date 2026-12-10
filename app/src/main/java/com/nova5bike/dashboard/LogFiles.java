package com.nova5bike.dashboard;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only diagnostic segments owned by RideLog; other files and links are left alone. */
final class LogFiles {
    private static final Pattern SEGMENT = Pattern.compile("ride-[0-9]+-[0-9]+-[0-9]+\\.jsonl");

    static final class Usage {
        final long bytes;
        final int files;
        Usage(long bytes, int files) { this.bytes = bytes; this.files = files; }
        String text() { return format(bytes); }
    }

    static final class Cleared {
        final long bytes;
        final int failed;
        final Usage remaining;
        Cleared(long bytes, int failed, Usage remaining) {
            this.bytes = bytes; this.failed = failed; this.remaining = remaining;
        }
    }

    static String format(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024. * 1024));
        return String.format(Locale.ROOT, "%.1f GB", bytes / (1024. * 1024 * 1024));
    }

    private static File[] segments(File directory) throws IOException {
        if (!directory.exists()) return new File[0];
        if (!directory.isDirectory()) throw new IOException("Diagnostics is not a directory");
        File[] files = directory.listFiles(file -> SEGMENT.matcher(file.getName()).matches()
                && !Files.isSymbolicLink(file.toPath()) && file.isFile());
        if (files == null) throw new IOException("Cannot list diagnostic segments");
        return files;
    }

    static Usage usage(File directory) throws IOException {
        File[] files = segments(directory);
        long bytes = 0;
        for (File file : files) bytes += file.length();
        return new Usage(bytes, files.length);
    }

    /** Caller must close the active segment and serialize this with the log writer. */
    static Cleared clear(File directory) throws IOException {
        long bytes = 0;
        int failed = 0;
        for (File file : segments(directory)) {
            long length = file.length();
            if (file.delete()) bytes += length;
            else if (file.exists()) failed++;
        }
        return new Cleared(bytes, failed, usage(directory));
    }
}
