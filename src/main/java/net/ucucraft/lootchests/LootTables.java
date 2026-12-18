package net.ucucraft.lootchests;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootContext;
import org.bukkit.loot.LootTable;
import org.bukkit.persistence.PersistentDataType;

/** Loot tables from tables.yml. */
public final class LootTables {
    /** One drawable stack: a template and an amount range. */
    public record Drop(ItemStack template, int min, int max) {}

    public record Table(String name, NamespacedKey vanilla, int rollsMin, int rollsMax, Weighted<Drop> drops,
                        Long respawn, Long noise) {}

    private static final NamespacedKey TRIM_PATTERN = new NamespacedKey("ucucraftskills", "trim_pattern");
    private final File file;
    private final Logger log;
    private final Function<String, Component> templateName;
    private YamlConfiguration yaml;
    private Map<String, Table> tables = Map.of();

    public LootTables(File file, Logger log) {
        this(file, log, Component::text);
    }

    /** templateName turns a Skills pattern id into the display name of its paper template. */
    public LootTables(File file, Logger log, Function<String, Component> templateName) {
        this.file = file;
        this.log = log;
        this.templateName = templateName;
    }

    public void load() {
        yaml = YamlConfiguration.loadConfiguration(file);
        var loaded = new LinkedHashMap<String, Table>();
        ConfigurationSection root = yaml.getConfigurationSection("tables");
        if (root != null) for (String name : root.getKeys(false)) {
            ConfigurationSection t = root.getConfigurationSection(name);
            if (t != null) loaded.put(name.toLowerCase(Locale.ROOT), parse(name, t));
        }
        tables = loaded;
    }

    private Table parse(String name, ConfigurationSection t) {
        NamespacedKey vanilla = null;
        String vanillaText = t.getString("vanilla");
        if (vanillaText != null) {
            vanilla = NamespacedKey.fromString(vanillaText);
            if (vanilla == null) log.warning("tables." + name + ": bad vanilla loot table " + vanillaText);
        }
        int[] rolls = range(t, "rolls", 1);
        var drops = new Weighted<Drop>();
        int index = 0;
        for (Map<?, ?> e : t.getMapList("entries")) {
            index++;
            String where = "tables." + name + ".entries #" + index;
            ItemStack item = null;
            if (e.get("item") instanceof ItemStack stack) item = stack;
            else if (e.get("item") instanceof Map<?, ?> map) item = deserialize(map, where);
            else if (e.get("pattern") != null) item = template(String.valueOf(e.get("pattern")).toLowerCase(Locale.ROOT));
            else if (e.get("material") != null) {
                Material m = Material.matchMaterial(String.valueOf(e.get("material")));
                if (m == null || !m.isItem()) log.warning(where + ": unknown material " + e.get("material"));
                else item = new ItemStack(m);
            } else log.warning(where + ": needs material, item or pattern");
            if (item == null) continue;
            int[] amount = range(e.get("amount"), 1);
            int weight = e.get("weight") instanceof Number n ? n.intValue() : 1;
            if (weight <= 0) log.warning(where + ": weight must be positive");
            drops.add(new Drop(item, amount[0], amount[1]), weight);
        }
        if (drops.isEmpty() && vanilla == null) log.warning("tables." + name + " has no entries and no vanilla table");
        return new Table(name, vanilla, rolls[0], rolls[1], drops,
            duration(t, "respawn", name), duration(t, "noise", name));
    }

    /** A Runesmith template: the vanilla trim template when one exists, else tagged paper for the Skills trim table. */
    private ItemStack template(String id) {
        Material vanilla = Material.matchMaterial(id + "_armor_trim_smithing_template");
        if (vanilla != null) return new ItemStack(vanilla);
        var item = new ItemStack(Material.PAPER);
        item.editMeta(meta -> {
            meta.displayName(templateName.apply(id).decoration(TextDecoration.ITALIC, false));
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(TRIM_PATTERN, PersistentDataType.STRING, id);
        });
        return item;
    }

