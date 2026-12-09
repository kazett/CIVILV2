package com.kazet.civilization;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

public class LocalChat implements Listener {

    private static final double RANGE = 30.0;

    private final GameStateManager state;
    private final WorldAndBorderManager worlds;

    public LocalChat(GameStateManager state, WorldAndBorderManager worlds) {
        this.state = state;
        this.worlds = worlds;
    }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        if (!state.isActive()) return;
        Player sender = e.getPlayer();
        World w = sender.getWorld();
        if (!worlds.isGameWorld(w)) return;
        Location from = sender.getLocation();
        e.viewers().removeIf(a -> a instanceof Player p
                && (!p.getWorld().equals(w) || p.getLocation().distance(from) > RANGE));
    }
}
