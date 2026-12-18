package com.minecraftwork.skylands;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * SkyLands:只管"怎么把人送进梦境世界、怎么送回来",地形完全交给 DreamGenerator。
 *
 * <p><b>多世界模型</b>:config.yml 里 {@code worlds} 下的每个 key 是一个梦境世界。
 * 睡觉判定只有<b>一次</b>({@code chance}%),命中后在所有梦境世界里<b>等概率随机</b>挑一个。</p>
 */
public final class SkyLandsPlugin extends JavaPlugin {

    /** Bukkit 里生成器插件的名字(plugin.yml 的 name,不是文件名)。 */
    public static final String GENERATOR_PLUGIN = "OldGenerator";

    /** 一个梦境世界的配置。 */
    public static final class Destination {
        public final String name;
        public final String generatorId;
        public final World.Environment environment;
        public final int spawnY;
        public final int fallbackY;
        public final int platformRadius;
        public final int voidY;
        /**
         * 冬天模式。对应 Alpha v1.0.4 {@code level.dat} 里那一个 {@code SnowCovered} 标志,
         * 一个开关同时管两件事:
         * <ul>
         *   <li>常驻降雨 —— 群系是冷的,落下来的就是雪。原版的雪是客户端渲染器画的,
         *       服务端只能用这个办法逼近"持续降雪"</li>
         *   <li>运行时按 {@code World.tick} 的规则随机补雪 / 把水面冻成冰</li>
         * </ul>
         */
        public final boolean winterMode;

        Destination(String name, String generatorId, World.Environment environment,
                    int spawnY, int fallbackY, int platformRadius, int voidY, boolean winterMode) {
            this.name = name;
            this.generatorId = generatorId;
            this.environment = environment;
            this.spawnY = spawnY;
            this.fallbackY = fallbackY;
            this.platformRadius = platformRadius;
            this.voidY = voidY;
            this.winterMode = winterMode;
        }

        /** 下界世界没有草方块也没有天空,出生逻辑要区别对待。 */
        public boolean isNether() {
            return this.environment == World.Environment.NETHER;
        }
    }

    private final Map<UUID, Location> returnPoints = new HashMap<UUID, Location>();
    private final List<Destination> destinations = new ArrayList<Destination>();
    private final Map<String, World> loadedWorlds = new HashMap<String, World>();

    private BukkitTask voidGuard;
    private BukkitTask winterKeeper;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadDestinations();

        if (!generatorAvailable()) {
            getLogger().severe("找不到 DreamGenerator(OldGenerator),SkyLands 无法创建梦境世界。");
            getLogger().severe("请把 DreamGenerator-1.20.1.jar 放进 plugins 目录后重启。");
        } else if (disabledInConfig()) {
            getLogger().info("SkyLands 已在配置里关闭,不创建梦境世界。");
        } else {
            ensureAllWorlds();
        }

        getServer().getPluginManager().registerEvents(new SleepListener(this), this);

        SkyLandsCommand command = new SkyLandsCommand(this);
        if (getCommand("skylands") != null) {
            getCommand("skylands").setExecutor(command);
            getCommand("skylands").setTabCompleter(command);
        }

        voidGuard = Bukkit.getScheduler().runTaskTimer(this, new Runnable() {
            @Override
            public void run() {
                guardVoid();
            }
        }, 20L, 20L);

        // 冬天模式:每 20 tick(1 秒)一次。按住天气 + 按 Alpha 1.0.4 的 World.tick 规则
        // 随机给某一列补雪、把水面冻成冰。
        winterKeeper = Bukkit.getScheduler().runTaskTimer(this, new Runnable() {
            @Override
            public void run() {
                tickWinterMode();
            }
        }, 40L, 20L);

