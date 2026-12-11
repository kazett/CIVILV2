package com.kazet.civilization;

import com.kazet.civilization.GameStateManager.Phase;
import com.kazet.civilization.GameStateManager.Team;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * /listteam: semua pemain melihat daftar tim + anggota online/offline (semua fase).
 * Admin (civilization.admin) bisa klik tim untuk bubarkan tim, tambah member, dan eliminasi pemain.
 * Semuanya inventory GUI (klik kiri biasa, aksi berbahaya klik 2x) supaya aman untuk Bedrock/HP.
 */
public class ListTeamGui implements Listener, CommandExecutor {

    private static final String PERMISSION = "civilization.admin";
    private static final long CONFIRM_MS = 5000L;
    private static final int MEMBER_FIRST_SLOT = 10;

    private static class Holder implements InventoryHolder {
        final Map<Integer, Runnable> actions = new HashMap<>();
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final CivilizationV2 plugin;
    private final GameStateManager state;
    private final WorldAndBorderManager worlds;
    private final PhaseListener phases;
    private final Map<String, Long> armed = new HashMap<>();

    public ListTeamGui(CivilizationV2 plugin, GameStateManager state, WorldAndBorderManager worlds,
                       PhaseListener phases) {
        this.plugin = plugin;
        this.state = state;
        this.worlds = worlds;
        this.phases = phases;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Perintah ini hanya untuk pemain.", NamedTextColor.RED));
            return true;
        }
        if (!p.hasPermission(PERMISSION)) {
            p.sendMessage(Component.text("Hanya admin yang bisa memakai perintah ini.", NamedTextColor.RED));
            return true;
        }
        openList(p);
        return true;
    }

    // ------------------------------------------------------------------
    // Daftar tim (admin saja)
    // ------------------------------------------------------------------

    private void openList(Player p) {
        if (!state.isActive()) {
            p.sendMessage(Component.text("Belum ada game yang berjalan.", NamedTextColor.RED));
            return;
        }
        boolean admin = p.hasPermission(PERMISSION);
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 54, Component.text("Daftar Tim (" + state.teams.size() + ")"));
        h.inventory = inv;
        if (state.teams.isEmpty()) {
            inv.setItem(22, item(Material.PAPER, "Belum ada tim", NamedTextColor.GRAY));
        }
        int slot = 0;
        for (Team t : new ArrayList<>(state.teams.values())) {
            if (slot >= 45) break;
            List<String> lore = new ArrayList<>();
            lore.add("Raja: " + (t.king == null ? "-" : nameOf(t.king)));
            lore.add("Anggota: " + TeamCommand.count(t.members.size())
                    + (t.boxReady ? " - box siap" : " - box belum siap"));
            for (UUID id : t.members) {
                String tag = state.isEliminated(id) ? "Tereliminasi" : Bukkit.getPlayer(id) != null ? "Online" : "Offline";
                lore.add(tag + ": " + nameOf(id));
            }
            if (admin) lore.add("Klik: kelola tim");
            inv.setItem(slot, item(Material.SHIELD, t.name, NamedTextColor.GOLD, lore.toArray(new String[0])));
            if (admin) {
                h.actions.put(slot, () -> later(() -> openTeamAdmin(p, t)));
            }
            slot++;
        }
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------
    // Kelola tim (admin)
    // ------------------------------------------------------------------

