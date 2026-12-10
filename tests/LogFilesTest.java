package com.nova5bike.dashboard;

import java.io.File;
import java.io.FileFilter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class LogFilesTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("nineplay-log-storage-");
        try {
            File missing = root.resolve("absent").toFile();
            check(LogFiles.usage(missing).bytes == 0, "Missing directory has zero usage");
            check(LogFiles.clear(missing).remaining.files == 0 && !missing.exists(), "Empty clear creates nothing");
            Path dir = Files.createDirectory(root.resolve("diagnostics"));
            Path one = dir.resolve("ride-123456-42-1.jsonl");
            Path two = dir.resolve("ride-123456-42-2.jsonl");
            Files.write(one, new byte[1024]);
            Files.write(two, new byte[2048]);
            Path foreign = dir.resolve("route.json");
            Path nearMatch = dir.resolve("ride-not-ours.jsonl");
            Path nested = Files.createDirectory(dir.resolve("ride-123456-42-3.jsonl"));
            Files.write(foreign, new byte[300]);
            Files.write(nearMatch, new byte[400]);
            Files.write(nested.resolve("important.txt"), new byte[500]);
            Path outside = root.resolve("outside.jsonl");
            Files.write(outside, new byte[600]);
            Path link = dir.resolve("ride-123456-42-4.jsonl");
            Files.createSymbolicLink(link, outside);
            LogFiles.Usage usage = LogFiles.usage(dir.toFile());
            check(usage.files == 2 && usage.bytes == 3072, "Usage counts only owned regular segments");
            LogFiles.Cleared cleared = LogFiles.clear(dir.toFile());
            check(cleared.bytes == 3072 && cleared.failed == 0, "Reports bytes actually deleted");
            check(cleared.remaining.files == 0 && cleared.remaining.bytes == 0, "Usage drops after clear");
            check(!Files.exists(one) && !Files.exists(two), "Deletes matching log files");
            check(Files.exists(foreign) && Files.exists(nearMatch), "Preserves unrelated and near-match files");
            check(Files.exists(nested.resolve("important.txt")), "Does not recursively delete directories");
            check(Files.isSymbolicLink(link) && Files.size(outside) == 600, "Does not follow or delete links");
            check(LogFiles.clear(dir.toFile()).bytes == 0, "Repeated empty clear is safe");

            File unreadable = new File(dir.toString()) {
                @Override public File[] listFiles(FileFilter filter) { return null; }
            };
            boolean failed = false;
            try { LogFiles.usage(unreadable); } catch (IOException expected) { failed = true; }
            check(failed, "Listing failures are not reported as zero usage");
            failed = false;
            try { LogFiles.usage(foreign.toFile()); } catch (IOException expected) { failed = true; }
            check(failed, "A non-directory is an error");

            Path deniedPath = dir.resolve("ride-123456-42-5.jsonl");
            Files.write(deniedPath, new byte[700]);
            File denied = new File(deniedPath.toString()) { @Override public boolean delete() { return false; } };
            File partial = new File(dir.toString()) {
                @Override public File[] listFiles(FileFilter filter) {
                    return filter.accept(denied) ? new File[]{denied} : new File[0];
                }
            };
            cleared = LogFiles.clear(partial);
            check(cleared.failed == 1 && cleared.bytes == 0 && cleared.remaining.bytes == 700,
                    "Partial deletion reports the failure and remaining usage");
            check(LogFiles.format(0).equals("0 B") && LogFiles.format(1024).equals("1.0 KB")
                    && LogFiles.format(1024L * 1024).equals("1.0 MB"), "Readable usage units");
        } finally {
            try (java.util.stream.Stream<Path> files = Files.walk(root)) {
                for (Path path : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
        System.out.println("Diagnostic storage: " + checks + " checks passed (scope, usage, clear, failures, links)");
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
