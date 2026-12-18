package com.minecraftwork.skylands;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.concurrent.ThreadLocalRandom;

/**
 * 睡觉触发 + 死亡重生。
 *
 * <p><b>判定只有一次</b>:{@code chance}% 决定要不要送走;命中了再在全部梦境世界里
 * 等概率随机挑一个。所以开几个世界都不会改变"被送走"的总概率。</p>
 */
public final class SleepListener implements Listener {

    private final SkyLandsPlugin plugin;

    public SleepListener(SkyLandsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBedLeave(PlayerBedLeaveEvent event) {
        if (!plugin.isEnabled()) {
            return;
        }
        final Player player = event.getPlayer();

        if (!player.hasPermission("skylands.use")) {
            return;
        }
        if (plugin.getConfig().getBoolean("sleep.skip-if-in-dream", true) && plugin.isInDream(player)) {
            return;
        }
        if (plugin.getConfig().getBoolean("sleep.require-overworld", true)
                && player.getWorld().getEnvironment() != World.Environment.NORMAL) {
            return;
        }

        double chance = plugin.chance();
        if (chance <= 0.0D) {
            return;
        }
        // 唯一一次判定:要不要送走
        if (ThreadLocalRandom.current().nextDouble(100.0D) >= chance) {
            return;
        }

        plugin.getServer().getScheduler().runTask(plugin, new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                // 命中了,再在全部梦境世界里等概率随机挑一个
                SkyLandsPlugin.Destination picked = plugin.sendIn(player);
                if (picked != null) {
                    player.sendMessage("\u00a7b[SkyLands] \u00a77你做了一个梦……醒来时已经在\u00a7f"
                            + picked.name + "\u00a77了。");
                    player.sendMessage("\u00a78\u00b7 \u00a77掉下去会被送回主世界,死在这里也同样回主世界。");
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (plugin.isInDream(player)) {
            Location back = plugin.returnPoint(player);
            if (back != null && back.getWorld() != null) {
                event.setRespawnLocation(back);
            } else if (!plugin.getServer().getWorlds().isEmpty()) {
                event.setRespawnLocation(plugin.getServer().getWorlds().get(0).getSpawnLocation());
            }
        }
    }
}
