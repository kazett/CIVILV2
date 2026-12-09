package com.kazet.civilization;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;

public class AdvancementLog implements Listener {

    private final CivilizationV2 plugin;
    private final GameStateManager state;

    public AdvancementLog(CivilizationV2 plugin, GameStateManager state) {
        this.plugin = plugin;
        this.state = state;
    }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent e) {
        if (!state.isActive()) return;
        e.message(null);
        String key = e.getAdvancement().getKey().getKey();
        if (key.startsWith("recipes/")) return;
        plugin.getDebug().log("ADV", e.getPlayer().getName() + ": " + key);
    }
}
