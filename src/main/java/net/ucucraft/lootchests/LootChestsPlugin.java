package net.ucucraft.lootchests;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.ucucraft.lootchests.ChestRegistry.LootChest;
import net.ucucraft.lootchests.ChestRegistry.State;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class LootChestsPlugin extends JavaPlugin {
    private static final List<String> SUBCOMMANDS =
        List.of("set", "remove", "info", "refill", "list", "tables", "additem", "reload");

    private LootService service;
    private BukkitTask task;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "tables.yml").exists()) saveResource("tables.yml", false);
        var tables = new LootTables(new File(getDataFolder(), "tables.yml"), getLogger());
        var chests = new ChestRegistry(new File(getDataFolder(), "chests.yml"), getLogger());
        service = new LootService(chests, tables, getLogger());
        chests.load();
        reload();
        getServer().getPluginManager().registerEvents(new ChestListener(service), this);
        getLogger().info(chests.all().size() + " loot chests, " + tables.all().size() + " tables");
    }

    @Override
    public void onDisable() {
        if (service != null) service.chests().save();
    }

    private void reload() {
        reloadConfig();
        service.configure(getConfig());
        service.tables().load();
        for (LootChest c : service.chests().all())
            if (service.tables().get(c.table) == null)
                getLogger().warning("Loot chest at " + c.where() + " uses missing table " + c.table);
        if (task != null) task.cancel();
        long period = Math.max(1, getConfig().getLong("check-interval", 5)) * 20;
        task = getServer().getScheduler().runTaskTimer(this, service::tick, period, period);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) return false;
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                reload();
                ok(sender, "Reloaded config and " + service.tables().all().size() + " tables.");
            }
            case "list" -> list(sender);
            case "tables" -> {
                for (LootTables.Table t : service.tables().all())
                    info(sender, t.name() + ": " + t.drops().entries().size() + " entries, rolls "
                        + t.rollsMin() + "–" + t.rollsMax() + (t.vanilla() != null ? ", vanilla " + t.vanilla() : ""));
                if (service.tables().all().isEmpty()) info(sender, "No tables. Add one in tables.yml.");
            }
            case "set", "remove", "info", "refill", "additem" -> {
                if (!(sender instanceof Player player)) {
                    error(sender, "Run this in game.");
                    return true;
                }
                switch (sub) {
                    case "set" -> set(player, args);
                    case "remove" -> remove(player);
                    case "info" -> info(player);
                    case "refill" -> refill(player);
                    default -> addItem(player, args);
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private Block target(Player player) {
        Block block = player.getTargetBlockExact(6);
        if (block == null || !(block.getState(false) instanceof Container)) {
            error(player, "Look at a chest, barrel or other container within 6 blocks.");
            return null;
        }
        return block;
    }

    private void set(Player player, String[] args) {
        if (args.length < 2) {
            error(player, "Usage: /lootchest set <table> [respawn] [noise]");
            return;
        }
        if (service.tables().get(args[1]) == null) {
            error(player, "No table " + args[1] + ". See /lootchest tables.");
            return;
        }
        Long respawn = null, noise = null;
        if (args.length >= 3 && (respawn = parse(player, args[2])) == null) return;
        if (args.length >= 4 && (noise = parse(player, args[3])) == null) return;
        Block block = target(player);
        if (block == null) return;
        LootChest chest = service.chests().find(block);
        if (chest == null) chest = service.chests().add(block);
        chest.table = args[1].toLowerCase(Locale.ROOT);
        chest.respawn = respawn;
        chest.noise = noise;
        service.refill(chest);
        service.chests().save();
        ok(player, "Loot chest set: table " + chest.table + ", refills " + service.respawn(chest).describe()
            + " after it is looted. Filled now.");
    }

    private Long parse(Player player, String text) {
        long ms = Durations.parse(text);
        if (ms < 0) {
            error(player, "Not a duration: " + text + " (try 90s, 30m, 1h30m, 2d)");
            return null;
        }
        return ms;
    }

    private LootChest targetChest(Player player) {
        Block block = target(player);
        if (block == null) return null;
        LootChest chest = service.chests().find(block);
        if (chest == null) error(player, "That container is not a loot chest.");
        return chest;
    }

    private void remove(Player player) {
        LootChest chest = targetChest(player);
        if (chest == null) return;
        service.chests().remove(chest);
        service.chests().save();
        ok(player, "No longer a loot chest. Its contents were left as they are.");
    }

    private void info(Player player) {
        LootChest chest = targetChest(player);
        if (chest == null) return;
        info(player, "Table " + chest.table + ", refills " + service.respawn(chest).describe() + " after looting.");
        if (chest.state == State.FILLED) info(player, "Filled; waiting to be looted.");
        else info(player, "Looted; refills in " + Durations.format(chest.refillAt - System.currentTimeMillis()) + ".");
    }

    private void refill(Player player) {
        LootChest chest = targetChest(player);
        if (chest == null) return;
        if (service.refill(chest)) {
            service.chests().save();
            ok(player, "Refilled from " + chest.table + ".");
        } else error(player, "Could not refill; see the server log.");
    }

    private void addItem(Player player, String[] args) {
        if (args.length < 3) {
            error(player, "Usage: /lootchest additem <table> <weight> [min] [max]");
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.isEmpty()) {
            error(player, "Hold the item to add.");
            return;
        }
        int weight, min, max;
        try {
            weight = Integer.parseInt(args[2]);
            min = args.length >= 4 ? Integer.parseInt(args[3]) : held.getAmount();
            max = args.length >= 5 ? Integer.parseInt(args[4]) : min;
        } catch (NumberFormatException e) {
            error(player, "Weight and amounts must be whole numbers.");
            return;
        }
        if (weight <= 0 || min < 1 || max < min) {
            error(player, "Weight must be positive and 1 ≤ min ≤ max.");
            return;
        }
        try {
            service.tables().addItem(args[1], held, weight, min, max);
            ok(player, "Added " + held.getType().getKey().getKey() + " ×" + (min == max ? min : min + "–" + max)
                + " (weight " + weight + ") to " + args[1].toLowerCase(Locale.ROOT) + ".");
        } catch (IOException e) {
            error(player, "Could not save tables.yml: " + e.getMessage());
        }
    }

    private void list(CommandSender sender) {
        var all = service.chests().all();
        if (all.isEmpty()) {
            info(sender, "No loot chests.");
            return;
        }
        long now = System.currentTimeMillis();
        for (LootChest c : all)
            info(sender, c.where() + " · " + c.table + " · " + (c.state == State.FILLED ? "filled"
                : "refills in " + Durations.format(c.refillAt - now)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        Stream<String> options = Stream.empty();
        if (args.length == 1) options = SUBCOMMANDS.stream();
        else if (args.length == 2 && (args[0].equalsIgnoreCase("set") || args[0].equalsIgnoreCase("additem")))
            options = service.tables().all().stream().map(LootTables.Table::name);
        else if (args[0].equalsIgnoreCase("set") && (args.length == 3 || args.length == 4))
            options = Stream.of("30m", "1h", "2h", "1d", "5m", "0s");
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return new ArrayList<>(options.filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList());
    }

    private static void ok(CommandSender to, String text) {
        to.sendMessage(Component.text(text, NamedTextColor.GREEN));
    }

    private static void info(CommandSender to, String text) {
        to.sendMessage(Component.text(text, NamedTextColor.GRAY));
    }

    private static void error(CommandSender to, String text) {
        to.sendMessage(Component.text(text, NamedTextColor.RED));
    }
}
