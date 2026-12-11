package com.kazet.civilization;

import com.kazet.civilization.GameStateManager.Phase;
import com.kazet.civilization.GameStateManager.Team;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** /create team <nama> dan /team (info, invite, accept, deny, kick, leave, ready). Mengubah tim hanya di FASE 0. */
public class TeamCommand implements CommandExecutor, TabCompleter {

    /** Batas normal (invite/accept). */
    public static final int MAX_MEMBERS = 4;
    /** Batas kalau admin memaksa menambah anggota lewat /listteam. */
    public static final int MAX_MEMBERS_ADMIN = 6;

    /** Teks jumlah anggota, mis. "3/4" atau "5/4 (+admin)". */
    static String count(int size) {
        return size + "/" + MAX_MEMBERS + (size > MAX_MEMBERS ? " (+admin)" : "");
    }
    private static final int MAX_NAME_LENGTH = 16;
    private static final String NAME_PATTERN = "[\\p{L}\\p{N} _-]+";
    private static final long INVITE_TTL_MS = 60_000L;
    private static final List<String> SUBS = List.of("menu", "info", "invite", "accept", "deny", "kick", "leave", "ready");

    private final CivilizationV2 plugin;
    private final GameStateManager state;
    private final WorldAndBorderManager worlds;
    private final QuestManager quests;
    private final TeamGui gui;
    /** Undangan: pemain yang diundang -> (id tim -> waktu undangan). */
    private final Map<UUID, Map<Integer, Long>> invites = new HashMap<>();

    public TeamCommand(CivilizationV2 plugin, GameStateManager state, WorldAndBorderManager worlds,
                       QuestManager quests) {
        this.plugin = plugin;
        this.state = state;
        this.worlds = worlds;
        this.quests = quests;
        this.gui = new TeamGui(plugin, state, this);
    }

    public TeamGui gui() {
        return gui;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Perintah ini hanya untuk pemain.", NamedTextColor.RED));
            return true;
        }
        if (command.getName().equalsIgnoreCase("create")) {
            if (args.length < 2 || !args[0].equalsIgnoreCase("team")) {
                msg(p, "Pakai: /create team <nama>", NamedTextColor.YELLOW);
            } else {
                create(p, String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim());
            }
            return true;
        }
        String sub = args.length == 0 ? "menu" : args[0].toLowerCase(Locale.ROOT);
        String rest = args.length < 2 ? "" : String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
        switch (sub) {
            case "menu" -> gui.open(p);
            case "info" -> info(p);
            case "invite" -> invite(p, rest);
            case "accept" -> accept(p, rest);
            case "deny" -> deny(p, rest);
            case "kick" -> kick(p, rest);
            case "leave" -> leave(p);
            case "ready" -> ready(p);
            default -> msg(p, "Pakai: /team (menu) atau /team [info|invite|accept|deny|kick|leave|ready]",
                    NamedTextColor.YELLOW);
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------

    private void create(Player p, String name) {
        if (!requireFase0(p)) return;
        if (state.getTeamOf(p.getUniqueId()) != null) {
            msg(p, "Kamu sudah punya tim.", NamedTextColor.RED);
            return;
        }
        if (state.teams.size() >= BoxLayout.capacity()) {
            msg(p, "Slot box habis (maks " + BoxLayout.capacity() + " tim).", NamedTextColor.RED);
            return;
        }
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH || !name.matches(NAME_PATTERN)) {
            msg(p, "Nama tim harus 1-" + MAX_NAME_LENGTH + " karakter (huruf, angka, spasi, _ atau -).",
                    NamedTextColor.RED);
            return;
        }
        if (state.findTeam(name) != null) {
            msg(p, "Nama tim itu sudah dipakai.", NamedTextColor.RED);
            return;
        }
        Team t = state.addTeam(name, p.getUniqueId());
        invites.remove(p.getUniqueId());
        worlds.refreshBorder(p);
        worlds.syncMode(p);
        plugin.getDebug().log("TEAM", "Tim dibuat: " + t.name + " (id " + t.id + ") raja " + p.getName());
        Bukkit.broadcast(Component.text(p.getName() + " membuat tim " + t.name + " dan jadi raja.",
                NamedTextColor.GOLD));
        quests.kingChosen(t);
        startBox(t, 1);
    }

    // ------------------------------------------------------------------
    // /team
    // ------------------------------------------------------------------

