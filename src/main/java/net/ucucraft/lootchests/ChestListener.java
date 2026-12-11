package net.ucucraft.lootchests;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.ucucraft.lootchests.ChestRegistry.LootChest;
import net.ucucraft.lootchests.ChestRegistry.State;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Refills due chests when opened, notices looting, and forgets destroyed loot chests. */
public final class ChestListener implements Listener {
    private final LootService service;
    /** What each viewer saw on opening a filled loot chest. */
    private final Map<UUID, Map<ItemStack, Integer>> opened = new HashMap<>();

    public ChestListener(LootService service) {
        this.service = service;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        LootChest chest = service.chests().find(event.getClickedBlock());
        if (chest != null && service.due(chest)) service.refill(chest);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        LootChest chest = service.chests().find(event.getInventory().getHolder(false));
        if (chest == null || chest.state != State.FILLED) return;
        opened.put(event.getPlayer().getUniqueId(), totals(event.getInventory()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        Map<ItemStack, Integer> before = opened.remove(event.getPlayer().getUniqueId());
        if (before == null) return;
        LootChest chest = service.chests().find(event.getInventory().getHolder(false));
        if (chest == null || chest.state != State.FILLED) return;
        boolean looted = switch (service.lootedWhen()) {
            case EMPTY -> event.getInventory().isEmpty();
            case TAKE -> taken(before, totals(event.getInventory()));
        };
        if (looted) service.markLooted(chest);
    }

    private static Map<ItemStack, Integer> totals(Inventory inventory) {
        var totals = new HashMap<ItemStack, Integer>();
        for (ItemStack stack : inventory.getStorageContents())
            if (stack != null && !stack.isEmpty()) totals.merge(stack.asOne(), stack.getAmount(), Integer::sum);
        return totals;
    }

    /** Whether any kind of item is fewer than before (swapping loot for junk still counts). */
    static <K> boolean taken(Map<K, Integer> before, Map<K, Integer> after) {
        for (var e : before.entrySet())
            if (after.getOrDefault(e.getKey(), 0) < e.getValue()) return true;
        return false;
    }

    // Breaking or blowing up the registered block deletes the loot chest. MONITOR, so a break
    // another plugin cancels keeps it. If only the other half of a double chest goes, the
    // registered half is still a chest and stays a loot chest.

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (forget(event.getBlock()))
            event.getPlayer().sendMessage(Component.text("Loot chest removed.", NamedTextColor.GRAY));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().forEach(this::forget);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().forEach(this::forget);
    }

    private boolean forget(Block block) {
        LootChest chest = service.chests().at(block);
        if (chest == null) return false;
        service.chests().remove(chest);
        service.chests().save();
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent event) {
        if (service.blockHoppers() && service.chests().find(event.getSource().getHolder(false)) != null)
            event.setCancelled(true);
    }
}
