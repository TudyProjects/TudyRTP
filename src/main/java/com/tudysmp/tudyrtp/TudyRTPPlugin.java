package com.tudysmp.tudyrtp;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

public final class TudyRTPPlugin extends JavaPlugin implements TabExecutor, Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Set<Material> UNSAFE_GROUND = Set.of(
            Material.LAVA, Material.WATER, Material.MAGMA_BLOCK, Material.CACTUS,
            Material.FIRE, Material.SOUL_FIRE, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
            Material.SWEET_BERRY_BUSH, Material.POWDER_SNOW, Material.BEDROCK, Material.AIR, Material.CAVE_AIR, Material.VOID_AIR
    );

    private record PendingRtp(Location startLoc, ScheduledTask task) {}

    private YamlConfiguration messagesConfig;
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, PendingRtp> pending = new ConcurrentHashMap<>();
    private final Set<UUID> searching = ConcurrentHashMap.newKeySet();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadMessages();
        getServer().getPluginManager().registerEvents(this, this);

        for (String cmdName : List.of("rtp", "tudyrtp")) {
            PluginCommand cmd = getCommand(cmdName);
            if (cmd != null) {
                cmd.setExecutor(this);
                cmd.setTabCompleter(this);
            }
        }
                new com.tudysmp.tudyrtp.util.UpdateChecker(this).checkAsync();
