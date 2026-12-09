package com.kazet.civilization;

import com.kazet.civilization.GameStateManager.Phase;
import com.kazet.civilization.GameStateManager.Team;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.stream.Stream;

public class WorldAndBorderManager implements Listener {

    public static final String WORLD_NAME = "civil_world";
    public static final String NETHER_NAME = "civil_world_nether";
    private static final String ADMIN_PERMISSION = "civilization.admin";
    public static final double GLOBAL_SIZE = 2000.0;
    /** Sisi persegi border titik kumpul di tengah world (hanya aktif di FASE 0). */
    public static final double CENTER_SIZE = 50.0;
    private static final String TERRAFORM_GENERATOR = "TerraformGenerator";
    private static final int MAX_ATTEMPTS = 12;
    private static final int SPAWN_SEARCH_RADIUS = 20;
    private static final Set<Material> UNSAFE_GROUND = Set.of(Material.MAGMA_BLOCK, Material.CACTUS);

    /** Area persegi tempat pemain dikurung (sumbu X/Z). */
    private record Region(double minX, double maxX, double minZ, double maxZ) {
        boolean contains(Location l) {
            return l.getX() >= minX && l.getX() <= maxX && l.getZ() >= minZ && l.getZ() <= maxZ;
        }

        Location clamp(Location l) {
            Location c = l.clone();
            c.setX(Math.max(minX + 0.5, Math.min(maxX - 0.5, l.getX())));
            c.setZ(Math.max(minZ + 0.5, Math.min(maxZ - 0.5, l.getZ())));
            return c;
        }
    }

    private static final double HALF = CENTER_SIZE / 2.0;
    private static final Region CENTER = new Region(-HALF, HALF, -HALF, HALF);

    private static final int BOX_SPAWN_SEARCH = 40;
    private static final long NOTICE_INTERVAL_MS = 2000L;

    private final CivilizationV2 plugin;
    private final GameStateManager state;
    private final Map<UUID, Long> lastNotice = new HashMap<>();
    private boolean generating;
    private int genToken;

    public WorldAndBorderManager(CivilizationV2 plugin, GameStateManager state) {
        this.plugin = plugin;
        this.state = state;
    }

    public World world() {
        return Bukkit.getWorld(WORLD_NAME);
    }

    /** Spawn world utama (lobby) tempat pemain dikembalikan setelah game selesai/reset. */
    public Location mainSpawn() {
        return Bukkit.getWorlds().get(0).getSpawnLocation();
    }

    /** Titik tengah world game untuk pemain SPECTATOR. Null jika world belum ada. */
    public Location spectatorSpot() {
        World w = world();
        if (w == null) return null;
        return new Location(w, 0.5, w.getHighestBlockYAt(0, 0) + 3, 0.5);
    }

    public boolean isGenerating() {
        return generating;
    }

    /** Batalkan pencarian world yang sedang berjalan (dipakai saat reset). */
    public void cancelGeneration() {
        genToken++;
        generating = false;
    }

    /**
     * Cari seed yang layak, SATU percobaan per tick (supaya server tidak freeze/watchdog).
     * Callback dipanggil di main thread dengan true jika world siap, false jika gagal/dibatalkan.
     */
    public void generate(Consumer<Boolean> done) {
        if (generating) {
            done.accept(false);
            return;
        }
        generating = true;
        genToken++;
        destroyWorlds();
        attempt(1, genToken, done);
    }