    private void info(Player p) {
        Team t = state.getTeamOf(p.getUniqueId());
        if (!state.isActive() || t == null) {
            msg(p, "Kamu belum punya tim di game yang berjalan.", NamedTextColor.RED);
            return;
        }
        List<String> online = new ArrayList<>();
        List<String> offline = new ArrayList<>();
        for (UUID id : t.members) {
            String name = nameOf(id) + (id.equals(t.king) ? " (Raja)" : "");
            if (Bukkit.getPlayer(id) != null) online.add(name);
            else offline.add(name);
        }
        msg(p, t.name + " (" + count(t.members.size()) + ")" + (t.boxReady ? " - box siap" : " - box disiapkan"),
                NamedTextColor.GOLD);
        msg(p, "Online (" + online.size() + "): " + (online.isEmpty() ? "-" : String.join(", ", online)),
                NamedTextColor.GREEN);
        msg(p, "Offline (" + offline.size() + "): " + (offline.isEmpty() ? "-" : String.join(", ", offline)),
                NamedTextColor.GRAY);
    }

    private void invite(Player p, String targetName) {
        Team t = kingTeam(p);
        if (t == null) return;
        if (targetName.isEmpty()) {
            gui.open(p);
            return;
        }
        Player target = findOnline(targetName);
        if (target == null) {
            msg(p, "Pemain itu tidak online.", NamedTextColor.RED);
            return;
        }
        sendInvite(p, t, target);
    }

    /** Kirim undangan (dipakai /team invite dan menu). Tidak ada teks yang harus diklik: aman untuk Bedrock/HP. */
    void sendInvite(Player p, Team t, Player target) {
        if (target.getUniqueId().equals(p.getUniqueId())) {
            msg(p, "Tidak bisa mengundang diri sendiri.", NamedTextColor.RED);
            return;
        }
        if (state.getTeamOf(target.getUniqueId()) != null) {
            msg(p, target.getName() + " sudah punya tim.", NamedTextColor.RED);
            return;
        }
        if (t.members.size() >= MAX_MEMBERS) {
            msg(p, "Tim penuh (maks " + MAX_MEMBERS + " orang).", NamedTextColor.RED);
            return;
        }
        invites.computeIfAbsent(target.getUniqueId(), k -> new HashMap<>()).put(t.id, System.currentTimeMillis());
        plugin.getDebug().log("TEAM", p.getName() + " mengundang " + target.getName() + " ke " + t.name);
        msg(p, "Undangan dikirim ke " + target.getName() + " (60 detik).", NamedTextColor.GREEN);
        msg(target, p.getName() + " mengundangmu ke tim " + t.name + ". Buka menu: /team", NamedTextColor.GOLD);
        target.sendActionBar(Component.text("Undangan tim " + t.name + "! Ketik /team", NamedTextColor.GOLD));
        gui.openIfIdle(target);
    }

    private void accept(Player p, String teamName) {
        if (!requireFase0(p)) return;
        if (state.getTeamOf(p.getUniqueId()) != null) {
            msg(p, "Kamu sudah punya tim.", NamedTextColor.RED);
            return;
        }
        Team t = pickInvite(p, teamName);
        if (t != null) join(p, t);
    }

    /** Terima undangan dari menu: undangan harus masih berlaku. */
    void acceptInvite(Player p, Team t) {
        if (!requireFase0(p)) return;
        if (state.getTeamOf(p.getUniqueId()) != null) {
            msg(p, "Kamu sudah punya tim.", NamedTextColor.RED);
            return;
        }
        if (!validInvites(p.getUniqueId()).contains(t)) {
            msg(p, "Undangan sudah kedaluwarsa.", NamedTextColor.RED);
            return;
        }
        join(p, t);
    }

    private void join(Player p, Team t) {
        if (t.members.size() >= MAX_MEMBERS) {
            msg(p, "Tim " + t.name + " sudah penuh.", NamedTextColor.RED);
            return;
        }
        t.members.add(p.getUniqueId());
        invites.remove(p.getUniqueId());
        state.save();
        plugin.getDebug().log("TEAM", p.getName() + " masuk " + t.name);
        toTeam(t, p.getName() + " bergabung ke tim (" + count(t.members.size()) + ").",
                NamedTextColor.GREEN);
        if (t.boxReady) {
            worlds.sendToBox(p, t);
        } else {
            worlds.refreshBorder(p);
            worlds.syncMode(p);
        }
    }

    private void deny(Player p, String teamName) {
        if (!requireFase0(p)) return;
        Team t = pickInvite(p, teamName);
        if (t != null) declineInvite(p, t);
    }

    void declineInvite(Player p, Team t) {
        Map<Integer, Long> mine = invites.get(p.getUniqueId());
        if (mine != null) mine.remove(t.id);
        msg(p, "Undangan dari " + t.name + " ditolak.", NamedTextColor.YELLOW);
        Player king = t.king == null ? null : Bukkit.getPlayer(t.king);
        if (king != null) msg(king, p.getName() + " menolak undangan tim.", NamedTextColor.YELLOW);
    }