        getLogger().info("SkyLands 已启用(概率 " + chance() + "%,梦境世界 " + destinations.size() + " 个)。");
    }

    /** 每秒最多处理多少个区块,避免给主线程加压。 */
    private static final int WINTER_CHUNKS_PER_SECOND = 64;

    /** 每个区块取几列。 */
    private static final int WINTER_COLUMNS_PER_CHUNK = 2;

    /**
     * 冬天模式每秒的维护。
     *
     * <p>天气:原版的「持续降雪」是客户端渲染器看 {@code snowCovered} 直接画雪
     * ({@code EntityRenderer:388}),服务端改不到,只能用常驻 storm + 冷群系逼近 ——
     * 群系本身已经被生成器强制成雪原/雪林。</p>
     *
     * <p>动态冻结照 {@code Alpha 1.0.4/src/net/minecraft/src/World.java:1444}:</p>
     * <pre>
     * if (snowCovered &amp;&amp; rand.nextInt(4) == 0) {
     *     // 随机挑一列
     *     if (方块光 &lt; 10 &amp;&amp; 该列高度处是空气) {
     *         if (下方实心 &amp;&amp; 下方不是冰) 放雪
     *         if (下方是水源 &amp;&amp; metadata == 0) 把下方换成冰
     *     }
     * }
     * </pre>
     * <p>原版是"每个被 tick 的区块 25% 概率动一列",这里换算成"每秒 64 个区块 × 2 列",
     * 量级接近,且不会因为区块多而卡主线程。</p>
     */
    private void tickWinterMode() {
        for (Destination destination : destinations) {
            if (!destination.winterMode) {
                continue;
            }

            World world = this.worldOf(destination);
            if (world == null) {
                continue;
            }

            holdWinterWeather(world);
            freezeAndSnow(world);
        }
    }

    /** 让世界一直处于降雨状态。{@code /weather clear} 也会被按回去。 */
    private static void holdWinterWeather(World world) {
        if (!world.hasStorm()) {
            world.setStorm(true);
        }
        if (world.isThundering()) {
            world.setThundering(false);
        }

        world.setWeatherDuration(Integer.MAX_VALUE);
        world.setThunderDuration(0);
    }

    private void freezeAndSnow(World world) {
        final org.bukkit.Chunk[] chunks = world.getLoadedChunks();
        if (chunks.length == 0) {
            return;
        }

        final java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        final int limit = Math.min(chunks.length, WINTER_CHUNKS_PER_SECOND);

        for (int i = 0; i < limit; ++i) {
            final org.bukkit.Chunk chunk = chunks[random.nextInt(chunks.length)];
            for (int c = 0; c < WINTER_COLUMNS_PER_CHUNK; ++c) {
                applyWinterColumn(world, (chunk.getX() << 4) + random.nextInt(16),
                        (chunk.getZ() << 4) + random.nextInt(16));
            }
        }
    }

    /** 对单列执行 1.0.4 的那段规则。 */
    private static void applyWinterColumn(World world, int x, int z) {
        final int belowY = world.getHighestBlockYAt(x, z);
        final int airY = belowY + 1;

        if (belowY <= world.getMinHeight() || airY >= world.getMaxHeight()) {
            return;
        }

        final Block air = world.getBlockAt(x, airY, z);
        if (!air.isEmpty()) {
            return;
        }

        // 原版用方块光照(<10 就不冻),所以火把附近不会结冰。
        if (air.getLightFromBlocks() >= 10) {
            return;
        }

        final Block below = world.getBlockAt(x, belowY, z);
        final Material type = below.getType();

        if (type == Material.ICE) {
            return;
        }

        if (type == Material.WATER) {
            below.setType(Material.ICE, false);
            return;
        }

        if (type.isSolid()) {
            air.setType(Material.SNOW, false);
        }
    }

    @Override
    public void onDisable() {
        if (voidGuard != null) {
            voidGuard.cancel();
        }
        if (winterKeeper != null) {
            winterKeeper.cancel();
        }
    }

    /* ------------------------------------------------------------------ 配置 */

    public boolean disabledInConfig() {
        return !getConfig().getBoolean("enabled", true);
    }

    public void setDisabledInConfig(boolean disabled) {
        getConfig().set("enabled", !disabled);
        saveConfig();
    }

    public double chance() {
        return clampPercent(getConfig().getDouble("chance", 15.0D));
    }

    private static double clampPercent(double value) {
        return Math.max(0.0D, Math.min(100.0D, value));
    }

    public void setChance(double percent) {
        getConfig().set("chance", clampPercent(percent));
        saveConfig();
    }

    public boolean generatorAvailable() {
        return Bukkit.getPluginManager().getPlugin(GENERATOR_PLUGIN) != null;
    }

    /** 兼容旧方法名。 */
    public boolean oldGeneratorAvailable() {
        return generatorAvailable();
    }

    /** 重新读 worlds 段。 */
    public void reloadDestinations() {
        destinations.clear();
        ConfigurationSection root = getConfig().getConfigurationSection("worlds");
        if (root == null) {
            return;
        }
        for (String name : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(name);
            if (section == null) {
                continue;
            }
            String generator = section.getString("generator-id", name);
            if (generator == null || generator.trim().isEmpty()) {
                continue;
            }
            destinations.add(new Destination(
                    name,
                    generator.trim(),
                    environmentOf(section.getString("environment", "NORMAL")),
                    section.getInt("spawn-y", 0),
                    section.getInt("fallback-y", 100),
                    section.getInt("spawn-platform-radius", 3),
                    section.getInt("void-y", 0),
                    section.getBoolean("winter-mode", false)));
        }
    }

    /**
     * 解析 {@code environment}。写错时退回 NORMAL 而不是让整个梦境世界消失。
     *
     * <p>THE_END 会在这里被降级处理:DreamGenerator 的 {@code generateChunkData}
     * 只认 NORMAL 和 NETHER,碰末地会直接抛异常,所以在 {@code ensureWorld} 里也会再拦一次。</p>
     */
    private static World.Environment environmentOf(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return World.Environment.NORMAL;
        }
        try {
            return World.Environment.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return World.Environment.NORMAL;
        }
    }

    public List<Destination> destinations() {
        return Collections.unmodifiableList(destinations);
    }

    public Destination destination(String name) {
        for (Destination destination : destinations) {
            if (destination.name.equals(name)) {
                return destination;
            }
        }
        return null;
    }

    /* ------------------------------------------------------------------- 世界 */

    public World worldOf(Destination destination) {
        World world = loadedWorlds.get(destination.name);
        if (world == null) {
            world = Bukkit.getWorld(destination.name);
            if (world != null) {
                loadedWorlds.put(destination.name, world);
            }
        }
        return world;
    }

    public void ensureAllWorlds() {
        if (!generatorAvailable()) {
            return;
        }
        for (Destination destination : destinations) {
            ensureWorld(destination);
        }
    }

    /** 建世界或加载已有世界;失败返回 null。 */
    public World ensureWorld(Destination destination) {
        World existing = Bukkit.getWorld(destination.name);
        if (existing != null) {
            loadedWorlds.put(destination.name, existing);
            return existing;
        }
        if (!generatorAvailable()) {
            return null;
        }

        if (destination.environment == World.Environment.THE_END) {
            getLogger().severe("梦境世界 " + destination.name + " 的 environment 是 THE_END,"
                    + "但 DreamGenerator 不支持末地(会直接抛异常),已跳过。");
            return null;
        }

        WorldCreator creator = new WorldCreator(destination.name);
        creator.generator(GENERATOR_PLUGIN + ":" + destination.generatorId);
        creator.environment(destination.environment);
        creator.type(WorldType.NORMAL);
        creator.generateStructures(false);

        World world = creator.createWorld();
        if (world == null) {
            getLogger().severe("创建梦境世界失败:" + destination.name
                    + "(生成器 " + GENERATOR_PLUGIN + ":" + destination.generatorId + ")");
            return null;
        }

        if (getConfig().getBoolean("disable-mob-spawning", true)) {
            world.setGameRule(org.bukkit.GameRule.DO_MOB_SPAWNING, false);
            world.setGameRule(org.bukkit.GameRule.DO_PATROL_SPAWNING, false);
        }
        world.setKeepSpawnInMemory(false);

        int spawnY = applySpawn(destination, world);
        loadedWorlds.put(destination.name, world);
        getLogger().info("梦境世界已就绪:" + destination.name + "(出生高度 " + spawnY + ")");
        return world;
    }

    private int applySpawn(Destination destination, World world) {
        final boolean nether = destination.isNether();
        int configured = destination.spawnY;
        int y;
        if (configured > 0) {
            y = configured;
        } else if (nether) {
            // 下界顶上封着基岩,getHighestBlockYAt 会拿到天花板,不能用。
            // Alpha 下界的洞穴大致在 32~100 之间,y=64 是个稳妥的落点。
            y = 64;
        } else {
            world.getChunkAt(0, 0).load();
            int highest = world.getHighestBlockYAt(0, 0);
            if (highest < destination.voidY + 1) {
                y = destination.fallbackY;
            } else {
                y = highest;
            }
        }

        y = Math.max(0, Math.min(127, y));
        final Material topBlock = nether ? Material.NETHERRACK : Material.GRASS_BLOCK;
        final Material belowBlock = nether ? Material.NETHERRACK : Material.DIRT;
        int radius = Math.max(0, destination.platformRadius);
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                Block top = world.getBlockAt(x, y, z);
                top.setType(topBlock, false);
                for (int d = 1; d <= 2; d++) {
                    world.getBlockAt(x, y - d, z).setType(belowBlock, false);
                }
            }
        }
        world.setSpawnLocation(0, y + 1, 0);

        if (nether) {
            // 下界的 y=64 很可能整片都是下界岩,不掏空的话玩家会直接卡在石头里。
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    for (int d = 1; d <= 3; d++) {
                        world.getBlockAt(x, y + d, z).setType(Material.AIR, false);
                    }
                }
            }
        }

        return y;
    }

    /* ------------------------------------------------------------------- 进出 */

    public boolean isInDream(Player player) {
        for (Destination destination : destinations) {
            World world = worldOf(destination);
            if (world != null && player.getWorld().equals(world)) {
                return true;
            }
        }
        return false;
    }

    /** 兼容旧方法名。 */
    public boolean isInSky(Player player) {
        return isInDream(player);
    }

    /**
     * 把所有已配置世界里存在的那个返回给调用方(旧接口,给 status 用)。
     */
    public List<World> loadedDreamWorlds() {
        List<World> list = new ArrayList<World>();
        for (Destination destination : destinations) {
            World world = worldOf(destination);
            if (world != null) {
                list.add(world);
            }
        }
        return list;
    }

    /**
     * 把玩家送进某个梦境世界。
     *
     * @param destination 目标;null 表示在全部梦境世界里等概率随机挑一个
     * @return 实际送进去的世界,失败返回 null
     */
    public Destination sendIn(Player player, Destination destination) {
        if (destinations.isEmpty()) {
            return null;
        }
        Destination pick = destination;
        if (pick == null) {
            pick = destinations.get(ThreadLocalRandom.current().nextInt(destinations.size()));
        }
        World world = ensureWorld(pick);
        if (world == null) {
            return null;
        }
        if (!isInDream(player)) {
            returnPoints.put(player.getUniqueId(), player.getLocation().clone());
        }
        Location target = world.getSpawnLocation().add(0.5D, 0.0D, 0.5D);
        target.setYaw(player.getLocation().getYaw());
        target.setPitch(player.getLocation().getPitch());
        player.teleport(target);
        player.setFallDistance(0.0F);
        return pick;
    }

    public Destination sendIn(Player player) {
        return sendIn(player, null);
    }

    public boolean sendBack(Player player) {
        Location back = returnPoints.remove(player.getUniqueId());
        if (back == null || back.getWorld() == null) {
            World overworld = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
            if (overworld == null) {
                return false;
            }
            back = overworld.getSpawnLocation();
        }
        player.teleport(back);
        player.setFallDistance(0.0F);
        return true;
    }

    public Location returnPoint(Player player) {
        return returnPoints.get(player.getUniqueId());
    }

    /* -------------------------------------------------------------- 虚空保护 */

    private void guardVoid() {
        for (Destination destination : destinations) {
            World world = worldOf(destination);
            if (world == null) {
                continue;
            }
            for (Player player : world.getPlayers()) {
                if (player.getLocation().getY() < destination.voidY) {
                    sendBack(player);
                    player.sendMessage("\u00a7b[SkyLands] \u00a77你掉出了" + destination.name + ",已送回主世界。");
                }
            }
        }
    }
}