getComponentLogger().info(Component.text("TudyRTP başarıyla yüklendi!", NamedTextColor.AQUA));
    }

    private void reloadMessages() {
        ensureLocaleFile("en");
        ensureLocaleFile("tr");
        String locale = getConfig().getString("locale", "en").trim().toLowerCase(Locale.ROOT);
        Path path = getDataPath().resolve("locale").resolve("messages_" + locale + ".yml");
        if (!Files.isRegularFile(path)) {
            path = getDataPath().resolve("locale").resolve("messages_en.yml");
        }
        this.messagesConfig = YamlConfiguration.loadConfiguration(path.toFile());
    }

    private void ensureLocaleFile(String code) {
        String resource = "locale/messages_" + code + ".yml";
        Path path = getDataPath().resolve("locale").resolve("messages_" + code + ".yml");
        if (!Files.isRegularFile(path)) {
            try {
                if (getResource(resource) != null) {
                    saveResource(resource, false);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRtpOverride(PlayerCommandPreprocessEvent event) {
        String cmd = event.getMessage().trim().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        if (cmd.equals("/rtp") || cmd.equals("/wild") || cmd.equals("/rastgele")) {
            event.setMessage("/tudyrtp:rtp");
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock() || !getConfig().getBoolean("teleport.cancel-on-move", true)) {
            return;
        }
        Player player = event.getPlayer();
        PendingRtp p = pending.get(player.getUniqueId());
        if (p != null && hasMovedBlock(p.startLoc(), event.getTo())) {
            cancelPending(player, true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        searching.remove(uuid);
        PendingRtp p = pending.remove(uuid);
        if (p != null) {
            p.task().cancel();
        }
    }

    private long getCombatRemainingSeconds(Player player) {
        if (player.hasPermission("tudycombatlog.bypass")) return 0L;
        org.bukkit.plugin.Plugin cl = getServer().getPluginManager().getPlugin("TudyCombatLog");
        if (cl == null || !cl.isEnabled()) return 0L;
        try {
            java.lang.reflect.Method m = cl.getClass().getMethod("getRemainingSeconds", UUID.class);
            Object res = m.invoke(cl, player.getUniqueId());
            return res instanceof Number n ? n.longValue() : 0L;
        } catch (ReflectiveOperationException ignored) {
            return 0L;
        }
    }

    private void startRtp(Player player) {
        long combatSec = getCombatRemainingSeconds(player);
        if (combatSec > 0L) {
            player.sendActionBar(MM.deserialize("<gray>Savaştayken RTP kullanamazsın. (<aqua>" + combatSec + " sn</aqua>)</gray>"));
            return;
        }
        UUID uuid = player.getUniqueId();
        World world = player.getWorld();
        String envKey = world.getEnvironment().name().toLowerCase(Locale.ROOT);
        if (!getConfig().getBoolean("worlds." + envKey + ".enabled", true)) {
            send(player, "world-disabled");
            return;
        }

        if (!player.hasPermission("tudyrtp.bypass.cooldown")) {
            long until = cooldowns.getOrDefault(uuid, 0L);
            long remainingMs = until - System.currentTimeMillis();
            if (remainingMs > 0) {
                long sec = (remainingMs + 999) / 1000;
                send(player, "on-cooldown", Placeholder.unparsed("seconds", String.valueOf(sec)));
                return;
            }
        }

        if (!searching.add(uuid)) {
            return;
        }

        send(player, "searching");
        int minR = Math.max(0, getConfig().getInt("worlds." + envKey + ".min-radius", 250));
        int maxR = Math.max(minR + 50, getConfig().getInt("worlds." + envKey + ".max-radius", 5000));
        int maxAttempts = Math.max(1, getConfig().getInt("teleport.max-attempts", 15));

        tryFindSafeLocation(player, world, minR, maxR, maxAttempts);
    }

    private void tryFindSafeLocation(Player player, World world, int minR, int maxR, int attemptsLeft) {
        if (!player.isOnline() || attemptsLeft <= 0) {
            searching.remove(player.getUniqueId());
            if (player.isOnline()) {
                send(player, "no-safe-location");
            }
            return;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        double angle = rng.nextDouble(0.0, Math.PI * 2.0);
        double dist = rng.nextDouble(minR, maxR);
        int x = (int) Math.round(Math.cos(angle) * dist);
        int z = (int) Math.round(Math.sin(angle) * dist);

        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> {
            if (!player.isOnline()) {
                searching.remove(player.getUniqueId());
                return;
            }
            Location safe = findSafeY(world, chunk, x, z);
            if (safe != null) {
                searching.remove(player.getUniqueId());
                player.getScheduler().run(this, t -> beginWarmupAndTeleport(player, safe), null);
            } else {
                tryFindSafeLocation(player, world, minR, maxR, attemptsLeft - 1);
            }
        });
    }

    private Location findSafeY(World world, Chunk chunk, int x, int z) {
        if (world.getEnvironment() == World.Environment.NETHER) {
            for (int y = 118; y >= 32; y--) {
                Block ground = world.getBlockAt(x, y, z);
                Block feet = world.getBlockAt(x, y + 1, z);
                Block head = world.getBlockAt(x, y + 2, z);
                if (isSafeSpot(ground, feet, head)) {
                    return new Location(world, x + 0.5, y + 1.0, z + 0.5);
                }
            }
            return null;
        }

        int y = world.getHighestBlockYAt(x, z);
        if (y <= world.getMinHeight() + 1) {
            return null;
        }
        Block ground = world.getBlockAt(x, y, z);
        Block feet = world.getBlockAt(x, y + 1, z);
        Block head = world.getBlockAt(x, y + 2, z);
        if (isSafeSpot(ground, feet, head)) {
            return new Location(world, x + 0.5, y + 1.0, z + 0.5);
        }
        return null;
    }

    private boolean isSafeSpot(Block ground, Block feet, Block head) {
        if (!ground.getType().isSolid() || UNSAFE_GROUND.contains(ground.getType())) {
            return false;
        }
        return feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid();
    }

    private int resolveWarmupSeconds(Player player) {
        if (player.hasPermission("tudyrtp.bypass.warmup") || player.hasPermission("tudyrtp.delay.0")) {
            return 0;
        }
        int best = Integer.MAX_VALUE;
        String prefix = "tudyrtp.delay.";
        for (org.bukkit.permissions.PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            if (!info.getValue()) continue;
            String perm = info.getPermission().toLowerCase(Locale.ROOT);
            if (perm.startsWith(prefix)) {
                try {
                    int val = Math.max(0, Integer.parseInt(perm.substring(prefix.length())));
                    best = Math.min(best, val);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (best != Integer.MAX_VALUE) {
            return best;
        }
        return Math.max(0, getConfig().getInt("teleport.warmup-seconds", 5));
    }

    private void beginWarmupAndTeleport(Player player, Location target) {
        UUID uuid = player.getUniqueId();
        int warmup = resolveWarmupSeconds(player);
        if (warmup == 0) {
            executeTeleport(player, target);
            return;
        }

        Location startLoc = player.getLocation().clone();
        AtomicInteger remaining = new AtomicInteger(warmup);

        ScheduledTask task = player.getScheduler().runAtFixedRate(this, st -> {
            if (!player.isOnline()) {
                cancelPending(player, false);
                return;
            }
            if (getConfig().getBoolean("teleport.cancel-on-move", true) && hasMovedBlock(startLoc, player.getLocation())) {
                cancelPending(player, true);
                return;
            }
            int sec = remaining.getAndDecrement();
            if (sec <= 0) {
                cancelPending(player, false);
                executeTeleport(player, target);
                return;
            }
            send(player, "warmup", Placeholder.unparsed("seconds", String.valueOf(sec)));
            playSound(player, "tick");
        }, () -> pending.remove(uuid), 1L, 20L);

        if (task != null) {
            pending.put(uuid, new PendingRtp(startLoc, task));
        }
    }

    private void executeTeleport(Player player, Location target) {
        long cdSec = Math.max(0L, getConfig().getLong("teleport.cooldown-seconds", 60L));
        if (cdSec > 0L) {
            cooldowns.put(player.getUniqueId(), System.currentTimeMillis() + (cdSec * 1000L));
        }
        player.teleportAsync(target).thenAccept(ok -> {
            if (Boolean.TRUE.equals(ok) && player.isOnline()) {
                player.getScheduler().run(this, t -> {
                    send(player, "success",
                            Placeholder.unparsed("x", String.valueOf(target.getBlockX())),
                            Placeholder.unparsed("y", String.valueOf(target.getBlockY())),
                            Placeholder.unparsed("z", String.valueOf(target.getBlockZ())));
                    playSound(player, "success");
                }, null);
            }
        });
    }

    private void cancelPending(Player player, boolean notify) {
        PendingRtp p = pending.remove(player.getUniqueId());
        if (p != null) {
            p.task().cancel();
            if (notify) {
                send(player, "cancelled");
                playSound(player, "cancel");
            }
        }
    }

    private boolean hasMovedBlock(Location a, Location b) {
        if (a.getWorld() == null || b.getWorld() == null || !a.getWorld().equals(b.getWorld())) {
            return true;
        }
        return a.getBlockX() != b.getBlockX() || a.getBlockY() != b.getBlockY() || a.getBlockZ() != b.getBlockZ();
    }

    private void playSound(Player player, String key) {
        if (!getConfig().getBoolean("sounds.enabled", true)) {
            return;
        }
        String raw = getConfig().getString("sounds." + key, "");
        if (raw == null || raw.isBlank()) {
            return;
        }
        Sound sound = Registry.SOUNDS.get(NamespacedKey.minecraft(raw.trim().toLowerCase(Locale.ROOT).replace('_', '.')));
        if (sound != null) {
            player.playSound(player.getLocation(), sound, 0.8f, 1.1f);
        }
    }

    private void send(CommandSender sender, String key, TagResolver... resolvers) {
        String base = "messages." + key;
        String type = messagesConfig.getString(base + ".type", "CHAT").trim().toUpperCase(Locale.ROOT);
        String textRaw = messagesConfig.getString(base + ".text", "");
        if (textRaw == null || textRaw.isBlank()) {
            return;
        }
        Component comp = MM.deserialize(textRaw, resolvers);
        if (!(sender instanceof Player player)) {
            sender.sendMessage(comp);
            return;
        }
        switch (type) {
            case "ACTIONBAR" -> player.sendActionBar(comp);
            case "TITLE" -> {
                String sub = messagesConfig.getString(base + ".subtitle", "");
                player.showTitle(Title.title(comp, MM.deserialize(sub != null ? sub : "", resolvers),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(300))));
            }
            default -> player.sendMessage(comp);
        }
    }

    @Override
    public boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String[] args
    ) {
        if ("tudyrtp".equalsIgnoreCase(command.getName())) {
            if (!sender.hasPermission("tudyrtp.admin")) {
                send(sender, "no-permission");
                return true;
            }
            if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
                reloadConfig();
                reloadMessages();
                send(sender, "reloaded");
                return true;
            }
            sender.sendMessage(MM.deserialize("<gray>Kullanım: <white>/tudyrtp reload</white></gray>"));
            return true;
        }
        if (!(sender instanceof Player player)) {
            send(sender, "only-players");
            return true;
        }
        startRtp(player);
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String[] args
    ) {
        if ("tudyrtp".equalsIgnoreCase(command.getName()) && args.length == 1 && sender.hasPermission("tudyrtp.admin")) {
            return "reload".startsWith(args[0].toLowerCase(Locale.ROOT)) ? List.of("reload") : List.of();
        }
        return List.of();
    }
}