    private void kick(Player p, String targetName) {
        Team t = kingTeam(p);
        if (t == null) return;
        if (targetName.isEmpty()) {
            gui.open(p);
            return;
        }
        UUID target = null;
        for (UUID id : t.members) {
            if (nameOf(id).equalsIgnoreCase(targetName)) target = id;
        }
        if (target == null) {
            msg(p, "Pemain itu bukan anggota timmu.", NamedTextColor.RED);
            return;
        }
        kickMember(p, target);
    }

    void kickMember(Player p, UUID target) {
        Team t = kingTeam(p);
        if (t == null) return;
        if (!t.members.contains(target)) {
            msg(p, "Pemain itu bukan anggota timmu.", NamedTextColor.RED);
            return;
        }
        if (target.equals(t.king)) {
            msg(p, "Raja tidak bisa di-kick.", NamedTextColor.RED);
            return;
        }
        t.members.remove(target);
        state.save();
        String name = nameOf(target);
        plugin.getDebug().log("TEAM", p.getName() + " kick " + name + " dari " + t.name);
        toTeam(t, name + " dikeluarkan dari tim.", NamedTextColor.RED);
        Player kicked = Bukkit.getPlayer(target);
        if (kicked != null) {
            msg(kicked, "Kamu dikeluarkan dari tim " + t.name + ". Semua barangmu hangus, kamu balik ke titik tengah.",
                    NamedTextColor.RED);
        }
        worlds.evict(target);
    }

    void leave(Player p) {
        if (!requireFase0(p)) return;
        Team t = state.getTeamOf(p.getUniqueId());
        if (t == null) {
            msg(p, "Kamu belum punya tim.", NamedTextColor.RED);
            return;
        }
        if (p.getUniqueId().equals(t.king)) {
            msg(p, "Raja tidak bisa keluar. Minta admin untuk membubarkan tim.", NamedTextColor.RED);
            return;
        }
        t.members.remove(p.getUniqueId());
        state.save();
        plugin.getDebug().log("TEAM", p.getName() + " keluar dari " + t.name);
        msg(p, "Kamu keluar dari tim " + t.name + ". Semua barangmu hangus, kamu balik ke titik tengah.",
                NamedTextColor.YELLOW);
        worlds.evict(p.getUniqueId());
        toTeam(t, p.getName() + " keluar dari tim.", NamedTextColor.YELLOW);
    }

    /** Coba lagi menyiapkan box (hanya kalau penyiapan otomatis gagal). */
    void ready(Player p) {
        Team t = kingTeam(p);
        if (t == null) return;
        if (t.boxReady) {
            msg(p, "Box timmu sudah siap.", NamedTextColor.YELLOW);
            return;
        }
        if (t.ready) {
            msg(p, "Box sedang disiapkan, tunggu sebentar.", NamedTextColor.YELLOW);
            return;
        }
        startBox(t, 1);
    }

