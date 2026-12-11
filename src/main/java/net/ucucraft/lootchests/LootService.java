package net.ucucraft.lootchests;

import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import net.ucucraft.lootchests.ChestRegistry.LootChest;
import net.ucucraft.lootchests.ChestRegistry.State;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.configuration.file.FileConfiguration;

/** Refill timing and filling. */
public final class LootService {
    public enum LootedWhen { TAKE, EMPTY }

    private final ChestRegistry chests;
    private final LootTables tables;
    private final Logger log;
    private long defaultRespawn, defaultNoise, minDelay;
    private LootedWhen lootedWhen;
    private boolean clearOnRefill, blockHoppers;

    public LootService(ChestRegistry chests, LootTables tables, Logger log) {
        this.chests = chests;
        this.tables = tables;
        this.log = log;
    }

    public void configure(FileConfiguration config) {
        defaultRespawn = duration(config, "defaults.respawn", 30 * 60_000L);
        defaultNoise = duration(config, "defaults.noise", 5 * 60_000L);
        minDelay = duration(config, "min-delay", 60_000L);
        lootedWhen = "empty".equalsIgnoreCase(config.getString("looted-when")) ? LootedWhen.EMPTY : LootedWhen.TAKE;
        clearOnRefill = config.getBoolean("clear-on-refill", true);
        blockHoppers = config.getBoolean("block-hoppers", true);
    }

    private long duration(FileConfiguration config, String key, long fallback) {
        String text = config.getString(key);
        if (text == null) return fallback;
        long ms = Durations.parse(text);
        if (ms < 0) {
            log.warning(key + ": bad duration " + text + "; using " + Durations.format(fallback));
            return fallback;
        }
        return ms;
    }

    public ChestRegistry chests() {
        return chests;
    }

    public LootTables tables() {
        return tables;
    }

    public LootedWhen lootedWhen() {
        return lootedWhen;
    }

    public boolean blockHoppers() {
        return blockHoppers;
    }

    /** Chest override, then table, then config default. */
    public Respawn respawn(LootChest chest) {
        LootTables.Table table = tables.get(chest.table);
        long respawn = chest.respawn != null ? chest.respawn
            : table != null && table.respawn() != null ? table.respawn() : defaultRespawn;
        long noise = chest.noise != null ? chest.noise
            : table != null && table.noise() != null ? table.noise() : defaultNoise;
        return new Respawn(respawn, noise);
    }

    /** Starts the refill timer for a filled chest. */
    public void markLooted(LootChest chest) {
        if (chest.state != State.FILLED) return;
        chest.state = State.LOOTED;
        chest.refillAt = System.currentTimeMillis() + respawn(chest).delay(ThreadLocalRandom.current(), minDelay);
        chests.markDirty();
    }

    public boolean due(LootChest chest) {
        return chest.state == State.LOOTED && System.currentTimeMillis() >= chest.refillAt;
    }

    /** Refills now. False if the block is gone or no longer a container, or the table is missing. */
    public boolean refill(LootChest chest) {
        World world = Bukkit.getWorld(chest.world);
        if (world == null) return false;
        Block block = world.getBlockAt(chest.x, chest.y, chest.z);
        if (!(block.getState(false) instanceof Container container)) {
            log.warning("Loot chest at " + chest.where() + " is no longer a container; removing it");
            chests.remove(chest);
            return false;
        }
        LootTables.Table table = tables.get(chest.table);
        if (table == null) {
            // Try again after another delay rather than warning on every check.
            log.warning("Loot chest at " + chest.where() + " uses missing table " + chest.table);
            if (chest.state == State.LOOTED) {
                chest.refillAt = System.currentTimeMillis() + respawn(chest).delay(ThreadLocalRandom.current(), minDelay);
                chests.markDirty();
            }
            return false;
        }
        var inventory = container.getInventory();
        if (clearOnRefill) inventory.clear();
        tables.fill(table, inventory, block.getLocation());
        chest.state = State.FILLED;
        chest.refillAt = 0;
        chests.markDirty();
        return true;
    }

    /** Periodic task: refill due chests whose chunks are loaded, then save. */
    public void tick() {
        for (LootChest chest : new ArrayList<>(chests.all())) {
            if (!due(chest)) continue;
            World world = Bukkit.getWorld(chest.world);
            if (world != null && world.isChunkLoaded(chest.x >> 4, chest.z >> 4)) refill(chest);
        }
        chests.saveIfDirty();
    }
}
