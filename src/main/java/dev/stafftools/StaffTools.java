package dev.stafftools;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class StaffTools extends JavaPlugin implements TabExecutor, Listener {

    public static final LegacyComponentSerializer AMP = LegacyComponentSerializer.legacyAmpersand();
    private static final List<String> DURATION_HINTS = List.of("5m", "30m", "1h", "6h", "1d", "7d", "30d");

    private TimeoutManager timeouts;
    private StaffGui gui;

    @Override
    public void onEnable() {
        timeouts = new TimeoutManager(this);
        gui = new StaffGui(this, timeouts);

        getServer().getPluginManager().registerEvents(gui, this);
        getServer().getPluginManager().registerEvents(this, this);

        for (String name : List.of("staff", "alert", "timeout", "untimeout")) {
            var cmd = getCommand(name);
            if (cmd != null) {
                cmd.setExecutor(this);
                cmd.setTabCompleter(this);
            }
        }
        getLogger().info("StaffTools enabled.");
    }

    // ------------------------------------------------------------------ login block

    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        TimeoutManager.Entry entry = timeouts.get(e.getUniqueId());
        if (entry != null) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, kickMessage(entry));
        }
    }

    public Component kickMessage(TimeoutManager.Entry entry) {
        return AMP.deserialize("&c&lYou are timed out\n\n"
                + "&7Reason: &f" + entry.reason() + "\n"
                + "&7Time left: &f" + DurationUtil.format(entry.remaining()) + "\n"
                + "&7By: &f" + entry.by());
    }

    // ------------------------------------------------------------------ actions (shared with GUI)

    public void broadcastAlert(String message) {
        Component chat = AMP.deserialize("&c&l[ALERT] &f" + message);
        Title title = Title.title(
                AMP.deserialize("&c&lALERT"),
                AMP.deserialize("&f" + message),
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofSeconds(1)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(chat);
            p.showTitle(title);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.0f);
        }
        Bukkit.getConsoleSender().sendMessage(chat);
    }

    /** Applies a timeout and kicks the player if online. */
    public void applyTimeout(CommandSender by, OfflinePlayer target, String fallbackName, long ms, String reason) {
        String name = target.getName() != null ? target.getName() : fallbackName;
        timeouts.set(target.getUniqueId(), name, ms, reason, by.getName());
        TimeoutManager.Entry entry = timeouts.get(target.getUniqueId());
        Player online = target.getPlayer();
        if (online != null && entry != null) {
            online.kick(kickMessage(entry));
        }
        by.sendMessage(AMP.deserialize("&aTimed out &f" + name + " &afor &f" + DurationUtil.format(ms)
                + " &7(" + reason + ")"));
    }

    public OfflinePlayer resolve(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online;
        return Bukkit.getOfflinePlayerIfCached(name);
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "staff" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("This command can only be used in-game.");
                    return true;
                }
                gui.openMain(p);
            }
            case "alert" -> {
                if (args.length == 0) {
                    sender.sendMessage(AMP.deserialize("&cUsage: /alert <message>"));
                    return true;
                }
                broadcastAlert(String.join(" ", args));
            }
            case "timeout" -> {
                if (args.length < 2) {
                    sender.sendMessage(AMP.deserialize("&cUsage: /timeout <player> <duration> [reason]"));
                    sender.sendMessage(AMP.deserialize("&7Duration examples: 30m, 2h, 1d, 1d12h, 1w"));
                    return true;
                }
                OfflinePlayer target = resolve(args[0]);
                if (target == null) {
                    sender.sendMessage(AMP.deserialize("&cPlayer &f" + args[0] + " &chas never joined this server."));
                    return true;
                }
                long ms = DurationUtil.parse(args[1]);
                if (ms <= 0) {
                    sender.sendMessage(AMP.deserialize("&cInvalid duration. Examples: 30m, 2h, 1d, 1d12h, 1w"));
                    return true;
                }
                String reason = args.length > 2
                        ? String.join(" ", Arrays.copyOfRange(args, 2, args.length))
                        : "No reason given";
                applyTimeout(sender, target, args[0], ms, reason);
            }
            case "untimeout" -> {
                if (args.length != 1) {
                    sender.sendMessage(AMP.deserialize("&cUsage: /untimeout <player>"));
                    return true;
                }
                OfflinePlayer target = resolve(args[0]);
                if (target == null || !timeouts.remove(target.getUniqueId())) {
                    sender.sendMessage(AMP.deserialize("&cThat player is not timed out."));
                    return true;
                }
                sender.sendMessage(AMP.deserialize("&aRemoved timeout from &f" + args[0] + "&a."));
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if (cmd.equals("timeout")) {
            if (args.length == 1) {
                for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            } else if (args.length == 2) {
                out.addAll(DURATION_HINTS);
            }
        } else if (cmd.equals("untimeout") && args.length == 1) {
            for (TimeoutManager.Entry e : timeouts.active()) out.add(e.name());
        }
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