    /** Pesan slot box, siapkan box, lalu semua anggota online di-tp ke box dan jadi SURVIVAL. Dicoba maks 3x. */
    private void startBox(Team t, int attempt) {
        if (worlds.assignSlot(t) < 0) {
            toTeam(t, "Slot box habis (maks " + BoxLayout.capacity() + " tim).", NamedTextColor.RED);
            return;
        }
        t.ready = true;
        state.save();
        plugin.getDebug().log("TEAM", t.name + " menyiapkan box, slot " + t.slot + " (percobaan " + attempt + ")");
        toTeam(t, "Menyiapkan box timmu, tunggu sebentar...", NamedTextColor.GREEN);
        worlds.prepareBox(t, ok -> {
            if (state.teams.get(t.id) != t) return;
            if (ok) {
                worlds.teleportToBox(t);
                toTeam(t, "Box siap! Kamu dipindah ke box timmu.", NamedTextColor.GREEN);
            } else if (attempt < 3) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (state.teams.get(t.id) == t && !t.boxReady) startBox(t, attempt + 1);
                }, 40L);
            } else {
                t.ready = false;
                t.slot = -1;
                state.save();
                toTeam(t, "Gagal menyiapkan box. Raja, ketik /team ready untuk coba lagi.", NamedTextColor.RED);
            }
        });
    }

    // ------------------------------------------------------------------
    // Helper
    // ------------------------------------------------------------------

    /** Hanya FASE 0 dan hanya pemain di world game. */
    private boolean requireFase0(Player p) {
        if (state.phase != Phase.FASE_0) {
            msg(p, "Tim hanya bisa diatur di FASE 0.", NamedTextColor.RED);
            return false;
        }
        if (!worlds.isGameWorld(p.getWorld())) {
            msg(p, "Kamu harus berada di world game.", NamedTextColor.RED);
            return false;
        }
        return true;
    }

    /** Tim milik raja yang memanggil; null (dengan pesan) kalau bukan raja atau bukan FASE 0. */
    Team kingTeam(Player p) {
        if (!requireFase0(p)) return null;
        Team t = state.getTeamOf(p.getUniqueId());
        if (t == null) {
            msg(p, "Kamu belum punya tim.", NamedTextColor.RED);
            return null;
        }
        if (!p.getUniqueId().equals(t.king)) {
            msg(p, "Hanya raja yang bisa melakukan ini.", NamedTextColor.RED);
            return null;
        }
        return t;
    }

    /** Undangan yang masih berlaku (belum kedaluwarsa, tim masih ada). */
    List<Team> validInvites(UUID id) {
        List<Team> valid = new ArrayList<>();
        Map<Integer, Long> mine = invites.get(id);
        if (mine == null) return valid;
        long now = System.currentTimeMillis();
        mine.values().removeIf(at -> now - at > INVITE_TTL_MS);
        for (Integer tid : new ArrayList<>(mine.keySet())) {
            Team t = state.teams.get(tid);
            if (t == null) mine.remove(tid);
            else valid.add(t);
        }
        return valid;
    }

    /**
     * Cari pemain online dengan nama longgar: abaikan huruf besar/kecil dan awalan "." (nama Bedrock via Floodgate),
     * lalu awalan nama kalau hasilnya tepat satu.
     */
    private Player findOnline(String raw) {
        String q = stripDot(raw).toLowerCase(Locale.ROOT);
        Player prefix = null;
        int prefixCount = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            String n = stripDot(o.getName()).toLowerCase(Locale.ROOT);
            if (n.equals(q)) return o;
            if (n.startsWith(q)) {
                prefix = o;
                prefixCount++;
            }
        }
        return prefixCount == 1 ? prefix : null;
    }

    private static String stripDot(String n) {
        return n.startsWith(".") ? n.substring(1) : n;
    }

    /** Pilih undangan valid (belum kedaluwarsa, tim masih ada) berdasarkan nama; null (dengan pesan) kalau gagal. */
    private Team pickInvite(Player p, String teamName) {
        List<Team> valid = validInvites(p.getUniqueId());
        if (valid.isEmpty()) {
            msg(p, "Kamu tidak punya undangan tim.", NamedTextColor.RED);
            return null;
        }
        if (teamName.isEmpty()) {
            if (valid.size() == 1) return valid.get(0);
            List<String> names = new ArrayList<>();
            for (Team t : valid) names.add(t.name);
            msg(p, "Kamu punya beberapa undangan, sebut nama tim: " + String.join(", ", names), NamedTextColor.YELLOW);
            return null;
        }
        for (Team t : valid) {
            if (t.name.equalsIgnoreCase(teamName)) return t;
        }
        msg(p, "Tidak ada undangan dari tim itu.", NamedTextColor.RED);
        return null;
    }

    private void toTeam(Team t, String text, NamedTextColor color) {
        for (UUID id : t.members) {
            Player m = Bukkit.getPlayer(id);
            if (m != null) msg(m, text, color);
        }
    }

    private void msg(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text(text, color));
    }

    String nameOf(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) return p.getName();
        String n = Bukkit.getOfflinePlayer(id).getName();
        return n != null ? n : id.toString();
    }

    // ------------------------------------------------------------------
    // Tab-complete
    // ------------------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!(sender instanceof Player p)) return out;
        if (command.getName().equalsIgnoreCase("create")) {
            if (args.length == 1 && "team".startsWith(args[0].toLowerCase(Locale.ROOT))) out.add("team");
            return out;
        }
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            for (String s : SUBS) {
                if (s.startsWith(prefix)) out.add(s);
            }
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            String prefix = args[1].toLowerCase(Locale.ROOT);
            Team mine = state.getTeamOf(p.getUniqueId());
            if (sub.equals("invite")) {
                for (Player o : Bukkit.getOnlinePlayers()) {
                    if (state.getTeamOf(o.getUniqueId()) == null && !o.getUniqueId().equals(p.getUniqueId())
                            && o.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(o.getName());
                }
            } else if (sub.equals("kick") && mine != null) {
                for (UUID id : mine.members) {
                    String n = nameOf(id);
                    if (!id.equals(mine.king) && n.toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(n);
                }
            } else if (sub.equals("accept") || sub.equals("deny")) {
                Map<Integer, Long> inv = invites.get(p.getUniqueId());
                if (inv != null) {
                    for (Integer id : inv.keySet()) {
                        Team t = state.teams.get(id);
                        if (t != null && t.name.toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(t.name);
                    }
                }
            }
        }
        return out;
    }
}
