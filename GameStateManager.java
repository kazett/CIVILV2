package com.kazet.civilization;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Menyimpan/memuat seluruh state game ke plugins/CivilizationV2/data.yml. */
public class GameStateManager {

    public enum Phase { IDLE, FASE_0, FASE_1, FASE_2, FINISHED }

    /** Progress quest otomatis satu tim (quest ke-5, Raja, = tim punya raja). */
    public static class TeamQuest {
        public static final int IRON_TARGET = 64;
        public static final int MOB_TARGET = 40;
        public static final int TOTAL = 5;

        public boolean iron;
        public boolean diamond;
        public boolean enchant;
        public int mobKills;

        public boolean mobDone() { return mobKills >= MOB_TARGET; }
    }

    /** Tim dinamis: dibuat pemain saat game berjalan, jumlah bebas. */
    public static class Team {
        public final int id;
        public final String name;
        /** Raja = pembuat tim. */
        public UUID king;
        /** Hadiah raja (nether star) sudah diberikan. */
        public boolean kingRewarded;
        /** Slot box sudah dipesan dan box sedang/sudah disiapkan (otomatis saat tim dibuat). Anggota TIDAK dikunci. */
        public boolean ready;
        /** Slot box di BoxLayout (-1 = belum dapat). */
        public int slot = -1;
        /** Box sudah siap (titik spawn dihitung); border kurungan tim = box ini. */
        public boolean boxReady;
        public double spawnX;
        public double spawnY;
        public double spawnZ;
        public final List<UUID> members = new ArrayList<>();
        public final TeamQuest quest = new TeamQuest();
        /** Hadiah quest (nama quest) yang sudah tercapai tapi belum diterima raja (raja offline). */
        public final List<String> rewardPending = new ArrayList<>();

        public Team(int id, String name) {
            this.id = id;
            this.name = name;
        }

        public int doneCount() {
            return (king != null ? 1 : 0) + (quest.iron ? 1 : 0) + (quest.diamond ? 1 : 0)
                    + (quest.mobDone() ? 1 : 0) + (quest.enchant ? 1 : 0);
        }

        public boolean allDone() { return doneCount() == TeamQuest.TOTAL; }
    }

    /** Posisi terakhir pemain saat logout di world game (disimpan ke data.yml). */
    public record SavedLoc(String world, double x, double y, double z, float yaw, float pitch) { }

    private final CivilizationV2 plugin;
    private final File file;
    private BukkitTask autoSaveTask;

    // ---- state ----
    public Phase phase = Phase.IDLE;
    public long seed = 0L;
    public long startTime = 0L;
    public Team winner = null;
    public int nextTeamId = 1;
    public final Map<Integer, Team> teams = new LinkedHashMap<>();
    public final Map<UUID, Boolean> eliminated = new HashMap<>();
    /** Posisi terakhir di world game per pemain (dipakai untuk tp balik saat login). */
    public final Map<UUID, SavedLoc> lastLoc = new HashMap<>();
    /** Pemain yang plugin jadikan SPECTATOR; dipulihkan ke SURVIVAL saat game berakhir (juga yang offline). */
    public final Set<UUID> spectators = new HashSet<>();
    /** Pemain yang sedang diberi efek Glowing oleh plugin (raja); dibersihkan saat game berakhir, juga yang offline. */
    public final Set<UUID> glowing = new HashSet<>();
    /** Pemain yang plugin jadikan ADVENTURE (di titik tengah FASE 0); dipulihkan ke SURVIVAL saat game berakhir. */
    public final Set<UUID> adventure = new HashSet<>();
    /** Pemain offline yang di-kick/keluar tim di FASE 0: barangnya dihanguskan saat login berikutnya. */
    public final Set<UUID> wipe = new HashSet<>();

