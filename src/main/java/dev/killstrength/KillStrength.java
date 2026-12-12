package dev.killstrength;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

public class KillStrength extends JavaPlugin implements Listener, TabExecutor {

    private NamespacedKey strengthKey;
    private NamespacedKey modifierKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        strengthKey = new NamespacedKey(this, "strength");
        modifierKey = new NamespacedKey(this, "kill_strength");

        getServer().getPluginManager().registerEvents(this, this);
        var cmd = getCommand("strength");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }

        // Re-apply for players already online (e.g. after /reload)
        for (Player p : getServer().getOnlinePlayers()) {
            apply(p);
        }
    }

    @Override
    public void onDisable() {
        // Remove the attribute modifiers; the stored kill count stays saved on the player.
        for (Player p : getServer().getOnlinePlayers()) {
            removeModifier(p);
        }
    }

    // ---------------------------------------------------------------- data

    public int getStrength(Player p) {
        Integer v = p.getPersistentDataContainer().get(strengthKey, PersistentDataType.INTEGER);
        return v == null ? 0 : v;
    }

    public void setStrength(Player p, int amount) {
        int max = getConfig().getInt("max-strength", 0);
        amount = Math.max(0, amount);
        if (max > 0) amount = Math.min(amount, max);
        p.getPersistentDataContainer().set(strengthKey, PersistentDataType.INTEGER, amount);
        apply(p);
    }

    private void apply(Player p) {
        removeModifier(p);
        int strength = getStrength(p);
        if (strength <= 0) return;

        AttributeInstance attr = p.getAttribute(Attribute.ATTACK_DAMAGE);
        if (attr == null) return;

        double bonus = strength * getConfig().getDouble("damage-per-kill", 1.0);
        attr.addModifier(new AttributeModifier(modifierKey, bonus, AttributeModifier.Operation.ADD_NUMBER));
    }

    private void removeModifier(Player p) {
        AttributeInstance attr = p.getAttribute(Attribute.ATTACK_DAMAGE);
        if (attr == null) return;
        for (AttributeModifier m : new ArrayList<>(attr.getModifiers())) {
            if (modifierKey.equals(m.getKey())) {
                attr.removeModifier(m);
            }
        }
    }

    private Component msg(String key, int strength) {
        String raw = getConfig().getString("messages." + key, "");
        raw = raw.replace("%strength%", String.valueOf(strength));
        return LegacyComponentSerializer.legacyAmpersand().deserialize(raw);
    }

    // -------------------------------------------------------------- events

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        apply(e.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();

        // Victim loses everything, no matter how they died.
        if (getStrength(victim) > 0) {
            setStrength(victim, 0);
            victim.sendMessage(msg("lose", 0));
        }

        // Only player kills give strength (not self-kills).
        if (killer != null && !killer.equals(victim)) {
            int now = getStrength(killer) + 1;
            setStrength(killer, now);
            killer.sendMessage(msg("gain", getStrength(killer)));
        }
    }

    // ------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player p) {
                sender.sendMessage("Your strength: " + getStrength(p));
            } else {
                sender.sendMessage("Usage: /strength <check|set|reload>");
            }
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "check" -> {
                Player target = args.length > 1 ? getServer().getPlayerExact(args[1])
                        : (sender instanceof Player p ? p : null);
                if (target == null) {
                    sender.sendMessage("Player not found.");
                    return true;
                }
                sender.sendMessage(target.getName() + " strength: " + getStrength(target));
            }
            case "set" -> {
                if (!sender.hasPermission("killstrength.admin")) {
                    sender.sendMessage("No permission.");
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage("Usage: /strength set <player> <amount>");
                    return true;
                }
                Player target = getServer().getPlayerExact(args[1]);
                if (target == null) {
                    sender.sendMessage("Player not found.");
                    return true;
                }
                try {
                    setStrength(target, Integer.parseInt(args[2]));
                    sender.sendMessage("Set " + target.getName() + " strength to " + getStrength(target));
                } catch (NumberFormatException ex) {
                    sender.sendMessage("Amount must be a number.");
                }
            }
            case "reload" -> {
                if (!sender.hasPermission("killstrength.admin")) {
                    sender.sendMessage("No permission.");
                    return true;
                }
                reloadConfig();
                for (Player p : getServer().getOnlinePlayers()) apply(p);
                sender.sendMessage("KillStrength config reloaded.");
            }
            default -> sender.sendMessage("Usage: /strength <check|set|reload>");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("check", "set", "reload");
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("check") || args[0].equalsIgnoreCase("set"))) {
            List<String> names = new ArrayList<>();
            for (Player p : getServer().getOnlinePlayers()) names.add(p.getName());
            return names;
        }
        return List.of();
    }
}
