package com.kazet.civilization;

import com.kazet.civilization.GameStateManager.Phase;
import com.kazet.civilization.GameStateManager.Team;
import com.kazet.civilization.GameStateManager.TeamQuest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 5 quest per tim (Raja = pembuat tim, Besi, Diamond, Mob, Enchant). Semua tim harus menyelesaikan 5 quest
 * sebelum FASE 1 boleh dimulai. Progress tiap tim bersifat privat (tim lain tidak bisa melihat detail).
 */
public class QuestManager implements Listener, CommandExecutor {

    private static final long CHECK_TICKS = 40L;

    private final CivilizationV2 plugin;
    private final GameStateManager state;
    private final WorldAndBorderManager worlds;

    private static class QuestHolder implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    public QuestManager(CivilizationV2 plugin, GameStateManager state, WorldAndBorderManager worlds) {
        this.plugin = plugin;
        this.state = state;
        this.worlds = worlds;
    }

    public void startChecker() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, CHECK_TICKS, CHECK_TICKS);
    }

    // ------------------------------------------------------------------
    // Gerbang FASE 1
    // ------------------------------------------------------------------

    public int teamsDone() {
        int n = 0;
        for (Team t : state.teams.values()) {
            if (t.allDone()) n++;
        }
        return n;
    }

    /** @return null jika ada tim dan semuanya selesai, selain itu pesan penolakan. */
    public String gateMessage() {
        if (state.teams.isEmpty()) return "FASE 1 terkunci: belum ada tim.";
        StringBuilder sb = new StringBuilder();
        for (Team t : state.teams.values()) {
            if (!t.boxReady) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(t.name);
            }
        }
        if (sb.length() > 0) return "FASE 1 terkunci, tim belum SIAP (box belum jadi): " + sb;
        for (Team t : state.teams.values()) {
            if (!t.allDone()) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(t.name).append(" ").append(t.doneCount()).append("/").append(TeamQuest.TOTAL);
            }
        }
        return sb.length() == 0 ? null : "FASE 1 terkunci, quest belum selesai: " + sb;
    }

    // ------------------------------------------------------------------
    // Pengecekan berkala: hadiah/glow raja, quest barang
    // ------------------------------------------------------------------

    private void tick() {
        if (!state.isActive()) return;
        for (Team t : state.teams.values()) {
            if (t.members.isEmpty()) continue;
            if (t.king != null) kingUpkeep(t);
            if (state.phase != Phase.FASE_0) continue;
            if (!t.quest.iron && count(t, Material.IRON_INGOT) >= TeamQuest.IRON_TARGET) {
                t.quest.iron = true;
                complete(t, "Besi");
            }
            if (!t.quest.diamond && count(t, Material.DIAMOND_PICKAXE) >= 1 && count(t, Material.DIAMOND_SWORD) >= 1) {
                t.quest.diamond = true;
                complete(t, "Diamond");
            }
        }
    }

    /**
     * Raja: dapat 1 nether star (sekali) dan efek Glowing terus-menerus. Glowing dipasang ulang
     * kalau hilang (mati/respawn, susu, dll) selama raja belum tereliminasi.
     */
    private void kingUpkeep(Team t) {
        Player k = Bukkit.getPlayer(t.king);
        if (k == null) return;
        if (!t.kingRewarded) {
            t.kingRewarded = true;
            Map<Integer, ItemStack> left = k.getInventory().addItem(new ItemStack(Material.NETHER_STAR));
            for (ItemStack it : left.values()) k.getWorld().dropItem(k.getLocation(), it);
            state.save();
            plugin.getDebug().log("QUEST", "Raja " + k.getName() + " dapat nether star");
        }
        deliverRewards(t, k);
        if (state.isEliminated(t.king)) {
            if (state.glowing.remove(t.king)) k.removePotionEffect(PotionEffectType.GLOWING);
            return;
        }
        applyGlow(k);
    }

    /** Hadiah quest hanya untuk raja: dibagikan saat raja online (yang tertunda disimpan), tim diberi tahu. */
    private void deliverRewards(Team t, Player k) {
        if (t.rewardPending.isEmpty()) return;
        for (String quest : new ArrayList<>(t.rewardPending)) {
            t.rewardPending.remove(quest);
            for (ItemStack it : rewardItems(quest)) {
                Map<Integer, ItemStack> left = k.getInventory().addItem(it);
                for (ItemStack rest : left.values()) k.getWorld().dropItem(k.getLocation(), rest);
            }
            toTeam(t, "Hadiah quest " + quest + " untuk Raja " + k.getName() + ": " + rewardText(quest),
                    NamedTextColor.GOLD);
            plugin.getDebug().log("QUEST", t.name + ": raja " + k.getName() + " dapat hadiah " + quest);
        }
        state.save();
    }

    private static List<ItemStack> rewardItems(String quest) {
        List<ItemStack> r = new ArrayList<>();
        switch (quest) {
            case "Besi" -> {
                r.add(new ItemStack(Material.GOLDEN_CARROT, 16));
                r.add(new ItemStack(Material.SHIELD));
                r.add(new ItemStack(Material.IRON_SWORD));
                r.add(new ItemStack(Material.IRON_PICKAXE));
            }
            case "Diamond" -> {
                r.add(new ItemStack(Material.GOLDEN_APPLE, 12));
                r.add(new ItemStack(Material.ENDER_PEARL, 4));
            }
            case "Mob" -> {
                r.add(new ItemStack(Material.DIAMOND_SWORD));
                r.add(new ItemStack(Material.DIAMOND_CHESTPLATE));
            }
            case "Enchant" -> {
                r.add(book(Enchantment.PROTECTION));
                r.add(book(Enchantment.SHARPNESS));
            }
            default -> { }
        }
        return r;
    }

    private static ItemStack book(Enchantment e) {
        ItemStack it = new ItemStack(Material.ENCHANTED_BOOK);
        EnchantmentStorageMeta meta = (EnchantmentStorageMeta) it.getItemMeta();
        meta.addStoredEnchant(e, 3, true);
        it.setItemMeta(meta);
        return it;
    }

    private static String rewardText(String quest) {
        return switch (quest) {
            case "Besi" -> "16 golden carrot, 1 shield, 1 iron sword, 1 iron pickaxe";
            case "Diamond" -> "12 golden apple, 4 ender pearl";
            case "Mob" -> "1 diamond sword, 1 diamond chestplate";
            case "Enchant" -> "1 book Protection III, 1 book Sharpness III";
            default -> "-";
        };
    }

    private void applyGlow(Player k) {
        if (k.hasPotionEffect(PotionEffectType.GLOWING)) return;
        k.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, PotionEffect.INFINITE_DURATION, 0, false, false));
        if (state.glowing.add(k.getUniqueId())) state.save();
    }

    /** Respawn: efek hilang saat mati, pasang lagi langsung (tick berikutnya) tanpa menunggu pengecekan berkala. */
    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        if (!state.isActive()) return;
        Player p = e.getPlayer();
        Team t = state.getTeamOf(p.getUniqueId());
        if (t == null || !p.getUniqueId().equals(t.king)) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && state.isActive() && !state.isEliminated(p.getUniqueId())) applyGlow(p);
        }, 2L);
    }

    private int count(Team t, Material m) {
        int n = 0;
        for (UUID id : t.members) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            for (ItemStack it : p.getInventory().getContents()) {
                if (it != null && it.getType() == m) n += it.getAmount();
            }
        }
        return n;
    }

    /** Quest Raja: dipanggil saat tim dibuat (pembuat = raja). */
    public void kingChosen(Team t) {
        complete(t, "Raja");
    }

    private void complete(Team t, String quest) {
        if (!"Raja".equals(quest)) t.rewardPending.add(quest);
        state.save();
        plugin.getDebug().log("QUEST", t.name + " selesai: " + quest + " (" + t.doneCount() + "/" + TeamQuest.TOTAL + ")");
        toTeam(t, "Quest selesai: " + quest + " (" + t.doneCount() + "/" + TeamQuest.TOTAL + ")", NamedTextColor.GREEN);
        // Info quest PRIVAT: tim lain tidak diberi tahu apa pun. Admin (bukan anggota tim itu) tetap dapat info.
        toAdmins(t, "[ADMIN] " + t.name + " menyelesaikan quest " + quest + " ("
                + t.doneCount() + "/" + TeamQuest.TOTAL + ")", NamedTextColor.GOLD);
        if (t.allDone()) {
            toTeam(t, "Timmu menyelesaikan SEMUA quest!", NamedTextColor.GREEN);
            toAdmins(t, "[ADMIN] " + t.name + " menyelesaikan SEMUA quest!", NamedTextColor.GREEN);
            if (teamsDone() == state.teams.size()) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("civilization.admin")) {
                        p.sendMessage(Component.text("[ADMIN] Semua tim selesai quest. FASE 1 bisa dimulai.",
                                NamedTextColor.GREEN));
                    }
                }
            }
        }
    }

    /** Kirim ke admin online yang bukan anggota tim t (anggota tim sudah dapat lewat toTeam). */
    private void toAdmins(Team t, String text, NamedTextColor color) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.hasPermission("civilization.admin")) continue;
            if (t.members.contains(p.getUniqueId())) continue;
            p.sendMessage(Component.text(text, color));
        }
    }

    // ------------------------------------------------------------------
    // Quest Mob dan Enchant
    // ------------------------------------------------------------------

    @EventHandler
    public void onMobKill(EntityDeathEvent e) {
        if (state.phase != Phase.FASE_0 || !(e.getEntity() instanceof Monster)) return;
        Player killer = e.getEntity().getKiller();
        if (killer == null || !worlds.isGameWorld(killer.getWorld())) return;
        Team t = state.getTeamOf(killer.getUniqueId());
        if (t == null || t.quest.mobDone()) return;
        t.quest.mobKills++;
        if (t.quest.mobDone()) complete(t, "Mob");
    }

    @EventHandler
    public void onEnchant(EnchantItemEvent e) {
        if (state.phase != Phase.FASE_0) return;
        Team t = state.getTeamOf(e.getEnchanter().getUniqueId());
        if (t == null || t.quest.enchant) return;
        t.quest.enchant = true;
        complete(t, "Enchant");
    }

    // ------------------------------------------------------------------
    // Command /quest
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Perintah ini hanya untuk pemain.", NamedTextColor.RED));
            return true;
        }
        openGui(p);
        return true;
    }

    // ------------------------------------------------------------------
    // GUI /quest (hanya progress tim sendiri)
    // ------------------------------------------------------------------

    private void openGui(Player p) {
        Team t = state.getTeamOf(p.getUniqueId());
        if (!state.isActive() || t == null) {
            msg(p, "Kamu belum punya tim di game yang berjalan.", NamedTextColor.RED);
            return;
        }
        TeamQuest q = t.quest;
        QuestHolder h = new QuestHolder();
        Inventory inv = Bukkit.createInventory(h, 27, Component.text("Quest " + t.name));
        h.inventory = inv;
        inv.setItem(10, quest(t.king != null, "Raja", t.king != null ? "Raja: " + nameOf(t.king)
                : "Belum ada raja", "Pembuat tim otomatis jadi raja."));
        inv.setItem(11, quest(q.iron, "Besi", "Tim punya " + Math.min(count(t, Material.IRON_INGOT), 9999)
                + "/" + TeamQuest.IRON_TARGET + " iron ingot", "Gabungan semua anggota, tidak diambil."));
        inv.setItem(12, quest(q.diamond, "Diamond", "Punya diamond pickaxe + diamond sword",
                "Gabungan semua anggota, tidak diambil."));
        inv.setItem(13, quest(q.mobDone(), "Mob", "Bunuh monster: " + q.mobKills + "/" + TeamQuest.MOB_TARGET,
                "Dihitung per tim."));
        inv.setItem(14, quest(q.enchant, "Enchant", "Enchant 1 item di enchanting table", "Oleh anggota mana pun."));
        inv.setItem(22, info("Progres timmu: " + t.doneCount() + "/" + TeamQuest.TOTAL,
                "Tim yang selesai semua: " + teamsDone() + "/" + state.teams.size(),
                "FASE 1 terkunci sampai semua tim selesai."));
        p.openInventory(inv);
    }

    private ItemStack quest(boolean done, String name, String... lore) {
        return item(done ? Material.LIME_DYE : Material.RED_DYE, (done ? "[SELESAI] " : "[BELUM] ") + name,
                done ? NamedTextColor.GREEN : NamedTextColor.RED, lore);
    }

    private ItemStack info(String name, String... lore) {
        return item(Material.CLOCK, name, NamedTextColor.AQUA, lore);
    }

    private ItemStack item(Material m, String name, NamedTextColor color, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) {
            lines.add(Component.text(l, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lines);
        it.setItemMeta(meta);
        return it;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getInventory().getHolder() instanceof QuestHolder) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof QuestHolder) e.setCancelled(true);
    }

    // ------------------------------------------------------------------

    private void toTeam(Team t, String text, NamedTextColor color) {
        for (UUID id : t.members) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.sendMessage(Component.text(text, color));
        }
    }

    private void msg(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text(text, color));
    }

    private String nameOf(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) return p.getName();
        String n = Bukkit.getOfflinePlayer(id).getName();
        return n != null ? n : id.toString();
    }
}