    private void attempt(int n, int token, Consumer<Boolean> done) {
        if (token != genToken) return;
        if (n > MAX_ATTEMPTS) {
            generating = false;
            plugin.getDebug().log("WORLD", "Gagal menemukan seed layak setelah " + MAX_ATTEMPTS + " percobaan");
            done.accept(false);
            return;
        }
        long seed = ThreadLocalRandom.current().nextLong();
        boolean ok = false;
        try {
            World w = createWorld(WORLD_NAME, World.Environment.NORMAL, seed);
            if (w != null && safeCenter() != null) {
                state.seed = seed;
                state.save();
                applyNetherBorder(createWorld(NETHER_NAME, World.Environment.NETHER, seed));
                applyGlobalBorder(w);
                try {
                    LootChests.place(plugin, w);
                } catch (RuntimeException ex) {
                    plugin.getDebug().error("Gagal membuat chest loot", ex);
                }
                plugin.getDebug().log("WORLD", "World siap. seed=" + seed + " percobaan=" + n);
                ok = true;
            } else {
                plugin.getDebug().log("WORLD", "Seed ditolak: " + seed);
                removeWorld(WORLD_NAME);
            }
        } catch (RuntimeException ex) {
            plugin.getDebug().error("Error saat generate seed " + seed, ex);
            removeWorld(WORLD_NAME);
        }
        if (ok) {
            generating = false;
            done.accept(true);
            return;
        }
        if (n % 5 == 0) {
            Bukkit.broadcast(net.kyori.adventure.text.Component.text(
                    "Masih mencari world yang bagus (percobaan " + n + "/" + MAX_ATTEMPTS + ")...",
                    net.kyori.adventure.text.format.NamedTextColor.YELLOW));
        }
        Bukkit.getScheduler().runTask(plugin, () -> attempt(n + 1, token, done));
    }

    public void loadWorlds() {
        World w = createWorld(WORLD_NAME, World.Environment.NORMAL, state.seed);
        applyNetherBorder(createWorld(NETHER_NAME, World.Environment.NETHER, state.seed));
        if (w != null) applyGlobalBorder(w);
    }

    public void destroyWorlds() {
        removeWorld(NETHER_NAME);
        removeWorld(WORLD_NAME);
    }

