package net.ucucraft.lootchests;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Logger;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.InventoryHolder;

/** Registered loot chests, saved in chests.yml. Refill times are wall-clock, so downtime counts. */
public final class ChestRegistry {
    public enum State { FILLED, LOOTED }

    public static final class LootChest {
        public final String world;
        public final int x, y, z;
        public String table;
        /** Overrides of the table and config defaults; null when not set. */
        public Long respawn, noise;
        public State state = State.FILLED;
        /** Epoch millis of the next refill while LOOTED. */
        public long refillAt;

        LootChest(String world, int x, int y, int z) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public String key() {
            return ChestRegistry.key(world, x, y, z);
        }

        public String where() {
            return world + " " + x + " " + y + " " + z;
        }
    }

    private final File file;
    private final Logger log;
    private final Map<String, LootChest> chests = new LinkedHashMap<>();
    private boolean dirty;

    public ChestRegistry(File file, Logger log) {
        this.file = file;
        this.log = log;
    }

    static String key(String world, int x, int y, int z) {
        return world + ";" + x + ";" + y + ";" + z;
    }

    public void load() {
        chests.clear();
        var yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("chests");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            var c = new LootChest(s.getString("world"), s.getInt("x"), s.getInt("y"), s.getInt("z"));
            if (c.world == null) continue;
            c.table = s.getString("table");
            c.respawn = s.contains("respawn") ? s.getLong("respawn") : null;
            c.noise = s.contains("noise") ? s.getLong("noise") : null;
            try {
                c.state = State.valueOf(s.getString("state", "FILLED"));
            } catch (IllegalArgumentException e) {
                log.warning("chests." + id + ": unknown state, treating as filled");
            }
            c.refillAt = s.getLong("refill-at");
            chests.put(c.key(), c);
        }
    }

    public void save() {
        var yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of("Loot chest state. Written by the plugin; edit with /lootchest.",
            "refill-at is epoch milliseconds."));
        int i = 0;
        for (LootChest c : chests.values()) {
            String p = "chests." + i++ + ".";
            yaml.set(p + "world", c.world);
            yaml.set(p + "x", c.x);
            yaml.set(p + "y", c.y);
            yaml.set(p + "z", c.z);
            yaml.set(p + "table", c.table);
            if (c.respawn != null) yaml.set(p + "respawn", c.respawn);
            if (c.noise != null) yaml.set(p + "noise", c.noise);
            yaml.set(p + "state", c.state.name());
            if (c.state == State.LOOTED) yaml.set(p + "refill-at", c.refillAt);
        }
        try {
            yaml.save(file);
            dirty = false;
        } catch (IOException e) {
            log.severe("Could not save " + file.getName() + ": " + e.getMessage());
        }
    }

    public void markDirty() {
        dirty = true;
    }

    public void saveIfDirty() {
        if (dirty) save();
    }

    public LootChest add(Block block) {
        var c = new LootChest(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        chests.put(c.key(), c);
        markDirty();
        return c;
    }

    public void remove(LootChest chest) {
        chests.remove(chest.key());
        markDirty();
    }

    public Collection<LootChest> all() {
        return Collections.unmodifiableCollection(chests.values());
    }

    public LootChest at(Block block) {
        return chests.get(key(block.getWorld().getName(), block.getX(), block.getY(), block.getZ()));
    }

    /** The loot chest at a block, or at the other half of its double chest. */
    public LootChest find(Block block) {
        LootChest direct = at(block);
        if (direct != null || chests.isEmpty()) return direct;
        if (block.getState(false) instanceof Chest chest
                && chest.getInventory().getHolder(false) instanceof DoubleChest dc) {
            for (InventoryHolder side : new InventoryHolder[]{dc.getLeftSide(false), dc.getRightSide(false)})
                if (side instanceof Chest half) {
                    LootChest c = at(half.getBlock());
                    if (c != null) return c;
                }
        }
        return null;
    }

    /** The loot chest an open inventory belongs to, if any. */
    public LootChest find(InventoryHolder holder) {
        if (chests.isEmpty() || holder == null) return null;
        if (holder instanceof DoubleChest dc) {
            for (InventoryHolder side : new InventoryHolder[]{dc.getLeftSide(false), dc.getRightSide(false)})
                if (side instanceof Chest half) {
                    LootChest c = at(half.getBlock());
                    if (c != null) return c;
                }
            return null;
        }
        if (holder instanceof org.bukkit.block.BlockState state) return at(state.getBlock());
        return null;
    }
}
