package com.nova5bike.dashboard;

public final class MediaMetadataTest {
    public static void main(String[] args) {
        AppleBle.Media media = new AppleBle.Media();
        media.update(2, 0, "歌手", 0);
        media.update(2, 2, "截短的", 1);
        media.markIncomplete(2, 2, true);
        check(media.title.equals("截短的") && media.titleForLookup().isEmpty(),
                "A partial title can be displayed but not queried");
        media.update(2, 2, "截短的歌名已经补全", 2);
        media.markIncomplete(2, 2, false);
        media.markIncomplete(2, 1, true);
        check(media.titleForLookup().equals("截短的歌名已经补全") && media.artistForLookup().equals("歌手")
                && media.albumForLookup().isEmpty(), "A pending album must not block a full recording query");
        check(media.matchesArtworkAlbum(null), "A pending album does not block supplied artwork");
        media.update(2, 1, "Studio", 3);
        media.markIncomplete(2, 1, false);
        check(media.matchesArtworkAlbum("studio") && !media.matchesArtworkAlbum("Live")
                && !media.matchesArtworkAlbum(null), "Supplied artwork must match a known album");
        media.markIncomplete(2, 0, true);
        check(media.artistForLookup().isEmpty(), "Partial artist names must not be queried");
        checkTrackTransitions();
        checkPlaybackControls();
        System.out.println("Bluetooth partial and complete music metadata: passed");
        System.out.println("Bluetooth track transitions and coherent progress: passed");
    }

    private static void checkTrackTransitions() {
        for (double nextDuration : new double[]{180, 240, 300}) {
            for (boolean positionFirst : new boolean[]{false, true}) {
                AppleBle.Media media = playingTrack(240, 239, 1000);
                checkProgress(media, 2000, 1, 240, "The old track finishes at 100%");
                if (positionFirst) media.update(0, 1, "1,1,0", 2000);
                media.update(2, 2, "Track B", 2000);
                media.update(2, 3, Double.toString(nextDuration), 2000);
                checkProgress(media, 2000, positionFirst ? 0 : 1, 240,
                        "Metadata alone must not reinterpret the last position");
                if (!positionFirst && nextDuration != 240) {
                    check(media.needsPlaybackRefresh(), "Changed duration requires a fresh position");
                    media.update(0, 1, "0,0,240", 2100);
                    checkProgress(media, 2100, 1, 240, "A late old stop sample must not flash 80%");
                    media.update(2, 3, Double.toString(nextDuration), 2200);
                    checkProgress(media, 5000, 1, 240, "Repeated metadata and ticks keep the held frame");
                }
                // The fresh attribute read also covers position arriving before duration,
                // without relying on another unsolicited AMS notification.
                media.update(0, 1, "1,1,0", 5100);
                checkProgress(media, 5100, 0, nextDuration, "The new track starts at zero");
                checkProgress(media, 6100, 1 / nextDuration, nextDuration, "New-track progress advances");
                check(!media.needsPlaybackRefresh(), "A fresh position completes the transition");
            }
        }
        AppleBle.Media initial = new AppleBle.Media();
        initial.update(0, 1, "1,1,60", 1000);
        initial.update(2, 3, "300", 1000);
        checkProgress(initial, 1000, .2, 300, "Initial position may arrive before initial duration");
        AppleBle.Media changedPlayer = playingTrack(240, 239, 1000);
        changedPlayer.update(2, 3, "300", 2000);
        changedPlayer.update(0, 0, "Another Player", 2100);
        checkProgress(changedPlayer, 2200, 0, 0, "Changing players clears held progress");
        check(!changedPlayer.needsPlaybackRefresh(), "Changing players clears the pending position");
    }

    private static void checkPlaybackControls() {
        AppleBle.Media media = playingTrack(240, 60, 1000);
        checkProgress(media, 2000, 61.0 / 240, 240, "Normal playback extrapolates");
        media.update(0, 1, "0,0,61", 2000);
        checkProgress(media, 9000, 61.0 / 240, 240, "Pause freezes the position");
        media.update(0, 1, "1,1,61", 9000);
        checkProgress(media, 10000, 62.0 / 240, 240, "Resume advances the position");
        media.update(0, 1, "1,1,30", 10000);
        checkProgress(media, 10000, .125, 240, "Seeking backwards still works");
        media.update(0, 1, "1,1,200", 11000);
        checkProgress(media, 11000, 200.0 / 240, 240, "Seeking forwards still works");
        media.update(0, 1, "malformed", 12000);
        checkProgress(media, 12000, 201.0 / 240, 240, "Malformed playback info is ignored");
        media.update(2, 3, "0", 12000);
        checkProgress(media, 12000, 0, 0, "Unknown duration clears the progress");
    }

    private static AppleBle.Media playingTrack(double duration, double elapsed, long now) {
        AppleBle.Media media = new AppleBle.Media();
        media.update(0, 0, "Synthetic Player", now);
        media.update(2, 2, "Track A", now);
        media.update(2, 3, Double.toString(duration), now);
        media.update(0, 1, "1,1," + elapsed, now);
        return media;
    }

    private static void checkProgress(AppleBle.Media media, long now, double fraction, double duration, String message) {
        check(Math.abs(media.progress(now) - fraction) < .00001 && media.progressDuration() == duration, message);
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