    public GameStateManager(CivilizationV2 plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    public boolean isActive() {
        return phase == Phase.FASE_0 || phase == Phase.FASE_1 || phase == Phase.FASE_2;
    }

    public Team getTeamOf(UUID id) {
        for (Team t : teams.values()) {
            if (t.members.contains(id)) return t;
        }
        return null;
    }

    public boolean isEliminated(UUID id) {
        return eliminated.getOrDefault(id, false);
    }

    /** Buat tim baru; pembuat otomatis jadi raja dan anggota pertama. */
    public Team addTeam(String name, UUID king) {
        Team t = new Team(nextTeamId++, name);
        t.king = king;
        t.members.add(king);
        teams.put(t.id, t);
        save();
        return t;
    }

    /** Cari tim dari nama (tanpa peduli huruf besar/kecil). */
    public Team findTeam(String name) {
        for (Team t : teams.values()) {
            if (t.name.equalsIgnoreCase(name)) return t;
        }
        return null;
    }

    /** Reset penuh ke IDLE (dipakai /civil reset). */
    public void resetAll() {
        phase = Phase.IDLE;
        seed = 0L;
        startTime = 0L;
        winner = null;
        nextTeamId = 1;
        teams.clear();
        eliminated.clear();
        lastLoc.clear();
        wipe.clear();
        save();
    }

    // ---- persistence ----

    public synchronized void save() {
        try {
            YamlConfiguration y = new YamlConfiguration();
            y.set("phase", phase.name());
            y.set("seed", seed);
            y.set("startTime", startTime);
            y.set("winner", winner == null ? 0 : winner.id);
            y.set("nextTeamId", nextTeamId);
            for (Team t : teams.values()) {
                String p = "teams." + t.id;
                y.set(p + ".name", t.name);
                y.set(p + ".king", t.king == null ? null : t.king.toString());
                y.set(p + ".kingRewarded", t.kingRewarded);
                y.set(p + ".ready", t.ready);
                y.set(p + ".slot", t.slot);
                y.set(p + ".boxReady", t.boxReady);
                y.set(p + ".spawnX", t.spawnX);
                y.set(p + ".spawnY", t.spawnY);
                y.set(p + ".spawnZ", t.spawnZ);
                List<String> members = new ArrayList<>();
                for (UUID u : t.members) members.add(u.toString());
                y.set(p + ".members", members);
                y.set(p + ".iron", t.quest.iron);
                y.set(p + ".diamond", t.quest.diamond);
                y.set(p + ".enchant", t.quest.enchant);
                y.set(p + ".mobKills", t.quest.mobKills);
                y.set(p + ".rewardPending", new ArrayList<>(t.rewardPending));
            }
            for (Map.Entry<UUID, Boolean> e : eliminated.entrySet()) {
                y.set("eliminated." + e.getKey(), e.getValue());
            }
            for (Map.Entry<UUID, SavedLoc> e : lastLoc.entrySet()) {
                String p = "lastLoc." + e.getKey();
                SavedLoc l = e.getValue();
                y.set(p + ".world", l.world());
                y.set(p + ".x", l.x());
                y.set(p + ".y", l.y());
                y.set(p + ".z", l.z());
                y.set(p + ".yaw", (double) l.yaw());
                y.set(p + ".pitch", (double) l.pitch());
            }
            List<String> specs = new ArrayList<>();
            for (UUID u : spectators) specs.add(u.toString());
            y.set("spectators", specs);
            List<String> glows = new ArrayList<>();
            for (UUID u : glowing) glows.add(u.toString());
            y.set("glowing", glows);
            List<String> advs = new ArrayList<>();
            for (UUID u : adventure) advs.add(u.toString());
            y.set("adventure", advs);
            List<String> wipes = new ArrayList<>();
            for (UUID u : wipe) wipes.add(u.toString());
            y.set("wipe", wipes);
            File dir = file.getParentFile();
            if (!dir.exists() && !dir.mkdirs()) {
                plugin.getLogger().warning("Gagal membuat folder " + dir);
                return;
            }
            y.save(file);
        } catch (IOException | RuntimeException e) {
            plugin.getDebug().error("Gagal save data.yml", e);
        }
    }

    public synchronized void load() {
        teams.clear();
        eliminated.clear();
        lastLoc.clear();
        spectators.clear();
        glowing.clear();
        adventure.clear();
        wipe.clear();
        if (!file.exists()) return;
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
            try {
                phase = Phase.valueOf(y.getString("phase", "IDLE"));
            } catch (IllegalArgumentException ex) {
                phase = Phase.IDLE;
            }
            seed = y.getLong("seed", 0L);
            startTime = y.getLong("startTime", 0L);
            nextTeamId = Math.max(1, y.getInt("nextTeamId", 1));
            ConfigurationSection ts = y.getConfigurationSection("teams");
            if (ts != null) {
                for (String k : ts.getKeys(false)) {
                    loadTeam(ts, k);
                }
            }
            winner = teams.get(y.getInt("winner", 0));
            ConfigurationSection el = y.getConfigurationSection("eliminated");
            if (el != null) {
                for (String k : el.getKeys(false)) {
                    try { eliminated.put(UUID.fromString(k), el.getBoolean(k)); } catch (IllegalArgumentException ignored) { }
                }
            }
            ConfigurationSection ll = y.getConfigurationSection("lastLoc");
            if (ll != null) {
                for (String k : ll.getKeys(false)) {
                    try {
                        String p = k + ".";
                        lastLoc.put(UUID.fromString(k), new SavedLoc(ll.getString(p + "world", ""),
                                ll.getDouble(p + "x"), ll.getDouble(p + "y"), ll.getDouble(p + "z"),
                                (float) ll.getDouble(p + "yaw"), (float) ll.getDouble(p + "pitch")));
                    } catch (IllegalArgumentException ignored) { }
                }
            }
            for (String s : y.getStringList("glowing")) {
                try { glowing.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
            }
            for (String s : y.getStringList("adventure")) {
                try { adventure.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
            }
            for (String s : y.getStringList("wipe")) {
                try { wipe.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
            }
            for (String s : y.getStringList("spectators")) {
                try { spectators.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
            }
        } catch (RuntimeException e) {
            plugin.getDebug().error("Gagal load data.yml", e);
        }
    }

    private void loadTeam(ConfigurationSection ts, String key) {
        int id;
        try {
            id = Integer.parseInt(key);
        } catch (NumberFormatException ex) {
            return;
        }
        String p = key + ".";
        String name = ts.getString(p + "name");
        if (name == null) return;
        Team t = new Team(id, name);
        String king = ts.getString(p + "king");
        if (king != null) {
            try { t.king = UUID.fromString(king); } catch (IllegalArgumentException ignored) { }
        }
        t.kingRewarded = ts.getBoolean(p + "kingRewarded");
        t.ready = ts.getBoolean(p + "ready");
        t.slot = ts.getInt(p + "slot", -1);
        t.boxReady = ts.getBoolean(p + "boxReady") && t.slot >= 0;
        t.spawnX = ts.getDouble(p + "spawnX");
        t.spawnY = ts.getDouble(p + "spawnY");
        t.spawnZ = ts.getDouble(p + "spawnZ");
        for (String s : ts.getStringList(p + "members")) {
            try { t.members.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
        }
        t.quest.iron = ts.getBoolean(p + "iron");
        t.quest.diamond = ts.getBoolean(p + "diamond");
        t.quest.enchant = ts.getBoolean(p + "enchant");
        t.quest.mobKills = ts.getInt(p + "mobKills");
        t.rewardPending.addAll(ts.getStringList(p + "rewardPending"));
        teams.put(id, t);
    }

    /** Auto-save tiap 60 detik (1200 tick). */
    public void startAutoSave() {
        stopAutoSave();
        autoSaveTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::save, 1200L, 1200L);
    }

    public void stopAutoSave() {
        if (autoSaveTask != null) {
            autoSaveTask.cancel();
            autoSaveTask = null;
        }
    }
}
