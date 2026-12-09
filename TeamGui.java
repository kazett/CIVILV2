package com.kazet.civilization;

import com.kazet.civilization.GameStateManager.Phase;
import com.kazet.civilization.GameStateManager.Team;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Menu tim lewat inventory (chest GUI): bisa dipakai Bedrock/HP tanpa klik teks chat dan tanpa tab-complete.
 * Hanya mengandalkan klik kiri biasa pada slot (tidak butuh shift/klik kanan). Aksi berbahaya = klik 2x.
 */
public class TeamGui implements Listener {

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
    private final TeamCommand cmd;
    private final Map<String, Long> armed = new HashMap<>();

    public TeamGui(CivilizationV2 plugin, GameStateManager state, TeamCommand cmd) {
        this.plugin = plugin;
        this.state = state;
        this.cmd = cmd;
    }

    /** Menu sesuai keadaan pemain: belum punya tim (buat tim + undangan) atau menu tim. */
    public void open(Player p) {
        if (!state.isActive()) {
            p.sendMessage(Component.text("Belum ada game yang berjalan.", NamedTextColor.RED));
            return;
        }
        Team t = state.getTeamOf(p.getUniqueId());
        if (t == null) openNoTeam(p);
        else openTeam(p, t);
    }

    /** Dipanggil saat pemain diundang: buka menu undangan kalau dia sedang tidak membuka inventory lain. */
    public void openIfIdle(Player p) {
        if (p.getOpenInventory().getType() == InventoryType.CRAFTING) open(p);
    }

    // ------------------------------------------------------------------
    // Belum punya tim
    // ------------------------------------------------------------------

    private void openNoTeam(Player p) {
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 27, Component.text("Tim"));
        h.inventory = inv;
        inv.setItem(4, item(Material.BOOK, "BUAT TIM", NamedTextColor.GOLD,
                "Ketik: /create team <nama>", "Pembuat tim = raja", "Box tim langsung dibuat"));
        List<Team> invites = cmd.validInvites(p.getUniqueId());
        if (state.phase != Phase.FASE_0) {
            inv.setItem(13, item(Material.PAPER, "Tim hanya bisa diatur di FASE 0", NamedTextColor.RED));
        } else if (invites.isEmpty()) {
            inv.setItem(13, item(Material.PAPER, "Belum ada undangan", NamedTextColor.GRAY,
                    "Minta raja tim mengundangmu", "Menu ini terbuka sendiri saat ada undangan"));
        } else {
            for (int i = 0; i < Math.min(5, invites.size()); i++) {
                Team t = invites.get(i);
                inv.setItem(10 + i, item(Material.LIME_CONCRETE, "TERIMA: " + t.name, NamedTextColor.GREEN,
                        "Anggota: " + TeamCommand.count(t.members.size())));
                h.actions.put(10 + i, () -> {
                    cmd.acceptInvite(p, t);
                    later(() -> open(p));
                });
                inv.setItem(19 + i, item(Material.RED_CONCRETE, "TOLAK: " + t.name, NamedTextColor.RED));
                h.actions.put(19 + i, () -> {
                    cmd.declineInvite(p, t);
                    later(() -> open(p));
                });
            }
        }
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------
    // Menu tim
    // ------------------------------------------------------------------

    private void openTeam(Player p, Team t) {
        boolean isKing = p.getUniqueId().equals(t.king);
        boolean editable = state.phase == Phase.FASE_0;
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 27, Component.text(t.name));
        h.inventory = inv;
        inv.setItem(4, item(Material.CLOCK, t.name + " (" + TeamCommand.count(t.members.size()) + ")",
                NamedTextColor.AQUA, t.boxReady ? "Box: siap" : "Box: sedang disiapkan"));
        int slot = MEMBER_FIRST_SLOT;
        for (UUID id : new ArrayList<>(t.members)) {
            boolean online = Bukkit.getPlayer(id) != null;
            boolean king = id.equals(t.king);
            String name = cmd.nameOf(id) + (king ? " (Raja)" : "");
            Material m = king ? Material.GOLDEN_HELMET : online ? Material.LIME_DYE : Material.GRAY_DYE;
            boolean kickable = isKing && editable && !king;
            inv.setItem(slot, item(m, name, king ? NamedTextColor.GOLD : NamedTextColor.WHITE,
                    online ? "Online" : "Offline", kickable ? "Klik 2x: keluarkan dari tim" : "",
                    kickable ? "Barang anggota hangus, balik ke titik tengah" : ""));
            if (kickable) {
                h.actions.put(slot, () -> {
                    confirm(p, "kick:" + id, () -> {
                        cmd.kickMember(p, id);
                        later(() -> open(p));
                    });
                });
            }
            slot++;
        }
        if (isKing && editable && t.members.size() < TeamCommand.MAX_MEMBERS) {
            inv.setItem(20, item(Material.NAME_TAG, "UNDANG PEMAIN", NamedTextColor.GREEN,
                    "Pilih dari daftar pemain online"));
            h.actions.put(20, () -> later(() -> openInvitePicker(p)));
        }
        if (isKing && editable && !t.boxReady && !t.ready) {
            inv.setItem(22, item(Material.EMERALD_BLOCK, "SIAPKAN BOX", NamedTextColor.GREEN,
                    "Klik: coba siapkan box lagi"));
            h.actions.put(22, () -> {
                p.closeInventory();
                cmd.ready(p);
            });
        }
        if (!isKing && editable) {
            inv.setItem(24, item(Material.BARRIER, "KELUAR TIM", NamedTextColor.RED, "Klik 2x untuk keluar",
                    "Semua barangmu hangus, balik ke titik tengah"));
            h.actions.put(24, () -> confirm(p, "leave", () -> {
                p.closeInventory();
                cmd.leave(p);
            }));
        }
        p.openInventory(inv);
    }

    /** Raja memilih pemain tanpa tim dari daftar (tanpa mengetik nama, aman untuk nama Bedrock berawalan titik). */
    private void openInvitePicker(Player p) {
        Team t = cmd.kingTeam(p);
        if (t == null) return;
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 54, Component.text("Undang pemain"));
        h.inventory = inv;
        int slot = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (slot >= 45) break;
            if (o.getUniqueId().equals(p.getUniqueId()) || state.getTeamOf(o.getUniqueId()) != null) continue;
            inv.setItem(slot, item(Material.NAME_TAG, o.getName(), NamedTextColor.WHITE, "Klik: kirim undangan"));
            h.actions.put(slot, () -> {
                if (o.isOnline()) cmd.sendInvite(p, t, o);
                later(() -> open(p));
            });
            slot++;
        }
        if (slot == 0) {
            inv.setItem(22, item(Material.PAPER, "Tidak ada pemain tanpa tim", NamedTextColor.GRAY));
        }
        inv.setItem(49, item(Material.ARROW, "KEMBALI", NamedTextColor.YELLOW));
        h.actions.put(49, () -> later(() -> open(p)));
        p.openInventory(inv);
    }

    // ------------------------------------------------------------------
    // Event + helper
    // ------------------------------------------------------------------

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        Runnable action = h.actions.get(e.getRawSlot());
        if (action != null) action.run();
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    /** Buka inventory baru di tick berikutnya (membuka di tengah event klik bikin glitch di sebagian client). */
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
