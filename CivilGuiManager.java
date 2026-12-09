package com.kazet.civilization;

import com.kazet.civilization.GameStateManager.Phase;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class CivilGuiManager implements Listener {

    private static final String PERMISSION = "civilization.admin";
    private static final int LOBBY_START = 13;
    private static final int PANEL_FASE1 = 10;
    private static final int PANEL_FASE2 = 12;
    private static final int PANEL_INFO = 14;
    private static final int PANEL_RESET = 16;
    private static final long RESET_CONFIRM_MS = 5000L;

    private enum Type { LOBBY, PANEL }

    private static class GuiHolder implements InventoryHolder {
        final Type type;
        Inventory inventory;

        GuiHolder(Type type) {
            this.type = type;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final CivilizationV2 plugin;
    private final GameStateManager state;
    private final WorldAndBorderManager worlds;
    private final PhaseListener phases;
    private final QuestManager quests;
    private final Map<UUID, Long> resetArmed = new HashMap<>();

    public CivilGuiManager(CivilizationV2 plugin, GameStateManager state, WorldAndBorderManager worlds,
                           PhaseListener phases, QuestManager quests) {
        this.plugin = plugin;
        this.state = state;
        this.worlds = worlds;
        this.phases = phases;
        this.quests = quests;
    }

    /** Hanya ADA 1 game: semua admin yang membuka /civil saat game aktif mendapat panel yang sama. */
    public void open(Player p) {
        if (state.isActive()) {
            openPanel(p);
        } else if (state.phase == Phase.IDLE) {
            if (worlds.isGenerating()) {
                msg(p, "World game sedang dibuat, tunggu sebentar.");
            } else {
                openLobby(p);
            }
        } else {
            msg(p, "Game sudah selesai, world dihapus otomatis. Atau pakai /civil reset.");
        }
    }

    public void openLobby(Player p) {
        GuiHolder h = new GuiHolder(Type.LOBBY);
        Inventory inv = Bukkit.createInventory(h, 27, Component.text("CivilizationV2"));
        h.inventory = inv;
        inv.setItem(LOBBY_START, item(Material.EMERALD_BLOCK, "START", NamedTextColor.GREEN,
                "Semua pemain online dikumpulkan di titik tengah",
                "Pemain online: " + Bukkit.getOnlinePlayers().size()));
        p.openInventory(inv);
    }

    /** Panel game (satu untuk semua admin): ganti fase, reset. */
    public void openPanel(Player p) {
        if (!state.isActive()) {
            msg(p, "Tidak ada game aktif.");
            return;
        }
        GuiHolder h = new GuiHolder(Type.PANEL);
        Inventory inv = Bukkit.createInventory(h, 27, Component.text("Panel Game"));
        h.inventory = inv;
        inv.setItem(PANEL_FASE1, item(Material.NETHERRACK, "FASE 1", NamedTextColor.GOLD,
                state.phase == Phase.FASE_0 ? "Quest selesai: " + quests.teamsDone() + "/" + state.teams.size() + " tim"
                        : "Hanya dari FASE 0",
                state.phase == Phase.FASE_0 ? "Pemain tanpa tim (jadi spectator): " + unteamedOnline() : ""));
        inv.setItem(PANEL_FASE2, item(Material.DIAMOND_SWORD, "FASE 2", NamedTextColor.GOLD,
                state.phase == Phase.FASE_1 ? "Klik: mulai FASE 2" : "Hanya dari FASE 1"));
        inv.setItem(PANEL_INFO, item(Material.CLOCK, "Fase: " + state.phase.name(), NamedTextColor.AQUA,
                "Jumlah tim: " + state.teams.size()));
        inv.setItem(PANEL_RESET, item(Material.BARRIER, "RESET", NamedTextColor.RED,
                "Klik 2x (dalam 5 detik)", "Hapus world dan state"));
        p.openInventory(inv);
    }

    /** Pemain online di world game yang belum punya tim (akan jadi SPECTATOR saat FASE 1). */
    private int unteamedOnline() {
        int n = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (worlds.isGameWorld(o.getWorld()) && state.getTeamOf(o.getUniqueId()) == null) n++;
        }
        return n;
    }

    public void start(CommandSender host) {
        if (state.phase != Phase.IDLE || worlds.isGenerating()) {
            msg(host, "Game sudah berjalan atau world sedang dibuat.");
            return;
        }
        plugin.getDebug().log("ADMIN", who(host) + " START (mencari world)");
        Bukkit.broadcast(Component.text("Membuat world...", NamedTextColor.YELLOW));
        worlds.generate(ok -> {
            if (!ok) {
                Bukkit.broadcast(Component.text("Gagal membuat world yang layak. Coba START lagi.",
                        NamedTextColor.RED));
                return;
            }
            begin();
        });
    }

    /** Semua pemain online dikumpulkan di titik tengah; pemain offline dipindah saat login (PhaseListener). */
    private void begin() {
        state.eliminated.clear();
        state.lastLoc.clear();
        state.winner = null;
        state.teams.clear();
        state.nextTeamId = 1;
        Location spot = worlds.centerSpawn();
        for (Player p : Bukkit.getOnlinePlayers()) {
            state.spectators.remove(p.getUniqueId());
            state.adventure.remove(p.getUniqueId());
            if (p.getGameMode() == GameMode.SPECTATOR) p.setGameMode(GameMode.SURVIVAL);
            if (spot != null) p.teleport(spot);
        }
        phases.setPhase(Phase.FASE_0);
        for (Player p : Bukkit.getOnlinePlayers()) worlds.syncMode(p);
    }

    public void toFase1(CommandSender s) {
        if (state.phase != Phase.FASE_0) {
            msg(s, "FASE 1 hanya bisa dimulai dari FASE 0.");
            return;
        }
        String locked = quests.gateMessage();
        if (locked != null) {
            plugin.getDebug().log("ADMIN", who(s) + " FASE 1 ditolak: " + locked);
            msg(s, locked);
            return;
        }
        plugin.getDebug().log("ADMIN", who(s) + " -> FASE 1");
        phases.setPhase(Phase.FASE_1);
    }

    public void toFase2(CommandSender s) {
        if (state.phase != Phase.FASE_1) {
            msg(s, "FASE 2 hanya bisa dimulai dari FASE 1.");
            return;
        }
        plugin.getDebug().log("ADMIN", who(s) + " -> FASE 2");
        phases.setPhase(Phase.FASE_2);
    }

    public void reset(CommandSender s) {
        phases.cleanupGame();
        resetArmed.clear();
        plugin.getDebug().log("ADMIN", who(s) + " RESET");
        Bukkit.broadcast(Component.text("Game direset.", NamedTextColor.YELLOW));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof GuiHolder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission(PERMISSION)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        int slot = e.getRawSlot();
        switch (h.type) {
            case LOBBY -> clickLobby(p, slot);
            case PANEL -> clickPanel(p, slot);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof GuiHolder) e.setCancelled(true);
    }

    private void clickLobby(Player p, int slot) {
        if (slot == LOBBY_START) {
            p.closeInventory();
            start(p);
        }
    }

    private void clickPanel(Player p, int slot) {
        if (!state.isActive()) {
            p.closeInventory();
            msg(p, "Game sudah tidak aktif.");
            return;
        }
        if (slot == PANEL_FASE1) {
            toFase1(p);
            if (state.isActive()) openPanel(p);
        } else if (slot == PANEL_FASE2) {
            toFase2(p);
            if (state.isActive()) openPanel(p);
        } else if (slot == PANEL_RESET) {
            long now = System.currentTimeMillis();
            Long armed = resetArmed.get(p.getUniqueId());
            if (armed != null && now - armed <= RESET_CONFIRM_MS) {
                resetArmed.remove(p.getUniqueId());
                p.closeInventory();
                reset(p);
            } else {
                resetArmed.put(p.getUniqueId(), now);
                msg(p, "Klik RESET sekali lagi dalam 5 detik untuk menghapus game.");
            }
        }
    }

    private ItemStack item(Material m, String name, NamedTextColor color, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(plain(name, color));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) lines.add(plain(l, NamedTextColor.GRAY));
        meta.lore(lines);
        it.setItemMeta(meta);
        return it;
    }

    private Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static String who(CommandSender s) {
        return s instanceof Player pl ? pl.getName() : "console";
    }

    private void msg(CommandSender s, String text) {
        s.sendMessage(Component.text(text, NamedTextColor.YELLOW));
    }
}