    /** Titik kumpul aman di tengah (dalam border tengah). Null kalau tidak ketemu tempat berdiri aman. */
    public Location safeCenter() {
        World w = world();
        if (w == null) return null;
        for (int r = 0; r <= SPAWN_SEARCH_RADIUS; r += 3) {
            for (int dx = -r; dx <= r; dx += 3) {
                for (int dz = -r; dz <= r; dz += 3) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    Location l = standAt(w, dx, dz);
                    if (l != null) return l;
                }
            }
        }
        return null;
    }

    /** Titik kumpul tengah; kalau tidak ada tempat aman, jatuh ke permukaan di 0,0. Null jika world belum ada. */
    public Location centerSpawn() {
        World w = world();
        if (w == null) return null;
        Location l = safeCenter();
        return l != null ? l : new Location(w, 0.5, w.getHighestBlockYAt(0, 0) + 1, 0.5);
    }

    private boolean isAdmin(Player p) {
        return p.hasPermission(ADMIN_PERMISSION);
    }

    private void applyBorder(Player p) {
        if (isAdmin(p)) {
            p.setWorldBorder(null);
            return;
        }
        Region r = regionOf(p);
        WorldBorder b = Bukkit.createWorldBorder();
        b.setCenter((r.minX() + r.maxX()) / 2.0, (r.minZ() + r.maxZ()) / 2.0);
        b.setSize(r.maxX() - r.minX());
        p.setWorldBorder(b);
    }

    /** Pasang ulang border pemain sesuai area kurungannya (hanya FASE 0). */
    public void refreshBorder(Player p) {
        if (state.phase == Phase.FASE_0) applyBorder(p);
    }

    /** Lokasi ini di dalam area titik kumpul tengah (X/Z, di civil_world)? */
    public boolean insideCenter(Location l) {
        return l != null && l.getWorld() != null && WORLD_NAME.equals(l.getWorld().getName()) && CENTER.contains(l);
    }

    public void applyAllBorders() {
        for (Player p : Bukkit.getOnlinePlayers()) applyBorder(p);
        plugin.getDebug().log("WORLD", "Border FASE 0 dipasang (tengah " + (int) CENTER_SIZE + ", box tim sisi "
                + BoxLayout.BOX_SIZE + ")");
    }

    public void releaseAllBorders() {
        for (Player p : Bukkit.getOnlinePlayers()) p.setWorldBorder(null);
        lastNotice.clear();
        plugin.getDebug().log("WORLD", "Border FASE 0 dilepas");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (state.phase == Phase.FASE_0) applyBorder(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location to = e.getTo();
        Region r = regionFor(e.getPlayer(), to);
        if (r == null || r.contains(to)) return;
        e.setTo(r.clamp(to));
        notifyBorder(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Location to = e.getTo();
        Region r = regionFor(e.getPlayer(), to);
        if (r == null || r.contains(to)) return;
        e.setCancelled(true);
        notifyBorder(e.getPlayer());
    }

    public void startEnforcer() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::enforce, 1L, 1L);
    }

    /** Border visual per-pemain bisa ditembus (kendaraan, knockback, relog): tarik balik tiap tick. */
    private void enforce() {
        if (state.phase != Phase.FASE_0) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location l = p.getLocation();
            Region r = regionFor(p, l);
            if (r == null || r.contains(l)) continue;
            if (p.isInsideVehicle()) p.leaveVehicle();
            p.teleport(r.clamp(l));
            notifyBorder(p);
        }
    }

    /**
     * Bedrock (Geyser) tidak menampilkan border per-pemain, jadi pemain tidak melihat dinding.
     * Kasih tahu lewat action bar (dibatasi tiap 2 detik) saat pemain tertahan di batas area.
     */
    private void notifyBorder(Player p) {
        long now = System.currentTimeMillis();
        Long last = lastNotice.get(p.getUniqueId());
        if (last != null && now - last < NOTICE_INTERVAL_MS) return;
        lastNotice.put(p.getUniqueId(), now);
        p.sendActionBar(Component.text("Batas area! Kamu tidak bisa keluar dari sini di FASE 0.", NamedTextColor.RED));
    }

    /** Area kurungan pemain: box timnya kalau sudah siap, selain itu titik kumpul tengah. */
    private Region regionOf(Player p) {
        Team t = state.getTeamOf(p.getUniqueId());
        return t != null && t.boxReady ? boxRegion(t) : CENTER;
    }

    private static Region boxRegion(Team t) {
        int[] c = BoxLayout.center(t.slot);
        double h = BoxLayout.BOX_HALF;
        return new Region(c[0] - h, c[0] + h, c[1] - h, c[1] + h);
    }

    /** Area kurungan pemain di lokasi ini (FASE 0 di civil_world), null kalau tidak dikurung. */
    private Region regionFor(Player p, Location l) {
        if (state.phase != Phase.FASE_0) return null;
        if (l == null || l.getWorld() == null || !WORLD_NAME.equals(l.getWorld().getName())) return null;
        if (isAdmin(p)) return null;
        return regionOf(p);
    }

    // ------------------------------------------------------------------
    // Box tim (Tahap 3)
    // ------------------------------------------------------------------

    /** Pesan slot box kosong pertama untuk tim ini. @return indeks slot, atau -1 kalau semua slot terpakai. */
    public int assignSlot(Team t) {
        if (t.slot >= 0) return t.slot;
        Set<Integer> used = new HashSet<>();
        for (Team x : state.teams.values()) {
            if (x.slot >= 0) used.add(x.slot);
        }
        for (int i = 0; i < BoxLayout.capacity(); i++) {
            if (!used.contains(i)) {
                t.slot = i;
                return i;
            }
        }
        return -1;
    }

    /**
     * Muat chunk sekitar pusat box secara async (tidak freeze server), lalu cari titik spawn aman terdekat
     * dari pusat. Callback di main thread: true kalau box siap.
     */
    public void prepareBox(Team t, Consumer<Boolean> done) {
        World w = world();
        if (w == null || t.slot < 0) {
            done.accept(false);
            return;
        }
        int[] c = BoxLayout.center(t.slot);
        List<CompletableFuture<?>> loads = new ArrayList<>();
        for (int cx = (c[0] - BOX_SPAWN_SEARCH) >> 4; cx <= (c[0] + BOX_SPAWN_SEARCH) >> 4; cx++) {
            for (int cz = (c[1] - BOX_SPAWN_SEARCH) >> 4; cz <= (c[1] + BOX_SPAWN_SEARCH) >> 4; cz++) {
                loads.add(w.getChunkAtAsync(cx, cz));
            }
        }
        CompletableFuture.allOf(loads.toArray(new CompletableFuture<?>[0])).whenComplete((v, ex) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (ex != null || world() != w) {
                        plugin.getDebug().log("WORLD", "Box " + t.name + " gagal memuat chunk: " + ex);
                        done.accept(false);
                        return;
                    }
                    finishBox(t, w, c, done);
                }));
    }

    private void finishBox(Team t, World w, int[] c, Consumer<Boolean> done) {
        Location spot = null;
        for (int r = 0; r <= BOX_SPAWN_SEARCH && spot == null; r += 4) {
            for (int dx = -r; dx <= r && spot == null; dx += 4) {
                for (int dz = -r; dz <= r && spot == null; dz += 4) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    spot = standAt(w, c[0] + dx, c[1] + dz);
                }
            }
        }
        if (spot == null) {
            spot = new Location(w, c[0] + 0.5, w.getHighestBlockYAt(c[0], c[1]) + 1, c[1] + 0.5);
            plugin.getDebug().log("WORLD", "Box " + t.name + ": tidak ada tempat aman, pakai fallback di pusat");
        }
        t.spawnX = spot.getX();
        t.spawnY = spot.getY();
        t.spawnZ = spot.getZ();
        t.boxReady = true;
        state.save();
        plugin.getDebug().log("WORLD", "Box " + t.name + " siap: slot " + t.slot + " pusat " + c[0] + "," + c[1]
                + " spawn " + (int) t.spawnX + "," + (int) t.spawnY + "," + (int) t.spawnZ);
        done.accept(true);
    }

    /** Titik spawn box tim, null kalau box belum siap atau world belum ada. */
    public Location boxSpawn(Team t) {
        World w = world();
        if (w == null || t == null || !t.boxReady) return null;
        return new Location(w, t.spawnX, t.spawnY, t.spawnZ);
    }

    /** Spawn pemain: box timnya kalau ada, selain itu titik kumpul tengah. */
    public Location spawnFor(UUID id) {
        Location box = boxSpawn(state.getTeamOf(id));
        return box != null ? box : centerSpawn();
    }

    /** Lokasi ini di dalam box tim (X/Z)? */
    public boolean insideBox(Team t, Location l) {
        return t != null && t.boxReady && l != null && l.getWorld() != null
                && WORLD_NAME.equals(l.getWorld().getName()) && boxRegion(t).contains(l);
    }

    /** Pindahkan satu anggota ke box timnya, pasang border box, dan jadikan SURVIVAL. */
    public void sendToBox(Player p, Team t) {
        Location spot = boxSpawn(t);
        if (spot == null) return;
        p.teleport(spot);
        if (state.phase == Phase.FASE_0) applyBorder(p);
        syncMode(p);
    }

    /** Pindahkan semua anggota online ke box timnya. */
    public void teleportToBox(Team t) {
        for (UUID id : new ArrayList<>(t.members)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) sendToBox(p, t);
        }
    }

    /** Kembalikan pemain (tanpa tim) ke titik kumpul tengah: border tengah dan ADVENTURE. */
    public void sendToCenter(Player p) {
        Location c = centerSpawn();
        if (c != null) p.teleport(c);
        refreshBorder(p);
        syncMode(p);
    }

    /** Hanguskan semua barang pemain: inventory, armor, offhand, ender chest, dan XP. */
    public void wipeItems(Player p) {
        p.closeInventory();
        p.getInventory().clear();
        p.getInventory().setArmorContents(new ItemStack[4]);
        p.getInventory().setItemInOffHand(null);
        p.getEnderChest().clear();
        p.setLevel(0);
        p.setExp(0f);
        if (state.wipe.remove(p.getUniqueId())) state.save();
    }

    /** Pemain keluar dari tim di FASE 0: barang hangus, balik ke titik tengah. Offline: dihanguskan saat login. */
    public void evict(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p == null) {
            if (state.wipe.add(id)) state.save();
            return;
        }
        wipeItems(p);
        sendToCenter(p);
    }

    /**
     * Gamemode pemain biasa: FASE 0 di titik tengah (tanpa tim / box belum jadi) = ADVENTURE,
     * sudah di box atau fase lain = SURVIVAL. Admin dan spectator tidak disentuh.
     */
    public void syncMode(Player p) {
        if (!state.isActive() || isAdmin(p)) return;
        UUID id = p.getUniqueId();
        if (state.spectators.contains(id)) return;
        Team t = state.getTeamOf(id);
        boolean confined = state.phase == Phase.FASE_0 && (t == null || !t.boxReady);
        if (confined) {
            if (state.adventure.add(id)) state.save();
            if (p.getGameMode() != GameMode.ADVENTURE) p.setGameMode(GameMode.ADVENTURE);
        } else {
            if (state.adventure.remove(id)) state.save();
            if (p.getGameMode() != GameMode.SURVIVAL) p.setGameMode(GameMode.SURVIVAL);
        }
    }

    /** Setelah restart: tim yang sudah ready tapi box-nya belum selesai disiapkan diulang. */
    public void resumeBoxes() {
        for (Team t : new ArrayList<>(state.teams.values())) {
            if (!t.ready || t.boxReady || t.slot < 0) continue;
            prepareBox(t, ok -> {
                if (ok) teleportToBox(t);
            });
        }
    }

    private World createWorld(String name, World.Environment env, long seed) {
        WorldCreator creator = new WorldCreator(name).environment(env).seed(seed);
        if (env == World.Environment.NORMAL && Bukkit.getPluginManager().getPlugin(TERRAFORM_GENERATOR) != null) {
            creator.generator(TERRAFORM_GENERATOR);
        }
        World created = creator.createWorld();
        if (created != null) created.setDifficulty(Difficulty.NORMAL);
        return created;
    }

    private void applyGlobalBorder(World w) {
        WorldBorder b = w.getWorldBorder();
        b.setCenter(0, 0);
        b.setSize(GLOBAL_SIZE);
    }

    private void applyNetherBorder(World n) {
        if (n == null) return;
        WorldBorder b = n.getWorldBorder();
        b.setCenter(0, 0);
        b.setSize(GLOBAL_SIZE);
    }

    public boolean isGameWorld(World w) {
        return w != null && (WORLD_NAME.equals(w.getName()) || NETHER_NAME.equals(w.getName()));
    }

    /**
     * Arahkan portal Nether secara eksplisit: civil_world <-> civil_world_nether (koordinat 1:1),
     * supaya tidak pernah nyasar ke world utama server.
     */
    public void redirectPortal(PlayerPortalEvent e) {
        World overworld = world();
        World nether = Bukkit.getWorld(NETHER_NAME);
        World from = e.getFrom().getWorld();
        if (overworld == null || nether == null || from == null) {
            e.setCancelled(true);
            return;
        }
        Location f = e.getFrom();
        if (WORLD_NAME.equals(from.getName())) {
            double y = Math.max(10, Math.min(110, f.getY()));
            e.setTo(new Location(nether, f.getX(), y, f.getZ(), f.getYaw(), f.getPitch()));
        } else {
            e.setTo(new Location(overworld, f.getX(), f.getY(), f.getZ(), f.getYaw(), f.getPitch()));
        }
        e.setCanCreatePortal(true);
        plugin.getDebug().log("PORTAL", e.getPlayer().getName() + ": " + from.getName() + " -> "
                + (e.getTo() == null || e.getTo().getWorld() == null ? "null" : e.getTo().getWorld().getName()));
    }

    private Location standAt(World w, int x, int z) {
        int y = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block ground = w.getBlockAt(x, y, z);
        Material type = ground.getType();
        if (!type.isSolid() || UNSAFE_GROUND.contains(type) || Tag.LOGS.isTagged(type) || Tag.LEAVES.isTagged(type)) {
            return null;
        }
        Block feet = w.getBlockAt(x, y + 1, z);
        Block head = w.getBlockAt(x, y + 2, z);
        if (!feet.isPassable() || !head.isPassable() || feet.isLiquid() || head.isLiquid()) return null;
        return new Location(w, x + 0.5, y + 1, z + 0.5);
    }

    private void removeWorld(String name) {
        World w = Bukkit.getWorld(name);
        if (w != null) {
            Location fallback = mainSpawn();
            for (Player p : new ArrayList<>(w.getPlayers())) p.teleport(fallback);
            if (!Bukkit.unloadWorld(w, false)) {
                plugin.getDebug().log("WORLD", "Gagal unload world " + name);
                return;
            }
        }
        File dir = new File(Bukkit.getWorldContainer(), name);
        if (!dir.exists()) return;
        try (Stream<Path> walk = Files.walk(dir.toPath())) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException ex) {
            plugin.getDebug().error("Gagal hapus folder world " + name, ex);
        }
    }
}
