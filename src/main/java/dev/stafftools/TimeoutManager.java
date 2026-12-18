package dev.stafftools;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/** Stores active timeouts (temporary join bans) and persists them to timeouts.yml. */
public final class TimeoutManager {

    public record Entry(UUID id, String name, long until, String reason, String by) {
        public long remaining() {
            return until - System.currentTimeMillis();
        }
    }

    private final StaffTools plugin;
    private final File file;
    private final Map<UUID, Entry> map = new LinkedHashMap<>();

    public TimeoutManager(StaffTools plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "timeouts.yml");
        load();
    }

    private synchronized void load() {
        map.clear();
        if (!file.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = cfg.getConfigurationSection("timeouts");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                ConfigurationSection s = root.getConfigurationSection(key);
                if (s == null) continue;
                Entry e = new Entry(
                        id,
                        s.getString("name", "unknown"),
                        s.getLong("until"),
                        s.getString("reason", "No reason given"),
                        s.getString("by", "unknown"));
                if (e.remaining() > 0) map.put(id, e);
            } catch (IllegalArgumentException ignored) {
                // bad UUID key, skip
            }
        }
    }

    private synchronized void save() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (Entry e : map.values()) {
            String base = "timeouts." + e.id();
            cfg.set(base + ".name", e.name());
            cfg.set(base + ".until", e.until());
            cfg.set(base + ".reason", e.reason());
            cfg.set(base + ".by", e.by());
        }
        try {
            plugin.getDataFolder().mkdirs();
            cfg.save(file);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Could not save timeouts.yml", ex);
        }
    }

    public synchronized void set(UUID id, String name, long durationMs, String reason, String by) {
        map.put(id, new Entry(id, name, System.currentTimeMillis() + durationMs, reason, by));
        save();
    }

    public synchronized boolean remove(UUID id) {
        boolean removed = map.remove(id) != null;
        if (removed) save();
        return removed;
    }

    /** @return the active entry, or null if none / expired. */
    public synchronized Entry get(UUID id) {
        Entry e = map.get(id);
        if (e == null) return null;
        if (e.remaining() <= 0) {
            map.remove(id);
            save();
            return null;
        }
        return e;
    }

    public synchronized List<Entry> active() {
        boolean changed = map.values().removeIf(e -> e.remaining() <= 0);
        if (changed) save();
        return new ArrayList<>(map.values());
    }
}