    private void openTeamAdmin(Player p, Team t) {
        if (!p.hasPermission(PERMISSION)) return;
        if (state.teams.get(t.id) != t) {
            later(() -> openList(p));
            return;
        }
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 27, Component.text("Kelola " + t.name));
        h.inventory = inv;
        inv.setItem(4, item(Material.CLOCK, t.name + " (" + TeamCommand.count(t.members.size()) + ")",
                NamedTextColor.AQUA, "Fase: " + state.phase.name()));
        int slot = MEMBER_FIRST_SLOT;
        for (UUID id : new ArrayList<>(t.members)) {
            boolean out = state.isEliminated(id);
            boolean online = Bukkit.getPlayer(id) != null;
            boolean king = id.equals(t.king);
            Material m = out ? Material.RED_DYE : king ? Material.GOLDEN_HELMET
                    : online ? Material.LIME_DYE : Material.GRAY_DYE;
            String status = out ? "Tereliminasi" : online ? "Online" : "Offline";
            boolean canEliminate = state.phase == Phase.FASE_2 && !out;
            inv.setItem(slot, item(m, nameOf(id) + (king ? " (Raja)" : ""), NamedTextColor.WHITE, status,
                    canEliminate ? "Klik 2x: eliminasi" : state.phase != Phase.FASE_2 ? "Eliminasi hanya di FASE 2" : ""));
            if (canEliminate) {
                h.actions.put(slot, () -> confirm(p, "elim:" + id, () -> {
                    if (!phases.eliminate(id, "admin " + p.getName())) {
                        p.sendMessage(Component.text("Gagal eliminasi.", NamedTextColor.RED));
                    }
                    plugin.getDebug().log("ADMIN", p.getName() + " eliminasi " + nameOf(id) + " (" + t.name + ")");
                    later(() -> openTeamAdmin(p, t));
                }));
            }
            slot++;
        }
        if (t.members.size() < TeamCommand.MAX_MEMBERS_ADMIN) {
            inv.setItem(20, item(Material.NAME_TAG, "TAMBAH MEMBER", NamedTextColor.GREEN,
                    "Pilih pemain online tanpa tim",
                    "Normal maks " + TeamCommand.MAX_MEMBERS + ", admin boleh sampai " + TeamCommand.MAX_MEMBERS_ADMIN));
            h.actions.put(20, () -> later(() -> openPicker(p, t)));
        }
        inv.setItem(22, item(Material.BARRIER, "BUBARKAN TIM", NamedTextColor.RED,
                "Klik 2x", "Semua anggota jadi tanpa tim", "FASE 0: barang anggota hangus"));
        h.actions.put(22, () -> confirm(p, "disband:" + t.id, () -> {
            p.closeInventory();
            disband(p, t);
        }));
        inv.setItem(24, item(Material.ARROW, "KEMBALI", NamedTextColor.YELLOW));
        h.actions.put(24, () -> later(() -> openList(p)));
        p.openInventory(inv);
    }

    private void openPicker(Player p, Team t) {
        if (!p.hasPermission(PERMISSION)) return;
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 54, Component.text("Tambah ke " + t.name));
        h.inventory = inv;
        int slot = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (slot >= 45) break;
            if (state.getTeamOf(o.getUniqueId()) != null) continue;
            inv.setItem(slot, item(Material.NAME_TAG, o.getName(), NamedTextColor.WHITE, "Klik: masukkan ke tim"));
            h.actions.put(slot, () -> {
                addMember(p, t, o);
                later(() -> openTeamAdmin(p, t));
            });
            slot++;
        }
        if (slot == 0) inv.setItem(22, item(Material.PAPER, "Tidak ada pemain tanpa tim", NamedTextColor.GRAY));
        inv.setItem(49, item(Material.ARROW, "KEMBALI", NamedTextColor.YELLOW));
        h.actions.put(49, () -> later(() -> openTeamAdmin(p, t)));
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------
    // Aksi admin (semua fase 0-2)
    // ------------------------------------------------------------------

    private void addMember(Player admin, Team t, Player target) {
        if (state.teams.get(t.id) != t) return;
        UUID id = target.getUniqueId();
        if (!target.isOnline() || state.getTeamOf(id) != null) {
            admin.sendMessage(Component.text("Pemain itu sudah punya tim atau offline.", NamedTextColor.RED));
            return;
        }
        if (t.members.size() >= TeamCommand.MAX_MEMBERS_ADMIN) {
            admin.sendMessage(Component.text("Tim penuh (maks admin " + TeamCommand.MAX_MEMBERS_ADMIN + ").", NamedTextColor.RED));
            return;
        }
        t.members.add(id);
        state.eliminated.remove(id);
        if (state.spectators.remove(id) && target.getGameMode() == GameMode.SPECTATOR) {
            target.setGameMode(GameMode.SURVIVAL);
        }
        Location spot = worlds.boxSpawn(t);
        if (spot == null) spot = worlds.centerSpawn();
        if (spot != null) target.teleport(spot);
        worlds.refreshBorder(target);
        worlds.syncMode(target);
        state.save();
        plugin.getDebug().log("ADMIN", admin.getName() + " menambah " + target.getName() + " ke " + t.name);
        target.sendMessage(Component.text("Admin memasukkanmu ke tim " + t.name + ".", NamedTextColor.GREEN));
        admin.sendMessage(Component.text(target.getName() + " masuk ke " + t.name + " ("
                + TeamCommand.count(t.members.size()) + ").", NamedTextColor.GREEN));
    }

    private void disband(Player admin, Team t) {
        if (state.teams.get(t.id) != t) return;
        List<UUID> members = new ArrayList<>(t.members);
        state.teams.remove(t.id);
        for (UUID id : members) {
            if (state.phase == Phase.FASE_0) worlds.evict(id);
            Player m = Bukkit.getPlayer(id);
            if (m == null) continue;
            if (state.glowing.remove(id)) m.removePotionEffect(PotionEffectType.GLOWING);
            if (state.phase != Phase.FASE_0 && !state.isEliminated(id)) phases.setSpectator(m);
            m.sendMessage(Component.text("Timmu dibubarkan admin.", NamedTextColor.RED));
        }
        state.save();
        plugin.getDebug().log("ADMIN", admin.getName() + " membubarkan " + t.name + " (" + members.size() + " anggota)");
        Bukkit.broadcast(Component.text("Tim " + t.name + " dibubarkan admin.", NamedTextColor.RED));
        phases.recheckWinner();
    }

    // ------------------------------------------------------------------
    // Event + helper
    // ------------------------------------------------------------------

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        Runnable action = h.actions.get(e.getRawSlot());
        if (action != null && p.hasPermission(PERMISSION)) action.run();
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    private void later(Runnable r) {
        Bukkit.getScheduler().runTask(plugin, r);
    }

    private void confirm(Player p, String key, Runnable action) {
        String k = p.getUniqueId() + ":" + key;
        long now = System.currentTimeMillis();
        Long at = armed.get(k);
        if (at != null && now - at <= CONFIRM_MS) {
            armed.remove(k);
            action.run();
        } else {
            armed.put(k, now);
            p.sendActionBar(Component.text("Klik sekali lagi untuk konfirmasi", NamedTextColor.YELLOW));
        }
    }

    private String nameOf(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) return p.getName();
        String n = Bukkit.getOfflinePlayer(id).getName();
        return n != null ? n : id.toString();
    }

    private ItemStack item(Material m, String name, NamedTextColor color, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) {
            if (!l.isEmpty()) lines.add(Component.text(l, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lines);
        it.setItemMeta(meta);
        return it;
    }
}
