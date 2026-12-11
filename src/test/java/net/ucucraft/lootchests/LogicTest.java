package net.ucucraft.lootchests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class LogicTest {
    @Test
    void parsesDurations() {
        assertEquals(90_000, Durations.parse("90"));
        assertEquals(90_000, Durations.parse("90s"));
        assertEquals(30 * 60_000, Durations.parse("30m"));
        assertEquals(5_400_000, Durations.parse("1h30m"));
        assertEquals(2 * 86_400_000L, Durations.parse("2d"));
        assertEquals(0, Durations.parse("0s"));
        assertEquals(-1, Durations.parse("30x"));
        assertEquals(-1, Durations.parse("m30"));
        assertEquals(-1, Durations.parse(""));
        assertEquals("1h30m", Durations.format(5_400_000));
        assertEquals("0s", Durations.format(-5));
    }

    @Test
    void delayIsRespawnPlusBoundedNoise() {
        var random = new SplittableRandom(1);
        var r = new Respawn(30 * 60_000L, 5 * 60_000L);
        long lo = Long.MAX_VALUE, hi = Long.MIN_VALUE;
        double sum = 0;
        int n = 20_000;
        for (int i = 0; i < n; i++) {
            long d = r.delay(random, 60_000);
            lo = Math.min(lo, d);
            hi = Math.max(hi, d);
            sum += d;
        }
        assertTrue(lo >= 25 * 60_000L && hi <= 35 * 60_000L, lo + ".." + hi);
        assertTrue(lo < 26 * 60_000L && hi > 34 * 60_000L, "noise should span its range");
        assertEquals(30 * 60_000.0, sum / n, 10_000);
    }

    @Test
    void delayNeverBelowMinimum() {
        var r = new Respawn(30_000, 10 * 60_000L);
        var random = new SplittableRandom(2);
        for (int i = 0; i < 1000; i++) assertTrue(r.delay(random, 60_000) >= 60_000);
        assertEquals(30 * 60_000L, new Respawn(30 * 60_000L, 0).delay(random, 0));
    }

    @Test
    void weightedDrawFollowsWeights() {
        var w = new Weighted<String>();
        w.add("common", 9);
        w.add("rare", 1);
        w.add("never", 0);
        var counts = new HashMap<String, Integer>();
        var random = new SplittableRandom(3);
        for (int i = 0; i < 10_000; i++) counts.merge(w.draw(random), 1, Integer::sum);
        assertNull(counts.get("never"));
        assertEquals(1000, counts.get("rare"), 150);
        for (int i = 0; i < 1000; i++) {
            int n = w.roll(random, 2, 5).size();
            assertTrue(n >= 2 && n <= 5);
        }
        assertEquals(3, w.roll(random, 3, 3).size());
        assertTrue(new Weighted<String>().roll(random, 1, 3).isEmpty());
    }

    @Test
    void amountRanges() {
        assertArrayEquals(new int[]{3, 3}, LootTables.range(3, 1));
        assertArrayEquals(new int[]{2, 6}, LootTables.range(List.of(2, 6), 1));
        assertArrayEquals(new int[]{4, 4}, LootTables.range(List.of(4, 2), 1));
        assertArrayEquals(new int[]{1, 1}, LootTables.range(null, 1));
    }

    @Test
    void takingAnythingCountsAsLooting() {
        Map<String, Integer> before = Map.of("bread", 5, "diamond", 1);
        assertFalse(ChestListener.taken(before, Map.of("bread", 5, "diamond", 1)));
        assertFalse(ChestListener.taken(before, Map.of("bread", 5, "diamond", 1, "dirt", 3)));
        assertTrue(ChestListener.taken(before, Map.of("bread", 4, "diamond", 1)));
        assertTrue(ChestListener.taken(before, Map.of("bread", 5, "dirt", 64)));
    }
}
