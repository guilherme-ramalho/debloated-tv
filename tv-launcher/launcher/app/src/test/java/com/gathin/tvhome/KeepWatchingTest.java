package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Keep watching on the phone (KWT-01..03): which of the TV's Continue watching rows the phone gets. */
public class KeepWatchingTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final long DAY = 24L * 60 * 60 * 1000;

    private static KeepWatching.Entry row(long id, String pkg, String title, String s, String e, long pos, long dur, long watched) {
        return new KeepWatching.Entry(id, pkg, title, null, s, e, pos, dur, watched, null, "intent:#Intent;package=" + pkg + ";end");
    }

    @Test public void newestShowFirstOneCardEachFinishedAndOldOnesKept() {
        List<KeepWatching.Entry> rows = Arrays.asList(
                row(1, "com.netflix.ninja", "Show A", "1", "4", 600_000, 3_000_000, NOW - DAY),
                row(2, "com.netflix.ninja", "Show A", "1", "5", 100_000, 3_000_000, NOW - 1000),   // a later episode of A
                row(3, "com.amazon.amazonvideo.livingroom", "Film B", null, null, 3_000_000, 8_000_000, NOW - 2 * DAY),
                row(4, "com.netflix.ninja", "Almost done", "1", "4", 633_000, 656_000, NOW - 3000),  // 96 % watched
                row(5, "com.wbd.stream", "Old show", "5", "2", 611_000, 1_132_000, NOW - 40 * DAY),
                row(6, "com.netflix.ninja", "", "1", "1", 1, 10, NOW),                               // no title
                row(7, "com.netflix.ninja", "No link", "1", "1", 1, 10, NOW));
        rows = new ArrayList<>(rows);
        rows.set(6, new KeepWatching.Entry(7, "com.netflix.ninja", "No link", null, "1", "1", 1, 10, NOW, null, null));
        List<KeepWatching.Entry> out = KeepWatching.select(rows, NOW, Collections.emptyMap());
        assertEquals(Arrays.asList(2L, 4L, 3L, 5L), ids(out));
    }

    @Test public void atMostFiftyAndARemovedShowComesBackWhenWatchedAgain() {
        List<KeepWatching.Entry> rows = new ArrayList<>();
        for (int i = 0; i < 60; i++) rows.add(row(i, "app.x", "Show " + i, null, null, 10, 100, NOW - i * 1000L));
        assertEquals(KeepWatching.MAX, KeepWatching.select(rows, NOW, Collections.emptyMap()).size());

        Map<String, Long> hidden = new HashMap<>();
        hidden.put("app.x|Show 0", NOW + 500);   // removed after it was last watched (NOW)
        hidden.put("app.x|Show 1", NOW - 5000);  // removed, then watched again (NOW - 1000)
        List<Long> ids = ids(KeepWatching.select(rows, NOW, hidden));
        assertTrue(!ids.contains(0L));
        assertTrue(ids.contains(1L));
    }

    @Test public void episodeLines() {
        assertEquals("S2 · E5", KeepWatching.episodeLine(row(1, "p", "t", "2", "5", 0, 0, 0)));
        assertEquals("", KeepWatching.episodeLine(row(1, "p", "t", null, null, 0, 0, 0)));
        assertEquals("S1 · E3 · Pilot", KeepWatching.episodeLine(new KeepWatching.Entry(1, "p", "t", "Pilot", "1", "3", 0, 0, 0, null, "x")));
    }

    private static List<Long> ids(List<KeepWatching.Entry> list) {
        List<Long> out = new ArrayList<>();
        for (KeepWatching.Entry e : list) out.add(e.id);
        return out;
    }

    /** KWT-08: the row on Home shows up to four shows; with more, the fourth place is See all. */
    @Test public void rowShowsUpToThreeAndSeeAllWhenThereAreMore() {
        assertEquals(Collections.emptyList(), KeepWatchingRow.plan(0));
        assertEquals(Arrays.asList("show"), KeepWatchingRow.plan(1));
        assertEquals(Arrays.asList("show", "show", "show"), KeepWatchingRow.plan(3));
        assertEquals(Arrays.asList("show", "show", "show", "seeAll"), KeepWatchingRow.plan(4));
        assertEquals(Arrays.asList("show", "show", "show", "seeAll"), KeepWatchingRow.plan(50));
    }

    @Test public void aNarrowDockBandTakesFewerCards() {
        // 210 dp cards, 15 dp gaps (at 1 px per dp): a five-app band fits three, a three-app band two.
        assertEquals(3, KeepWatching.rowCapacity(1100, 210, 15));
        assertEquals(2, KeepWatching.rowCapacity(514, 210, 15));
        assertEquals(1, KeepWatching.rowCapacity(300, 210, 15));
        assertEquals(1, KeepWatching.rowCapacity(0, 210, 15));
        assertEquals(Arrays.asList("show", "show", "seeAll"), KeepWatchingRow.plan(3, 2));
        assertEquals(Arrays.asList("show", "show"), KeepWatchingRow.plan(2, 2));
    }

    /** KWT-08: time left and progress come from the app's own position and length; none when it gave neither. */
    @Test public void minutesLeftAndProgress() {
        assertEquals(23, KeepWatching.minutesLeft(row(1, "p.q", "A", "2", "5", 37 * 60_000L, 60 * 60_000L, NOW)));
        assertEquals(1, KeepWatching.minutesLeft(row(1, "p.q", "A", null, null, 59 * 60_000L + 50_000, 60 * 60_000L, NOW)));
        assertEquals(-1, KeepWatching.minutesLeft(row(1, "p.q", "A", null, null, 0, 60 * 60_000L, NOW)));
        assertEquals(-1, KeepWatching.minutesLeft(row(1, "p.q", "A", null, null, 60 * 60_000L, 60 * 60_000L, NOW)));
        assertEquals(-1, KeepWatching.minutesLeft(row(1, "p.q", "A", null, null, 10, 0, NOW)));
        assertEquals(500, KeepWatching.progress(row(1, "p.q", "A", null, null, 30 * 60_000L, 60 * 60_000L, NOW)));
        assertEquals(0, KeepWatching.progress(row(1, "p.q", "A", null, null, 0, 60 * 60_000L, NOW)));
        assertEquals(1000, KeepWatching.progress(row(1, "p.q", "A", null, null, 70 * 60_000L, 60 * 60_000L, NOW)));
    }
}
