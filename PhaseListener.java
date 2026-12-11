package com.kazet.civilization;

import com.kazet.civilization.GameStateManager.Phase;
import com.kazet.civilization.GameStateManager.Team;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class PhaseListener implements Listener {

    private final CivilizationV2 plugin;
    private final GameStateManager state;
    private final TeamManager teams;
    private final WorldAndBorderManager worlds;
    private BukkitTask cleanupTask;

    /** Jeda sebelum world game dihapus otomatis setelah game selesai. */
    private static final int CLEANUP_DELAY_SECONDS = 30;

    public PhaseListener(CivilizationV2 plugin, GameStateManager state, TeamManager teams,
                         WorldAndBorderManager worlds) {
        this.plugin = plugin;
        this.state = state;
        this.teams = teams;
        this.worlds = worlds;
    }

    public void setPhase(Phase next) {
        state.phase = next;
        if (next == Phase.FASE_0) {
            state.startTime = System.currentTimeMillis();
            worlds.applyAllBorders();
        } else if (next == Phase.FASE_1) {
            worlds.releaseAllBorders();
            spectateUnteamed();
        } else if (next == Phase.FASE_2) {
            evacuateNether();
        }
        state.save();
        plugin.getDebug().log("PHASE", "Fase -> " + next.name());
        Bukkit.broadcast(Component.text(announcement(next), NamedTextColor.GOLD));
    }

    private String announcement(Phase p) {
        return switch (p) {
            case FASE_0 -> "FASE 0 dimulai: semua pemain berkumpul di titik tengah (border 50, mode adventure), Nether dan The End ditutup, PvP mati. Buat tim: /create team <nama>, box tim langsung dibuat dan kamu jadi survival. Atur anggota lewat menu: /team. Keluar atau di-kick dari tim = semua barang hangus dan balik ke titik tengah.";
            case FASE_1 -> "FASE 1 dimulai: border tengah dihapus, Nether terbuka untuk cari Netherite, The End ditutup, PvP mati. Pemain tanpa tim jadi spectator.";
            case FASE_2 -> "FASE 2 dimulai: Nether ditutup lagi, PvP aktif, mati sekali langsung tereliminasi. Pemain tanpa tim tetap spectator (hanya admin yang bisa memasukkan ke tim).";
            case FINISHED -> "Game selesai.";
            case IDLE -> "Game direset.";
        };
    }

    /** HIGHEST supaya menimpa plugin world lain (Multiverse-NetherPortals dll) yang ikut mengubah tujuan portal. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        // Hanya portal di world game; portal world utama/lobby tidak disentuh.
        if (!state.isActive() || !worlds.isGameWorld(e.getFrom().getWorld())) return;
        if (e.getCause() == TeleportCause.END_PORTAL) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(Component.text("The End ditutup total.", NamedTextColor.RED));
        } else if (e.getCause() == TeleportCause.NETHER_PORTAL) {
            if (state.phase != Phase.FASE_1) {
                e.setCancelled(true);
                e.getPlayer().sendMessage(Component.text("Nether sedang ditutup.", NamedTextColor.RED));
            } else {
                worlds.redirectPortal(e);
            }
        }
    }

    /** Awal FASE 1: pemain online di world game yang belum punya tim jadi SPECTATOR (tetap di tempatnya). */
    private void spectateUnteamed() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (worlds.isGameWorld(p.getWorld()) && state.getTeamOf(p.getUniqueId()) == null) setSpectator(p);
        }
    }

    private void evacuateNether() {
        World nether = Bukkit.getWorld(WorldAndBorderManager.NETHER_NAME);
        if (nether == null) return;
        Location spawn = worlds.centerSpawn();
        if (spawn == null) return;
        for (Player p : new ArrayList<>(nether.getPlayers())) p.teleport(spawn);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!state.isActive() || state.phase == Phase.FASE_2) return;
        if (!(e.getEntity() instanceof Player victim)) return;
        if (!worlds.isGameWorld(victim.getWorld())) return;
        UUID attacker = teams.resolveAttacker(e.getDamager());
        if (attacker == null || attacker.equals(victim.getUniqueId())) return;
        e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (state.phase != Phase.FASE_2) return;
        Player p = e.getEntity();
        Team t = state.getTeamOf(p.getUniqueId());
        if (t == null || state.isEliminated(p.getUniqueId())) return;
        state.eliminated.put(p.getUniqueId(), true);
        state.save();
        plugin.getDebug().log("PHASE", "Eliminasi: " + p.getName() + " (" + t.name + ")");
        checkTeam(t);
    }

    public boolean eliminate(UUID id, String reason) {
        Team t = state.getTeamOf(id);
        if (t == null || state.isEliminated(id)) return false;
        state.eliminated.put(id, true);
        state.save();
        Player p = Bukkit.getPlayer(id);
        String name = p != null ? p.getName() : String.valueOf(Bukkit.getOfflinePlayer(id).getName());
        plugin.getDebug().log("PHASE", "Eliminasi (" + reason + "): " + name + " (" + t.name + ")");
        if (p != null) {
            setSpectator(p);
            Location spot = worlds.spectatorSpot();
            if (spot != null) p.teleport(spot);
            p.sendMessage(Component.text("Kamu dieliminasi oleh admin.", NamedTextColor.RED));
        }
        checkTeam(t);
        return true;
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        if (!state.isActive()) return;
        Player p = e.getPlayer();
        boolean out = state.phase == Phase.FASE_2 && state.isEliminated(p.getUniqueId());
        // Bed/anchor hanya dipakai di luar FASE 0 dan kalau ada di world game (bed lobby diabaikan).
        boolean keepBed = state.phase != Phase.FASE_0 && (e.isBedSpawn() || e.isAnchorSpawn())
                && worlds.isGameWorld(e.getRespawnLocation().getWorld());
        Location spawn = out ? worlds.centerSpawn() : worlds.spawnFor(p.getUniqueId());
        if (spawn != null && (out || !keepBed)) {
            e.setRespawnLocation(spawn);
        }
        if (out) {
            Bukkit.getScheduler().runTask(plugin, () -> setSpectator(p));
        }
    }

    /** Jadikan SPECTATOR dan catat supaya bisa dipulihkan saat game berakhir (juga jika offline). */
    public void setSpectator(Player p) {
        state.spectators.add(p.getUniqueId());
        state.adventure.remove(p.getUniqueId());
        p.setGameMode(GameMode.SPECTATOR);
        state.save();
    }

    /** FASE 1 dan FASE 2: pemain tanpa tim SPECTATOR. FASE 2: yang tereliminasi juga SPECTATOR. */
    private boolean mustSpectate(UUID id) {
        if (state.phase == Phase.FASE_1 || state.phase == Phase.FASE_2) {
            if (state.getTeamOf(id) == null) return true;
        }
        return state.phase == Phase.FASE_2 && state.isEliminated(id);
    }

    /**
     * Plugin login (AuthMe) memindahkan pemain ke lokasi simpanan/spawn-nya SETELAH /login, menimpa tp kita saat join.
     * Dengar LoginEvent AuthMe lewat reflection (tanpa dependency compile), lalu pulihkan posisi game lagi.
     */
    @SuppressWarnings("unchecked")
    public void hookAuthMe() {
        Plugin authMe = Bukkit.getPluginManager().getPlugin("AuthMe");
        if (authMe == null) return;
        try {
            Class<? extends Event> cls = (Class<? extends Event>) Class.forName(
                    "fr.xephi.authme.events.LoginEvent", true, authMe.getClass().getClassLoader());
            Bukkit.getPluginManager().registerEvent(cls, this, EventPriority.MONITOR, (listener, event) -> {
                if (!cls.isInstance(event)) return;
                try {
                    Object o = event.getClass().getMethod("getPlayer").invoke(event);
                    if (!(o instanceof Player p)) return;
                    // Tunda beberapa tick supaya jalan setelah AuthMe selesai memindahkan pemain.
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (p.isOnline()) restoreOnJoin(p);
                    }, 3L);
                } catch (ReflectiveOperationException ex) {
                    plugin.getDebug().log("AUTH", "Gagal baca LoginEvent AuthMe: " + ex);
                }
            }, plugin);
            plugin.getDebug().log("AUTH", "Hook AuthMe LoginEvent aktif");
        } catch (ClassNotFoundException | ClassCastException ex) {
            plugin.getDebug().log("AUTH", "Hook AuthMe gagal: " + ex);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        // 1 tick kemudian supaya menimpa penempatan default server.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) restoreOnJoin(p);
        });
    }

    private void restoreOnJoin(Player p) {
        UUID id = p.getUniqueId();
        if (!state.isActive()) {
            // Game belum mulai / sudah selesai: tidak ada spectator. Pulihkan sisa spectator lama.
            boolean wasSpec = state.spectators.remove(id);
            boolean wasAdv = state.adventure.remove(id);
            if (wasSpec || wasAdv) {
                p.setGameMode(GameMode.SURVIVAL);
                p.teleport(worlds.mainSpawn());
                state.save();
            }
            if (state.glowing.contains(id)) {
                clearGlow(p);
                state.save();
            }
            return;
        }
        if (state.wipe.contains(id)) worlds.wipeItems(p);
        boolean spec = mustSpectate(id);
        boolean fromSpec = false;
        if (spec) {
            setSpectator(p);
        } else if (state.spectators.remove(id)) {
            p.setGameMode(GameMode.SURVIVAL);
            state.save();
            fromSpec = true;
        }
        if (!spec) worlds.syncMode(p);
        Location dest = null;
        GameStateManager.SavedLoc sl = state.lastLoc.get(id);
        if (sl != null) {
            World w = Bukkit.getWorld(sl.world());
            boolean netherClosed = WorldAndBorderManager.NETHER_NAME.equals(sl.world())
                    && state.phase != Phase.FASE_1;
            if (w != null && !netherClosed) {
                dest = new Location(w, sl.x(), sl.y(), sl.z(), sl.yaw(), sl.pitch());
            }
        }
        boolean inGameWorld = p.getWorld().getName().equals(WorldAndBorderManager.WORLD_NAME)
                || p.getWorld().getName().equals(WorldAndBorderManager.NETHER_NAME);
        if (dest == null && (!inGameWorld || sl != null)) {
            dest = spec ? worlds.spectatorSpot() : worlds.spawnFor(id);
        }
        // FASE 0: anggota tim yang box-nya sudah siap harus ada di dalam box (bukan di titik tengah lama).
        Team mine = state.getTeamOf(id);
        if (state.phase == Phase.FASE_0 && mine != null && mine.boxReady) {
            Location cur = dest != null ? dest : p.getLocation();
            if (!worlds.insideBox(mine, cur)) dest = worlds.boxSpawn(mine);
        } else if (state.phase == Phase.FASE_0 && mine == null && !p.hasPermission("civilization.admin")) {
            // Tim dibubarkan admin saat offline: kembali ke titik kumpul tengah.
            Location cur = dest != null ? dest : p.getLocation();
            if (!worlds.insideCenter(cur)) dest = worlds.centerSpawn();
        }
        if (mine == null && state.glowing.contains(id)) {
            clearGlow(p);
            state.save();
        }
        if (fromSpec && mine == null) dest = worlds.centerSpawn();
        if (dest != null) p.teleport(dest);
        // Info cara main hanya untuk yang masih di titik tengah FASE 0 (tanpa tim / box timnya belum siap).
        if (state.phase == Phase.FASE_0 && (mine == null || !mine.boxReady)) sendIntro(p);
    }

    /** Panduan singkat cara main. Tanpa klik teks, aman untuk Bedrock/HP. Dikirim 10 detik setelah join supaya tidak tertimbun chat lain. */
    private void sendIntro(Player p) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || state.phase != Phase.FASE_0) return;
            Team t = state.getTeamOf(p.getUniqueId());
            if (t != null && t.boxReady) return;
            p.sendMessage(Component.text("=== CIVILIZATION: CARA MAIN ===", NamedTextColor.GOLD));
            p.sendMessage(Component.text("Kamu di titik kumpul (FASE 0). Di sini kamu mode Adventure, "
                    + "belum bisa ngapa-ngapain sampai punya tim.", NamedTextColor.YELLOW));
            p.sendMessage(Component.text("1. Bikin tim: /create team <nama> (kamu jadi Raja), atau minta Raja "
                    + "invite kamu lewat /team. Maks 4 orang. Solo juga boleh.", NamedTextColor.WHITE));
            p.sendMessage(Component.text("2. Begitu tim jadi, box tim disiapkan otomatis dan kamu dipindah ke sana "
                    + "(mode Survival). Tidak perlu tekan apa-apa.", NamedTextColor.WHITE));
            p.sendMessage(Component.text("3. Selesaikan 5 quest tim: Raja, Besi, Diamond, Mob, Enchant. "
                    + "Cek progress di /quest.", NamedTextColor.WHITE));
            p.sendMessage(Component.text("4. FASE 1: border dibuka dan Nether terbuka untuk cari Netherite. "
                    + "PvP masih mati. Yang belum punya tim di FASE 1 jadi spectator.", NamedTextColor.WHITE));
            p.sendMessage(Component.text("5. FASE 2: PvP nyala, mati sekali langsung tereliminasi. "
                    + "Tim terakhir yang hidup menang.", NamedTextColor.WHITE));
            p.sendMessage(Component.text("Info lain: chat hanya terbaca radius 30 blok.", NamedTextColor.GRAY));
        }, 200L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        saveLast(e.getPlayer());
        state.save();
    }

    /** Simpan posisi terakhir kalau pemain ada di world game; hapus catatan kalau di luar. */
    public void saveLast(Player p) {
        if (!state.isActive()) return;
        Location l = p.getLocation();
        String wn = l.getWorld() == null ? "" : l.getWorld().getName();
        if (wn.equals(WorldAndBorderManager.WORLD_NAME) || wn.equals(WorldAndBorderManager.NETHER_NAME)) {
            state.lastLoc.put(p.getUniqueId(), new GameStateManager.SavedLoc(
                    wn, l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch()));
        } else {
            state.lastLoc.remove(p.getUniqueId());
        }
    }

    /** Dipanggil saat plugin dimatikan (stop/restart) supaya posisi semua pemain online tersimpan. */
    public void saveAllLast() {
        for (Player p : Bukkit.getOnlinePlayers()) saveLast(p);
    }

    /**
     * Hapus game: lepas border, pulihkan spectator online, pindahkan pemain ke world utama,
     * hapus world game, reset state ke IDLE. Dipakai saat game selesai (otomatis) dan /civil reset.
     */
    public void cleanupGame() {
        if (cleanupTask != null) {
            cleanupTask.cancel();
            cleanupTask = null;
        }
        worlds.cancelGeneration();
        worlds.releaseAllBorders();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (state.spectators.remove(p.getUniqueId()) && p.getGameMode() == GameMode.SPECTATOR) {
                p.setGameMode(GameMode.SURVIVAL);
            }
            if (state.adventure.remove(p.getUniqueId()) && p.getGameMode() == GameMode.ADVENTURE) {
                p.setGameMode(GameMode.SURVIVAL);
            }
            clearGlow(p);
        }
        worlds.destroyWorlds();
        state.resetAll();
        plugin.getDebug().log("PHASE", "Cleanup: world game dihapus, state di-reset");
    }

    private void clearGlow(Player p) {
        if (state.glowing.remove(p.getUniqueId())) p.removePotionEffect(PotionEffectType.GLOWING);
    }

    /** Jadwalkan penghapusan world game otomatis setelah game selesai. */
    public void scheduleCleanup(int seconds) {
        if (cleanupTask != null) cleanupTask.cancel();
        Bukkit.broadcast(Component.text("World game akan dihapus dalam " + seconds + " detik.",
                NamedTextColor.YELLOW));
        cleanupTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            cleanupTask = null;
            cleanupGame();
            Bukkit.broadcast(Component.text("World game dihapus. Kembali ke lobby.", NamedTextColor.YELLOW));
        }, seconds * 20L);
    }

    private int alive(Team t) {
        int n = 0;
        for (UUID id : t.members) {
            if (!state.isEliminated(id)) n++;
        }
        return n;
    }

    /** Dipanggil setelah tim dibubarkan admin: di FASE 2 sisa tim <= 1 berarti game selesai. */
    public void recheckWinner() {
        if (state.phase != Phase.FASE_2) return;
        List<Team> remaining = new ArrayList<>();
        for (Team x : state.teams.values()) {
            if (alive(x) > 0) remaining.add(x);
        }
        if (remaining.size() <= 1) finish(remaining.isEmpty() ? null : remaining.get(0));
    }

    private void checkTeam(Team t) {
        if (alive(t) > 0) return;
        Bukkit.broadcast(Component.text(t.name + " tereliminasi!", NamedTextColor.RED));
        plugin.getDebug().log("PHASE", t.name + " tereliminasi");
        List<Team> remaining = new ArrayList<>();
        for (Team x : state.teams.values()) {
            if (alive(x) > 0) remaining.add(x);
        }
        if (remaining.size() <= 1) finish(remaining.isEmpty() ? null : remaining.get(0));
    }

    private void finish(Team winner) {
        state.winner = winner;
        state.phase = Phase.FINISHED;
        state.save();
        String text = winner == null ? "Game selesai: semua tim tereliminasi." : winner.name + " menang!";
        plugin.getDebug().log("PHASE", "FINISHED. " + text);
        Bukkit.broadcast(Component.text(text, NamedTextColor.GREEN));
        scheduleCleanup(CLEANUP_DELAY_SECONDS);
    }
}
