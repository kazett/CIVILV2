package com.kazet.civilization;

import com.kazet.civilization.GameStateManager.Team;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Helper satu tim + listener anti friendly-fire. */
public class TeamManager implements Listener {

    private final GameStateManager state;
    private final NamespacedKey crystalOwnerKey;

    private final Set<PotionEffectType> harmful = Set.of(
            PotionEffectType.POISON, PotionEffectType.WITHER, PotionEffectType.SLOWNESS,
            PotionEffectType.WEAKNESS, PotionEffectType.BLINDNESS, PotionEffectType.NAUSEA,
            PotionEffectType.HUNGER, PotionEffectType.MINING_FATIGUE, PotionEffectType.LEVITATION,
            PotionEffectType.DARKNESS, PotionEffectType.INSTANT_DAMAGE, PotionEffectType.UNLUCK);

    public TeamManager(CivilizationV2 plugin, GameStateManager state) {
        this.state = state;
        this.crystalOwnerKey = new NamespacedKey(plugin, "crystal_owner");
    }

    public boolean isSameTeam(UUID a, UUID b) {
        Team ta = state.getTeamOf(a);
        return ta != null && ta == state.getTeamOf(b);
    }

    // ------------------------------------------------------------------
    // Anti friendly-fire
    // ------------------------------------------------------------------

    /** Pelaku asli di balik damager (melee, projectile, TNT, End Crystal). Null jika bukan pemain. */
    UUID resolveAttacker(Entity damager) {
        if (damager instanceof Player pl) {
            return pl.getUniqueId();
        }
        if (damager instanceof Projectile proj) {
            return proj.getShooter() instanceof Player shooter ? shooter.getUniqueId() : null;
        }
        if (damager instanceof TNTPrimed tnt) {
            return tnt.getSource() instanceof Player igniter ? igniter.getUniqueId() : null;
        }
        if (damager instanceof EnderCrystal crystal) {
            String raw = crystal.getPersistentDataContainer().get(crystalOwnerKey, PersistentDataType.STRING);
            if (raw == null) return null;
            try {
                return UUID.fromString(raw);
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        UUID attacker = resolveAttacker(e.getDamager());
        if (attacker == null || attacker.equals(victim.getUniqueId())) return;
        if (isSameTeam(attacker, victim.getUniqueId())) e.setCancelled(true);
    }

    /** Catat siapa yang memukul End Crystal supaya ledakannya bisa dikaitkan ke tim pelaku. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCrystalHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof EnderCrystal crystal)) return;
        UUID attacker = resolveAttacker(e.getDamager());
        if (attacker != null) {
            crystal.getPersistentDataContainer().set(crystalOwnerKey, PersistentDataType.STRING, attacker.toString());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent e) {
        ThrownPotion potion = e.getPotion();
        if (!(potion.getShooter() instanceof Player thrower)) return;
        if (!hasHarmful(potion.getEffects())) return;
        for (LivingEntity le : new ArrayList<>(e.getAffectedEntities())) {
            if (le instanceof Player target
                    && !target.getUniqueId().equals(thrower.getUniqueId())
                    && isSameTeam(thrower.getUniqueId(), target.getUniqueId())) {
                e.setIntensity(le, 0.0);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent e) {
        AreaEffectCloud cloud = e.getEntity();
        if (!(cloud.getSource() instanceof Player owner)) return;
        if (!cloudHarmful(cloud)) return;
        e.getAffectedEntities().removeIf(le -> le instanceof Player target
                && !target.getUniqueId().equals(owner.getUniqueId())
                && isSameTeam(owner.getUniqueId(), target.getUniqueId()));
    }

    private boolean hasHarmful(Collection<PotionEffect> effects) {
        for (PotionEffect pe : effects) {
            if (harmful.contains(pe.getType())) return true;
        }
        return false;
    }

    private boolean cloudHarmful(AreaEffectCloud cloud) {
        if (hasHarmful(cloud.getCustomEffects())) return true;
        PotionType base = cloud.getBasePotionType();
        return base != null && hasHarmful(base.getPotionEffects());
    }
}
