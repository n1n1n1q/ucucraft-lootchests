package net.ucucraft.lootchests;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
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
        List.of("help", "set", "remove", "info", "refill", "list", "tables", "additem", "reload");

    private LootService service;
    private final Lang lang = new Lang(this);
    private BukkitTask task;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "tables.yml").exists()) saveResource("tables.yml", false);
        var tables = new LootTables(new File(getDataFolder(), "tables.yml"), getLogger(), id ->
                lang.plain("template-name", "name", Character.toUpperCase(id.charAt(0)) + id.substring(1)));
        var chests = new ChestRegistry(new File(getDataFolder(), "chests.yml"), getLogger());
        service = new LootService(chests, tables, getLogger());
        chests.load();
        reload();
        getServer().getPluginManager().registerEvents(new ChestListener(service, lang), this);
        getLogger().info(chests.all().size() + " loot chests, " + tables.all().size() + " tables");
    }

    @Override
    public void onDisable() {
        if (service != null) service.chests().save();
    }

    private void reload() {
        reloadConfig();
        lang.load(getConfig().getString("language", "en"));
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
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> {
                lang.send(sender, "help-header");
                for (String s : SUBCOMMANDS) if (!s.equals("help")) lang.line(sender, "help-" + s);
            }
            case "reload" -> {
                reload();
                lang.send(sender, "reloaded", "tables", String.valueOf(service.tables().all().size()));
            }
            case "list" -> list(sender);
            case "tables" -> {
                for (LootTables.Table t : service.tables().all())
                    lang.line(sender, t.vanilla() != null ? "table-line-vanilla" : "table-line", "table", t.name(),
                        "entries", String.valueOf(t.drops().entries().size()), "min", String.valueOf(t.rollsMin()),
                        "max", String.valueOf(t.rollsMax()), "vanilla", String.valueOf(t.vanilla()));
                if (service.tables().all().isEmpty()) lang.send(sender, "no-tables");
            }
            case "set", "remove", "info", "refill", "additem" -> {
                if (!(sender instanceof Player player)) {
                    lang.send(sender, "players-only");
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
            default -> lang.send(sender, "usage");
        }
        return true;
    }

    private Block target(Player player) {
        Block block = player.getTargetBlockExact(6);
        if (block == null || !(block.getState(false) instanceof Container)) {
            lang.send(player, "look-at-container");
            return null;
        }
        return block;
    }

    private void set(Player player, String[] args) {
        if (args.length < 2) {
            lang.send(player, "usage-set");
            return;
        }
        if (service.tables().get(args[1]) == null) {
            lang.send(player, "no-such-table", "table", args[1]);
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
        lang.send(player, "set", "table", chest.table, "delay", service.respawn(chest).describe());
    }

    private Long parse(Player player, String text) {
        long ms = Durations.parse(text);
        if (ms < 0) {
            lang.send(player, "bad-duration", "text", text);
            return null;
        }
        return ms;
    }

    private LootChest targetChest(Player player) {
        Block block = target(player);
        if (block == null) return null;
        LootChest chest = service.chests().find(block);
        if (chest == null) lang.send(player, "not-loot-chest");
        return chest;
    }

    private void remove(Player player) {
        LootChest chest = targetChest(player);
        if (chest == null) return;
        service.chests().remove(chest);
        service.chests().save();
        lang.send(player, "removed");
    }

    private void info(Player player) {
        LootChest chest = targetChest(player);
        if (chest == null) return;
        lang.send(player, "info", "table", chest.table, "delay", service.respawn(chest).describe());
        if (chest.state == State.FILLED) lang.line(player, "info-filled");
        else lang.line(player, "info-looted", "time", Durations.format(chest.refillAt - System.currentTimeMillis()));
    }

    private void refill(Player player) {
        LootChest chest = targetChest(player);
        if (chest == null) return;
        if (service.refill(chest)) {
            service.chests().save();
            lang.send(player, "refilled", "table", chest.table);
        } else lang.send(player, "refill-failed");
    }

    private void addItem(Player player, String[] args) {
        if (args.length < 3) {
            lang.send(player, "usage-additem");
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.isEmpty()) {
            lang.send(player, "hold-item");
            return;
        }
        int weight, min, max;
        try {
            weight = Integer.parseInt(args[2]);
            min = args.length >= 4 ? Integer.parseInt(args[3]) : held.getAmount();
            max = args.length >= 5 ? Integer.parseInt(args[4]) : min;
        } catch (NumberFormatException e) {
            lang.send(player, "not-whole-numbers");
            return;
        }
        if (weight <= 0 || min < 1 || max < min) {
            lang.send(player, "bad-amounts");
            return;
        }
        try {
            service.tables().addItem(args[1], held, weight, min, max);
            lang.send(player, "added", "item", held.getType().getKey().getKey(),
                "amount", min == max ? String.valueOf(min) : min + "–" + max, "weight", String.valueOf(weight),
                "table", args[1].toLowerCase(Locale.ROOT));
        } catch (IOException e) {
            lang.send(player, "save-failed", "error", String.valueOf(e.getMessage()));
        }
    }

    private void list(CommandSender sender) {
        var all = service.chests().all();
        if (all.isEmpty()) {
            lang.send(sender, "no-chests");
            return;
        }
        long now = System.currentTimeMillis();
        lang.send(sender, "list-header", "count", String.valueOf(all.size()));
        for (LootChest c : all)
            lang.line(sender, c.state == State.FILLED ? "list-line-filled" : "list-line-looted", "where", c.where(),
                "table", c.table, "time", Durations.format(c.refillAt - now));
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
}
