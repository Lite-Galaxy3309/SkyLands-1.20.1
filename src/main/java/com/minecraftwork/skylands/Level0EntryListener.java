package com.minecraftwork.skylands;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.entity.Player;

/** Handles the Level 0 death entrance and the return-on-death rule. */
public final class Level0EntryListener implements Listener {
    private final SkyLandsPlugin plugin;

    public Level0EntryListener(SkyLandsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (plugin.isInDream(player)) {
            if (plugin.isLevel0World(player.getWorld())) {
                // The existing return point is the main-world location used to enter Level 0.
                Location back = plugin.returnPoint(player);
                if (back == null || back.getWorld() == null
                        || back.getWorld().getEnvironment() != World.Environment.NORMAL) {
                    World main = plugin.getServer().getWorlds().isEmpty()
                            ? null : plugin.getServer().getWorlds().get(0);
                    back = main == null ? null : main.getSpawnLocation();
                }
                if (back != null) {
                    event.setCancelled(true);
                    final Location destination = back.clone();
                    plugin.getServer().getScheduler().runTask(plugin, new Runnable() {
                        @Override
                        public void run() {
                            if (player.isOnline()) {
                                player.teleport(destination);
                                player.setFallDistance(0.0F);
                                player.sendMessage("\u00a7b[SkyLands] \u00a77你在 Level 0 中死亡,已返回主世界。");
                            }
                        }
                    });
                }
            }
            return;
        }

        EntityDamageEvent.DamageCause cause = player.getLastDamageCause() == null
                ? null : player.getLastDamageCause().getCause();
        if (cause != EntityDamageEvent.DamageCause.FALL
                && cause != EntityDamageEvent.DamageCause.FLY_INTO_WALL) {
            return;
        }

        SkyLandsPlugin.Destination level0 = plugin.level0Destination();
        if (level0 == null) {
            return;
        }

        Location entryPoint = player.getLocation().clone();
        event.setCancelled(true);
        plugin.getServer().getScheduler().runTask(plugin, new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                plugin.sendIn(player, level0, entryPoint);
                player.sendMessage("\u00a7e[SkyLands] \u00a77你在死亡前一刻坠入了 Level 0。");
            }
        });
    }
}
