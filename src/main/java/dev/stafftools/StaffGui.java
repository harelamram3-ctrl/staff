package dev.stafftools;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class StaffGui implements Listener {

    private enum Type { MAIN, PLAYERS, PLAYER, TIMEOUTS }

    private static final class Holder implements InventoryHolder {
        final Type type;
        final UUID target;
        final int page;
        Inventory inventory;

        Holder(Type type, UUID target, int page) {
            this.type = type;
            this.target = target;
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private static final int PAGE_SIZE = 45;
    private static final String[] DURATIONS = {"5m", "30m", "1h", "6h", "1d", "7d"};
    private static final String[] DURATION_LABELS = {"5 minutes", "30 minutes", "1 hour", "6 hours", "1 day", "7 days"};

    private final StaffTools plugin;
    private final TimeoutManager timeouts;
    private final NamespacedKey targetKey;
    private final Set<UUID> awaitingAlert = new HashSet<>();

    public StaffGui(StaffTools plugin, TimeoutManager timeouts) {
        this.plugin = plugin;
        this.timeouts = timeouts;
        this.targetKey = new NamespacedKey(plugin, "target");
    }

    // ------------------------------------------------------------------ item helpers

    private static Component text(String s) {
        return StaffTools.AMP.deserialize(s).decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack it = new ItemStack(material);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(text(name));
        if (lore.length > 0) {
            List<Component> l = new ArrayList<>();
            for (String s : lore) l.add(text(s));
            meta.lore(l);
        }
        it.setItemMeta(meta);
        return it;
    }

    private ItemStack head(OfflinePlayer op, String name, String... lore) {
        ItemStack it = item(Material.PLAYER_HEAD, name, lore);
        SkullMeta sm = (SkullMeta) it.getItemMeta();
        sm.setOwningPlayer(op);
        sm.getPersistentDataContainer().set(targetKey, PersistentDataType.STRING, op.getUniqueId().toString());
        it.setItemMeta(sm);
        return it;
    }

    private UUID targetOf(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        String s = it.getItemMeta().getPersistentDataContainer().get(targetKey, PersistentDataType.STRING);
        if (s == null) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void fillEmpty(Inventory inv) {
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < inv.getSize(); i++) {
            if (inv.getItem(i) == null) inv.setItem(i, filler);
        }
    }

    private Inventory create(Holder h, int size, String title) {
        Inventory inv = Bukkit.createInventory(h, size, text(title));
        h.inventory = inv;
        return inv;
    }

    // ------------------------------------------------------------------ menus

    public void openMain(Player p) {
        Holder h = new Holder(Type.MAIN, null, 0);
        Inventory inv = create(h, 27, "&8Staff Panel");
        inv.setItem(11, item(Material.PLAYER_HEAD, "&aPlayers", "&7Online players:  &f" + Bukkit.getOnlinePlayers().size(),
                "", "&eClick to manage players"));
        inv.setItem(13, item(Material.BELL, "&cBroadcast Alert", "&7Send an alert to the whole server", "",
                "&eClick, then type the message in chat"));
        inv.setItem(15, item(Material.CLOCK, "&6Active Timeouts", "&7Currently timed out:  &f" + timeouts.active().size(),
                "", "&eClick to view / remove"));
        fillEmpty(inv);
        p.openInventory(inv);
    }

    private void openPlayers(Player p, int page) {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        players.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        int maxPage = Math.max(0, (players.size() - 1) / PAGE_SIZE);
        page = Math.max(0, Math.min(page, maxPage));

        Holder h = new Holder(Type.PLAYERS, null, page);
        Inventory inv = create(h, 54, "&8Players (page " + (page + 1) + "/" + (maxPage + 1) + ")");
        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < players.size(); i++) {
            Player t = players.get(start + i);
            inv.setItem(i, head(t, "&f" + t.getName(), "&eClick to manage"));
        }
        if (page > 0) inv.setItem(45, item(Material.ARROW, "&ePrevious page"));
        inv.setItem(49, item(Material.BARRIER, "&cBack"));
        if (page < maxPage) inv.setItem(53, item(Material.ARROW, "&eNext page"));
        fillEmpty(inv);
        p.openInventory(inv);
    }

    private void openPlayer(Player p, UUID targetId) {
        OfflinePlayer target = Bukkit.getOfflinePlayer(targetId);
        String name = target.getName() != null ? target.getName() : "Unknown";
        Holder h = new Holder(Type.PLAYER, targetId, 0);
        Inventory inv = create(h, 27, "&8Manage: " + name);

        TimeoutManager.Entry active = timeouts.get(targetId);
        inv.setItem(4, head(target, "&f" + name,
                active == null ? "&7Not timed out" : "&cTimed out: " + DurationUtil.format(active.remaining()) + " left"));
        for (int i = 0; i < DURATIONS.length; i++) {
            inv.setItem(10 + i, item(Material.CLOCK, "&6Timeout: " + DURATION_LABELS[i],
                    "&7Blocks " + name + " from joining", "&7for " + DURATION_LABELS[i] + " and kicks them now.", "",
                    "&eClick to apply"));
        }
        inv.setItem(16, item(Material.IRON_DOOR, "&cKick", "&7Kick the player (no ban)"));
        if (active != null) {
            inv.setItem(20, item(Material.LIME_DYE, "&aRemove timeout", "&7Let " + name + " join again"));
        }
        inv.setItem(22, item(Material.BARRIER, "&cBack"));
        fillEmpty(inv);
        p.openInventory(inv);
    }

    private void openTimeouts(Player p) {
        Holder h = new Holder(Type.TIMEOUTS, null, 0);
        Inventory inv = create(h, 54, "&8Active Timeouts");
        List<TimeoutManager.Entry> list = timeouts.active();
        for (int i = 0; i < PAGE_SIZE && i < list.size(); i++) {
            TimeoutManager.Entry e = list.get(i);
            inv.setItem(i, head(Bukkit.getOfflinePlayer(e.id()), "&f" + e.name(),
                    "&7Time left: &f" + DurationUtil.format(e.remaining()),
                    "&7Reason: &f" + e.reason(),
                    "&7By: &f" + e.by(), "",
                    "&eClick to remove timeout"));
        }
        inv.setItem(49, item(Material.BARRIER, "&cBack"));
        fillEmpty(inv);
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------ click handling

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
        if (!p.hasPermission("stafftools.staff")) {
            p.closeInventory();
            return;
        }
        ItemStack current = e.getCurrentItem();
        if (current == null || current.getType().isAir()) return;
        if (current.getType() == Material.GRAY_STAINED_GLASS_PANE) return;

        int slot = e.getSlot();
        switch (h.type) {
            case MAIN -> clickMain(p, slot);
            case PLAYERS -> clickPlayers(p, h, slot, current);
            case PLAYER -> clickPlayer(p, h, slot);
            case TIMEOUTS -> clickTimeouts(p, slot, current);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        awaitingAlert.remove(e.getPlayer().getUniqueId());
    }

    private void clickMain(Player p, int slot) {
        switch (slot) {
            case 11 -> openPlayers(p, 0);
            case 13 -> {
                if (!p.hasPermission("stafftools.alert")) {
                    p.sendMessage(StaffTools.AMP.deserialize("&cYou don't have permission to send alerts."));
                    return;
                }
                p.closeInventory();
                awaitingAlert.add(p.getUniqueId());
                p.sendMessage(StaffTools.AMP.deserialize(
                        "&eType the alert message in chat. Type &fcancel &eto abort."));
            }
            case 15 -> openTimeouts(p);
            default -> { }
        }
    }

    private void clickPlayers(Player p, Holder h, int slot, ItemStack current) {
        switch (slot) {
            case 45 -> openPlayers(p, h.page - 1);
            case 53 -> openPlayers(p, h.page + 1);
            case 49 -> openMain(p);
            default -> {
                UUID id = targetOf(current);
                if (id != null) openPlayer(p, id);
            }
        }
    }

    private void clickPlayer(Player p, Holder h, int slot) {
        OfflinePlayer target = Bukkit.getOfflinePlayer(h.target);
        String name = target.getName() != null ? target.getName() : "Unknown";

        if (slot == 22) {
            openPlayers(p, 0);
            return;
        }
        if (slot >= 10 && slot < 10 + DURATIONS.length) {
            if (!p.hasPermission("stafftools.timeout")) {
                p.sendMessage(StaffTools.AMP.deserialize("&cYou don't have permission to timeout players."));
                return;
            }
            long ms = DurationUtil.parse(DURATIONS[slot - 10]);
            p.closeInventory();
            plugin.applyTimeout(p, target, name, ms, "Timed out via staff panel");
            return;
        }
        if (slot == 16) {
            Player online = target.getPlayer();
            p.closeInventory();
            if (online == null) {
                p.sendMessage(StaffTools.AMP.deserialize("&c" + name + " is no longer online."));
                return;
            }
            online.kick(StaffTools.AMP.deserialize("&cYou were kicked by staff."));
            p.sendMessage(StaffTools.AMP.deserialize("&aKicked &f" + name + "&a."));
            return;
        }
        if (slot == 20) {
            if (!p.hasPermission("stafftools.timeout")) return;
            if (timeouts.remove(h.target)) {
                p.sendMessage(StaffTools.AMP.deserialize("&aRemoved timeout from &f" + name + "&a."));
            }
            openPlayer(p, h.target);
        }
    }

    private void clickTimeouts(Player p, int slot, ItemStack current) {
        if (slot == 49) {
            openMain(p);
            return;
        }
        UUID id = targetOf(current);
        if (id == null) return;
        if (!p.hasPermission("stafftools.timeout")) {
            p.sendMessage(StaffTools.AMP.deserialize("&cYou don't have permission to remove timeouts."));
            return;
        }
        if (timeouts.remove(id)) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(id);
            p.sendMessage(StaffTools.AMP.deserialize("&aRemoved timeout from &f"
                    + (op.getName() != null ? op.getName() : id.toString()) + "&a."));
        }
        openTimeouts(p);
    }

    // ------------------------------------------------------------------ alert via chat

    @EventHandler
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        if (!awaitingAlert.remove(p.getUniqueId())) return;
        e.setCancelled(true);
        String msg = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (msg.isEmpty() || msg.equalsIgnoreCase("cancel")) {
                p.sendMessage(StaffTools.AMP.deserialize("&7Alert cancelled."));
                return;
            }
            if (!p.hasPermission("stafftools.alert")) return;
            plugin.broadcastAlert(msg);
        });
    }
}
