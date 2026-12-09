package com.kazet.civilization;

import com.kazet.civilization.GameStateManager.Team;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Prefix nama tim, mis. [MONARCH] kazetinmyhead, di chat dan tab list (hanya pemain yang punya tim). */
public class TeamPrefix implements Listener {

    private static final long REFRESH_TICKS = 40L;
    private static final NamedTextColor[] COLORS = {
            NamedTextColor.GOLD, NamedTextColor.AQUA, NamedTextColor.GREEN, NamedTextColor.RED,
            NamedTextColor.LIGHT_PURPLE, NamedTextColor.YELLOW, NamedTextColor.BLUE, NamedTextColor.DARK_GREEN,
            NamedTextColor.DARK_AQUA, NamedTextColor.DARK_RED, NamedTextColor.DARK_PURPLE, NamedTextColor.WHITE,
            NamedTextColor.GRAY, NamedTextColor.DARK_GRAY, NamedTextColor.DARK_BLUE, NamedTextColor.GOLD
    };

    private final CivilizationV2 plugin;
    private final GameStateManager state;
    /** Prefix yang terakhir dipasang di tab per pemain (supaya tidak set ulang tiap siklus). */
    private final Map<UUID, String> applied = new HashMap<>();

    public TeamPrefix(CivilizationV2 plugin, GameStateManager state) {
        this.plugin = plugin;
        this.state = state;
    }

    public void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::refreshAll, 20L, REFRESH_TICKS);
    }

    private static Component prefixOf(Team t) {
        NamedTextColor c = COLORS[Math.floorMod(t.id - 1, COLORS.length)];
        return Component.text("[" + t.name.toUpperCase() + "] ", c);
    }

    private Component prefixFor(Player p) {
        Team t = state.getTeamOf(p.getUniqueId());
        return t == null ? null : prefixOf(t);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        Component prefix = prefixFor(e.getPlayer());
        if (prefix == null) return;
        e.renderer(ChatRenderer.viewerUnaware((source, name, message) ->
                prefix.append(name).append(Component.text(": ")).append(message)));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) refresh(p);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        applied.remove(e.getPlayer().getUniqueId());
    }

    private void refreshAll() {
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    /** Pasang/hapus prefix di tab sesuai tim pemain sekarang (tim berubah, game reset, dll ikut otomatis). */
    private void refresh(Player p) {
        Component prefix = prefixFor(p);
        String key = prefix == null ? "" : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                .plainText().serialize(prefix) + "|" + prefix.color();
        if (key.equals(applied.getOrDefault(p.getUniqueId(), ""))) return;
        if (prefix == null) {
            p.playerListName(null);
            applied.remove(p.getUniqueId());
        } else {
            p.playerListName(prefix.append(Component.text(p.getName())));
            applied.put(p.getUniqueId(), key);
        }
    }
}
