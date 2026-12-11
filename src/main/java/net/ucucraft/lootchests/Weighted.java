package net.ucucraft.lootchests;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/** Draws entries by weight, with repeats. */
public final class Weighted<T> {
    public record Entry<T>(T value, int weight) {}

    private final List<Entry<T>> entries = new ArrayList<>();
    private long total;

    public void add(T value, int weight) {
        if (weight <= 0) return;
        entries.add(new Entry<>(value, weight));
        total += weight;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public List<Entry<T>> entries() {
        return List.copyOf(entries);
    }

    public T draw(RandomGenerator random) {
        if (entries.isEmpty()) throw new IllegalStateException("no entries");
        long pick = random.nextLong(total);
        for (Entry<T> e : entries) {
            pick -= e.weight();
            if (pick < 0) return e.value();
        }
        return entries.getLast().value();
    }

    /** Between min and max draws (inclusive). */
    public List<T> roll(RandomGenerator random, int min, int max) {
        if (entries.isEmpty()) return List.of();
        int n = min >= max ? min : random.nextInt(min, max + 1);
        var out = new ArrayList<T>(n);
        for (int i = 0; i < n; i++) out.add(draw(random));
        return out;
    }
}
