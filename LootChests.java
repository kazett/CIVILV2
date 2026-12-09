package com.kazet.civilization;

import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public final class LootChests {

    private static final int CHEST_COUNT = 50;
    private static final int MAX_TRIES = 300;
    private static final int MAX_DRAWS = 50;
    private static final long INTERVAL_TICKS = 10L;
    /** Jarak bebas chest dari titik tengah dan dari setiap box tim. */
    private static final double BOX_CLEAR = 100.0;
    private static final double MIN_CHEST_DISTANCE = 30.0;
    private static final int EDGE_MARGIN = 10;
    private static final int MAX_ITEMS = 3;
    private static final int MAX_STACK = 2;
    private static final int CHEST_SLOTS = 27;
    private static final Set<Material> UNSAFE_GROUND = Set.of(Material.MAGMA_BLOCK, Material.CACTUS);

    private record Loot(Material material, int weight) { }

    private static final List<Loot> TABLE = List.of(
            new Loot(Material.IRON_INGOT, 22),
            new Loot(Material.GOLD_INGOT, 18),
            new Loot(Material.GOLDEN_CARROT, 16),
            new Loot(Material.WIND_CHARGE, 12),
            new Loot(Material.DIAMOND, 8),
            new Loot(Material.ENDER_PEARL, 7),
            new Loot(Material.GOLDEN_APPLE, 6),
            new Loot(Material.DIAMOND_SWORD, 3),
            new Loot(Material.DIAMOND_HELMET, 1),
            new Loot(Material.DIAMOND_CHESTPLATE, 1),
            new Loot(Material.DIAMOND_LEGGINGS, 1),
            new Loot(Material.DIAMOND_BOOTS, 1));

    private LootChests() { }

    public static void place(CivilizationV2 plugin, World w) {
        new BukkitRunnable() {
            private final List<int[]> placed = new ArrayList<>();
            private int tries;

            @Override
            public void run() {
                if (Bukkit.getWorld(w.getName()) != w) {
                    cancel();
                    return;
                }
                if (tries >= MAX_TRIES || placed.size() >= CHEST_COUNT) {
                    plugin.getDebug().log("WORLD", "Chest loot dibuat: " + placed.size() + "/" + CHEST_COUNT);
                    cancel();
                    return;
                }
                try {
                    step();
                } catch (RuntimeException ex) {
                    plugin.getDebug().error("Gagal membuat chest loot", ex);
                    cancel();
                }
            }

            private void step() {
                ThreadLocalRandom r = ThreadLocalRandom.current();
                int limit = (int) (WorldAndBorderManager.GLOBAL_SIZE / 2.0) - EDGE_MARGIN;
                for (int i = 0; i < MAX_DRAWS; i++) {
                    int x = r.nextInt(-limit, limit + 1);
                    int z = r.nextInt(-limit, limit + 1);
                    if (BoxLayout.near(x, z, BOX_CLEAR) || !farFromChests(placed, x, z)) continue;
                    tries++;
                    if (put(w, x, z, r)) placed.add(new int[] {x, z});
                    return;
                }
                tries++;
            }
        }.runTaskTimer(plugin, INTERVAL_TICKS, INTERVAL_TICKS);
    }

    private static boolean farFromChests(List<int[]> placed, int x, int z) {
        for (int[] c : placed) {
            if (Math.hypot(c[0] - x, c[1] - z) < MIN_CHEST_DISTANCE) return false;
        }
        return true;
    }

    private static boolean put(World w, int x, int z, ThreadLocalRandom r) {
        int y = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block ground = w.getBlockAt(x, y, z);
        Block spot = w.getBlockAt(x, y + 1, z);
        Material type = ground.getType();
        if (!type.isSolid() || Tag.LOGS.isTagged(type) || UNSAFE_GROUND.contains(type)) return false;
        if (!spot.isPassable() || spot.isLiquid()) return false;
        spot.setType(Material.CHEST);
        Inventory inv = ((Chest) spot.getState()).getBlockInventory();
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < CHEST_SLOTS; i++) slots.add(i);
        Collections.shuffle(slots, r);
        int items = r.nextInt(1, MAX_ITEMS + 1);
        for (int i = 0; i < items; i++) {
            Material m = pick(r);
            int amount = Math.min(r.nextInt(1, MAX_STACK + 1), m.getMaxStackSize());
            inv.setItem(slots.get(i), new ItemStack(m, amount));
        }
        return true;
    }

    private static Material pick(ThreadLocalRandom r) {
        int total = 0;
        for (Loot l : TABLE) total += l.weight();
        int roll = r.nextInt(total);
        for (Loot l : TABLE) {
            roll -= l.weight();
            if (roll < 0) return l.material();
        }
        return TABLE.get(0).material();
    }
}
