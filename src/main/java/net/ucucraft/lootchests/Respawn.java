package net.ucucraft.lootchests;

import java.util.random.RandomGenerator;

/** The refill delay: respawn + epsilon, epsilon uniform in [-noise, +noise], at least minDelay. */
public record Respawn(long respawn, long noise) {
    public long delay(RandomGenerator random, long minDelay) {
        long epsilon = noise <= 0 ? 0 : random.nextLong(-noise, noise + 1);
        return Math.max(minDelay, respawn + epsilon);
    }

    public String describe() {
        return Durations.format(respawn) + (noise > 0 ? " ± " + Durations.format(noise) : "");
    }
}
