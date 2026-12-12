package ru.harmony.shame;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class HarmonyShame extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    private final Set<UUID> activePunishments = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getCommand("harmony").setExecutor(this);
        getCommand("harmony").setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this, this);
    }

    private String formatText(String raw) {
        return ChatColor.translateAlternateColorCodes('&', raw == null ? "" : raw);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!sender.hasPermission("harmony.shame")) {
            sender.sendMessage(formatText(getConfig().getString("messages.no-permission")));
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            sender.sendMessage(formatText(getConfig().getString("messages.reloaded")));
            return true;
        }

        if (args.length < 3 || !args[0].equalsIgnoreCase("shame")) {
            sender.sendMessage(formatText(getConfig().getString("messages.usage")));
            return true;
        }

        String mode = args[1].toLowerCase();
        if (!mode.equals("ban") && !mode.equals("kick")) {
            sender.sendMessage(formatText(getConfig().getString("messages.usage")));
            return true;
        }

        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null || !target.isOnline()) {
            sender.sendMessage(formatText(getConfig().getString("messages.player-not-found")));
            return true;
        }

        if (activePunishments.contains(target.getUniqueId())) {
            sender.sendMessage(formatText(getConfig().getString("messages.already-in-shame")));
            return true;
        }

        startAnimation(target, mode);
        return true;
    }

    private void startAnimation(Player target, String mode) {
        UUID uuid = target.getUniqueId();
        activePunishments.add(uuid);
        target.closeInventory();

        int interval = getConfig().getInt("settings.drop-interval-ticks", 2);
        double upPower = getConfig().getDouble("settings.drop-upward-power", 0.45);
        double spread = getConfig().getDouble("settings.drop-spread", 0.25);

        Particle.DustOptions yellowDust = new Particle.DustOptions(Color.fromRGB(255, 220, 0), 1.3f);
        Particle.DustOptions whiteDust = new Particle.DustOptions(Color.fromRGB(255, 255, 255), 1.3f);

        new BukkitRunnable() {
            double angle = 0;

            @Override
            public void run() {
                if (!activePunishments.contains(uuid) || !target.isOnline()) {
                    cancel();
                    return;
                }

                Location base = target.getLocation();
                World world = target.getWorld();
                double radius = 1.1;

                for (int i = 0; i < 2; i++) {
                    double currentAngle = angle + (i * Math.PI);
                    double x = Math.cos(currentAngle) * radius;
                    double z = Math.sin(currentAngle) * radius;

                    double yYellow = 1.0 + Math.sin(currentAngle * 2) * 0.8;
                    double yWhite = 1.0 + Math.cos(currentAngle * 2) * 0.8;

                    world.spawnParticle(Particle.DUST, base.clone().add(x, yYellow, z), 1, 0, 0, 0, 0, yellowDust);
                    world.spawnParticle(Particle.DUST, base.clone().add(-x, yWhite, -z), 1, 0, 0, 0, 0, whiteDust);
                }

                angle += 0.25;
            }
        }.runTaskTimer(this, 0L, 1L);

        new BukkitRunnable() {
            int currentSlot = 0;

            @Override
            public void run() {
                if (!activePunishments.contains(uuid) || !target.isOnline()) {
                    cancel();
                    return;
                }

                PlayerInventory inv = target.getInventory();
                ItemStack itemToDrop = null;

                while (currentSlot <= 40) {
                    ItemStack stack = fetchSlot(inv, currentSlot);
                    if (stack != null && stack.getType() != Material.AIR) {
                        itemToDrop = stack.clone();
                        clearOrSetSlot(inv, currentSlot, null);
                        currentSlot++;
                        break;
                    }
                    currentSlot++;
                }

                if (itemToDrop != null) {
                    Location loc = target.getLocation().add(0, 1.2, 0);
                    Item dropped = target.getWorld().dropItem(loc, itemToDrop);
                    dropped.setPickupDelay(60);

                    double rx = ThreadLocalRandom.current().nextDouble(-spread, spread);
                    double rz = ThreadLocalRandom.current().nextDouble(-spread, spread);
                    dropped.setVelocity(new Vector(rx, upPower, rz));

                    target.getWorld().playSound(loc, Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.2f);
                } else {
                    cancel();
                    activePunishments.remove(uuid);
                    executeBanOrKick(target.getName(), mode);
                }
            }
        }.runTaskTimer(this, 0L, interval);
    }

    private ItemStack fetchSlot(PlayerInventory inv, int index) {
        if (index >= 0 && index <= 35) return inv.getItem(index);
        if (index == 36) return inv.getBoots();
        if (index == 37) return inv.getLeggings();
        if (index == 38) return inv.getChestplate();
        if (index == 39) return inv.getHelmet();
        if (index == 40) return inv.getItemInOffHand();
        return null;
    }

    private void clearOrSetSlot(PlayerInventory inv, int index, ItemStack stack) {
        if (index >= 0 && index <= 35) inv.setItem(index, stack);
        else if (index == 36) inv.setBoots(stack);
        else if (index == 37) inv.setLeggings(stack);
        else if (index == 38) inv.setChestplate(stack);
        else if (index == 39) inv.setHelmet(stack);
        else if (index == 40) inv.setItemInOffHand(stack);
    }

    private void executeBanOrKick(String targetName, String mode) {
        String msgPath = mode.equals("ban") ? "messages.ban-broadcast" : "messages.kick-broadcast";
        String cmdPath = mode.equals("ban") ? "commands.shame-ban" : "commands.shame-kick";

        String announcement = formatText(getConfig().getString(msgPath)).replace("%player%", targetName);
        if (!announcement.isEmpty()) {
            Bukkit.broadcastMessage(announcement);
        }

        for (String commandLine : getConfig().getStringList(cmdPath)) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), commandLine.replace("%player%", targetName));
        }
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent e) {
        if (activePunishments.contains(e.getPlayer().getUniqueId())) {
            if (e.getFrom().getX() != e.getTo().getX()
                    || e.getFrom().getY() != e.getTo().getY()
                    || e.getFrom().getZ() != e.getTo().getZ()) {
                e.setTo(e.getFrom());
            }
        }
    }

    @EventHandler
    public void onInvClick(InventoryClickEvent e) {
        if (activePunishments.contains(e.getWhoClicked().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (activePunishments.contains(e.getPlayer().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (activePunishments.contains(e.getEntity().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityHit(EntityDamageByEntityEvent e) {
        if (activePunishments.contains(e.getDamager().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerLeave(PlayerQuitEvent e) {
        Player leaver = e.getPlayer();
        if (activePunishments.remove(leaver.getUniqueId())) {
            PlayerInventory inv = leaver.getInventory();
            for (int i = 0; i <= 40; i++) {
                ItemStack remain = fetchSlot(inv, i);
                if (remain != null && remain.getType() != Material.AIR) {
                    leaver.getWorld().dropItemNaturally(leaver.getLocation(), remain);
                    clearOrSetSlot(inv, i, null);
                }
            }

            String announcement = formatText(getConfig().getString("messages.quit-broadcast")).replace("%player%", leaver.getName());
            if (!announcement.isEmpty()) {
                Bukkit.broadcastMessage(announcement);
            }

            for (String commandLine : getConfig().getStringList("commands.player-quit")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), commandLine.replace("%player%", leaver.getName()));
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {if (!sender.hasPermission("harmony.shame")) return Collections.emptyList();
if (args.length == 1) return Arrays.asList("shame", "reload");
if (args.length == 2 && args[0].equalsIgnoreCase("shame")) return Arrays.asList("ban", "kick");
if (args.length == 3 && args[0].equalsIgnoreCase("shame")) return null;
return Collections.emptyList();
}
}