    @SuppressWarnings("unchecked")
    private ItemStack deserialize(Map<?, ?> map, String where) {
        try {
            return ItemStack.deserialize((Map<String, Object>) map);
        } catch (RuntimeException e) {
            log.warning(where + ": could not read item: " + e.getMessage());
            return null;
        }
    }

    private Long duration(ConfigurationSection t, String key, String name) {
        if (!t.contains(key)) return null;
        long ms = Durations.parse(t.getString(key));
        if (ms < 0) {
            log.warning("tables." + name + "." + key + ": bad duration " + t.getString(key));
            return null;
        }
        return ms;
    }

    private static int[] range(ConfigurationSection s, String key, int fallback) {
        return range(s.get(key), fallback);
    }

    /** n, or [min, max]; min ≥ 0 and max ≥ min. */
    static int[] range(Object value, int fallback) {
        int min = fallback, max = fallback;
        if (value instanceof Number n) min = max = n.intValue();
        else if (value instanceof List<?> list && !list.isEmpty()) {
            min = list.get(0) instanceof Number n ? n.intValue() : fallback;
            max = list.get(list.size() - 1) instanceof Number n ? n.intValue() : min;
        }
        min = Math.max(0, min);
        return new int[]{min, Math.max(min, max)};
    }

    public Table get(String name) {
        return name == null ? null : tables.get(name.toLowerCase(Locale.ROOT));
    }

    public Collection<Table> all() {
        return tables.values();
    }

    /** Appends a held item to a table (creating it) and reloads. */
    public void addItem(String name, ItemStack held, int weight, int min, int max) throws IOException {
        String key = "tables." + name.toLowerCase(Locale.ROOT);
        if (!yaml.contains(key + ".rolls")) yaml.set(key + ".rolls", List.of(1, 3));
        var entries = new ArrayList<Map<?, ?>>(yaml.getMapList(key + ".entries"));
        var entry = new LinkedHashMap<String, Object>();
        ItemStack one = held.asOne();
        if (one.isSimilar(new ItemStack(one.getType()))) entry.put("material", one.getType().name());
        else entry.put("item", one);
        entry.put("amount", min == max ? (Object) min : List.of(min, max));
        entry.put("weight", weight);
        entries.add(entry);
        yaml.set(key + ".entries", entries);
        yaml.save(file);
        load();
    }

    /** Fills an inventory from a table: the vanilla table first, then the drawn entries in random free slots. */
    public void fill(Table table, Inventory inventory, Location location) {
        var random = ThreadLocalRandom.current();
        if (table.vanilla() != null) {
            LootTable vanilla = Bukkit.getLootTable(table.vanilla());
            if (vanilla == null) log.warning("Loot table " + table.vanilla() + " not found (table " + table.name() + ")");
            else vanilla.fillInventory(inventory, new Random(random.nextLong()), new LootContext.Builder(location).build());
        }
        for (Drop drop : table.drops().roll(random, table.rollsMin(), table.rollsMax())) {
            int amount = drop.min() >= drop.max() ? drop.min() : random.nextInt(drop.min(), drop.max() + 1);
            int stackSize = Math.max(1, drop.template().getMaxStackSize());
            while (amount > 0) {
                ItemStack stack = drop.template().clone();
                stack.setAmount(Math.min(amount, stackSize));
                amount -= stack.getAmount();
                place(inventory, stack, random);
            }
        }
    }

    private static void place(Inventory inventory, ItemStack stack, Random random) {
        var free = new ArrayList<Integer>();
        ItemStack[] contents = inventory.getStorageContents();
        for (int i = 0; i < contents.length; i++) if (contents[i] == null || contents[i].isEmpty()) free.add(i);
        if (free.isEmpty()) inventory.addItem(stack); // merges where it can; drops the rest
        else inventory.setItem(free.get(random.nextInt(free.size())), stack);
    }
}
