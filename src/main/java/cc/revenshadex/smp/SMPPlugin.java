package cc.revenshadex.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class SMPPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final class HomeMenuHolder implements InventoryHolder {
        private final UUID owner;
        private final String screen;
        private final String homeName;
        private final Map<Integer, String> homeSlots = new HashMap<>();
        private Inventory inventory;
        private HomeMenuHolder(UUID owner, String screen, String homeName) {
            this.owner = owner; this.screen = screen; this.homeName = homeName;
        }
        @Override public Inventory getInventory() { return inventory; }
    }

    private final Map<UUID, Map<String, Location>> homes = new HashMap<>();
    private final Map<UUID, Long> combat = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastTeleport = new HashMap<>();
    private final Map<UUID, Location> previous = new HashMap<>();
    private final Map<UUID, TeleportRequest> requests = new HashMap<>();
    private File homesFile;
    private YamlConfiguration homesData;
    private Location spawn;

    private record TeleportRequest(UUID target, boolean here, long created) {}

    @Override public void onEnable() {
        saveDefaultConfig();
        loadHomes();
        loadSpawn();
        Bukkit.getPluginManager().registerEvents(this, this);
        for (String name : List.of("homes","sethome","home","delhome","spawn","setspawn","tp","tpa","tpahere","tpaccept","tpdeny","back")) {
            PluginCommand command = getCommand(name);
            if (command != null) { command.setExecutor(this); command.setTabCompleter(this); }
        }
        getLogger().info("SMP-Plugin enabled.");
    }

    @Override public void onDisable() { saveHomes(); saveSpawn(); }

    private void loadHomes() {
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        homesFile = new File(getDataFolder(), "homes.yml");
        homesData = YamlConfiguration.loadConfiguration(homesFile);
        ConfigurationSection players = homesData.getConfigurationSection("players");
        if (players == null) return;
        for (String id : players.getKeys(false)) {
            UUID uuid;
            try { uuid = UUID.fromString(id); } catch (IllegalArgumentException ex) { continue; }
            ConfigurationSection section = players.getConfigurationSection(id);
            Map<String, Location> map = new HashMap<>();
            if (section != null) for (String key : section.getKeys(false)) {
                Location loc = section.getLocation(key);
                if (loc != null && loc.getWorld() != null) map.put(key.toLowerCase(Locale.ROOT), loc);
            }
            homes.put(uuid, map);
        }
    }

    private void saveHomes() {
        if (homesData == null) return;
        homesData.set("players", null);
        for (var entry : homes.entrySet()) for (var home : entry.getValue().entrySet())
            homesData.set("players." + entry.getKey() + "." + home.getKey(), home.getValue());
        try { homesData.save(homesFile); } catch (IOException ex) { getLogger().severe("Could not save homes: " + ex.getMessage()); }
    }

    private void loadSpawn() {
        File file = new File(getDataFolder(), "spawn.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        spawn = y.getLocation("spawn");
    }
    private void saveSpawn() {
        if (spawn == null) return;
        File file = new File(getDataFolder(), "spawn.yml");
        YamlConfiguration y = new YamlConfiguration();
        y.set("spawn", spawn);
        try { y.save(file); } catch (IOException ex) { getLogger().warning("Could not save spawn: " + ex.getMessage()); }
    }

    private Component msg(String text) {
        return Component.text("§8[§cSMP§8] §r" + text.replace("&", "§"));
    }
    private void send(Player p, String text) { p.sendMessage(msg(text)); }
    private boolean allowed(Player p) {
        if (!p.hasPermission("smp.teleport")) { send(p, "&cYou do not have permission."); return false; }
        if (getConfig().getBoolean("combat.block-commands", true) && inCombat(p)) {
            long left = Math.max(1, (combat.get(p.getUniqueId()) - System.currentTimeMillis() + 999) / 1000);
            send(p, "&cYou cannot teleport while in combat. Wait " + left + "s.");
            return false;
        }
        return true;
    }
    private boolean inCombat(Player p) {
        Long until = combat.get(p.getUniqueId());
        if (until == null) return false;
        if (until <= System.currentTimeMillis()) { combat.remove(p.getUniqueId()); return false; }
        return true;
    }
    private void tag(Player a, Player b) {
        if (!getConfig().getBoolean("combat.enabled", true)) return;
        long until = System.currentTimeMillis() + getConfig().getLong("combat.tag-seconds", 15) * 1000;
        combat.put(a.getUniqueId(), until); combat.put(b.getUniqueId(), until);
    }
    @EventHandler public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = null;
        if (e.getDamager() instanceof Player p) attacker = p;
        if (attacker != null) tag(attacker, victim);
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) { requests.remove(e.getPlayer().getUniqueId()); }

    private void teleport(Player p, Location destination, String success) {
        if (destination == null || destination.getWorld() == null) { send(p, "&cDestination is unavailable."); return; }
        if (!allowed(p)) return;
        long cooldown = getConfig().getLong("teleport.cooldown-seconds", 10);
        long now = System.currentTimeMillis();
        long ready = lastTeleport.getOrDefault(p.getUniqueId(), 0L) + cooldown * 1000;
        if (ready > now) { send(p, "&cTeleport cooldown: " + ((ready-now+999)/1000) + "s."); return; }
        int delay = Math.max(0, getConfig().getInt("teleport.delay-seconds", 3));
        Location origin = p.getLocation().clone();
        send(p, "&eTeleporting in " + delay + " seconds. Do not move.");
        new BukkitRunnable() {
            int remaining = delay;
            @Override public void run() {
                if (!p.isOnline()) { cancel(); return; }
                if (!p.getWorld().equals(origin.getWorld()) || p.getLocation().distanceSquared(origin) > 0.25) {
                    send(p, "&cTeleport cancelled because you moved."); cancel(); return;
                }
                if (inCombat(p)) { send(p, "&cTeleport cancelled: you entered combat."); cancel(); return; }
                if (remaining-- > 0) return;
                previous.put(p.getUniqueId(), p.getLocation().clone());
                p.teleportAsync(destination).thenAccept(ok -> Bukkit.getScheduler().runTask(SMPPlugin.this, () -> {
                    if (ok) { lastTeleport.put(p.getUniqueId(), System.currentTimeMillis()); send(p, success); }
                    else send(p, "&cTeleport failed.");
                }));
                cancel();
            }
        }.runTaskTimer(this, 0L, 20L);
    }

    private ActionButton dialogButton(String label, String command, String tooltip) {
        DialogAction action = command.contains("$(")
                ? DialogAction.commandTemplate(command)
                : DialogAction.staticAction(ClickEvent.runCommand("/" + command));
        return ActionButton.builder(Component.text(label, NamedTextColor.WHITE))
                .tooltip(Component.text(tooltip))
                .action(action)
                .build();
    }

    private ItemStack menuItem(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name.replaceAll("§[0-9a-fk-or]", ""), NamedTextColor.WHITE));
        if (lore.length > 0) meta.lore(Arrays.stream(lore)
                .map(line -> Component.text(line.replaceAll("§[0-9a-fk-or]", ""), NamedTextColor.GRAY)).toList());
        item.setItemMeta(meta);
        return item;
    }

    private void showHomes(Player p) {
        Map<String, Location> map = homes.getOrDefault(p.getUniqueId(), Map.of());
        int limit = getConfig().getInt("homes.max-per-player", 5);
        HomeMenuHolder holder = new HomeMenuHolder(p.getUniqueId(), "list", null);
        Inventory inv = Bukkit.createInventory(holder, 54,
                Component.text("Your Homes (" + map.size() + "/" + limit + ")", NamedTextColor.DARK_RED));
        holder.inventory = inv;
        ItemStack filler = menuItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler);

        int[] slots = {10, 12, 14, 16, 28, 30, 32, 34, 19, 25};
        int index = 0;
        for (String name : map.keySet().stream().sorted().toList()) {
            if (index >= slots.length) break;
            int slot = slots[index++];
            Location loc = map.get(name);
            inv.setItem(slot, menuItem(Material.RED_BED, "§c" + name,
                    "§7World: " + loc.getWorld().getName(),
                    "§7X: " + loc.getBlockX() + "  Y: " + loc.getBlockY() + "  Z: " + loc.getBlockZ(),
                    "§aLeft-click: Teleport",
                    "§eRight-click: Manage this home"));
            holder.homeSlots.put(slot, name);
        }
        inv.setItem(49, menuItem(Material.EMERALD, "§aCreate Home", "§7Save your current location.", "§eClick to enter a home name."));
        inv.setItem(45, menuItem(Material.BARRIER, "§cClose"));
        p.openInventory(inv);
    }

    private void showSetHomeDialog(Player p) {
        DialogInput input = DialogInput.text("new_home", 200, Component.text("Home name"), false, "", 20, null);
        ActionButton create = dialogButton("Create Home", "sethome $(new_home)", "Save your current location with this name.");
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("Create a Home", NamedTextColor.DARK_RED))
                        .body(List.of(DialogBody.plainMessage(Component.text("Enter a name (1-20 letters, numbers, _ or -).", NamedTextColor.GRAY))))
                        .inputs(List.of(input)).canCloseWithEscape(true).build())
                .type(DialogType.confirmation(create, dialogButton("Cancel", "homes", "Return to your homes."))));
        p.showDialog(dialog);
    }

    private void showRenameDialog(Player p, String homeName) {
        DialogInput input = DialogInput.text("rename_to", 200, Component.text("New home name"), false, homeName, 20, null);
        ActionButton rename = dialogButton("Save Name", "home rename " + homeName + " $(rename_to)", "Save the new home name.");
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("Rename " + homeName, NamedTextColor.DARK_RED))
                        .body(List.of(DialogBody.plainMessage(Component.text("Enter the new name for this home.", NamedTextColor.GRAY))))
                        .inputs(List.of(input)).canCloseWithEscape(true).build())
                .type(DialogType.confirmation(rename, dialogButton("Cancel", "homes", "Return to your homes."))));
        p.showDialog(dialog);
    }

    private void showHomeManagement(Player p, String homeName) {
        HomeMenuHolder holder = new HomeMenuHolder(p.getUniqueId(), "manage", homeName);
        Inventory inv = Bukkit.createInventory(holder, 27, Component.text("Manage: " + homeName, NamedTextColor.DARK_RED));
        holder.inventory = inv;
        ItemStack filler = menuItem(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler);
        inv.setItem(11, menuItem(Material.NAME_TAG, "§eRename Home", "§7Change this home's name."));
        inv.setItem(15, menuItem(Material.BARRIER, "§cDelete Home", "§7Permanently remove this home."));
        inv.setItem(22, menuItem(Material.ARROW, "§fBack to Homes"));
        p.openInventory(inv);
    }

    private void showDeleteConfirmation(Player p, String homeName) {
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("Delete " + homeName + "?", NamedTextColor.DARK_RED))
                        .body(List.of(DialogBody.plainMessage(Component.text("This permanently deletes this saved home.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true).build())
                .type(DialogType.confirmation(
                        dialogButton("Delete Home", "home delete " + homeName, "Permanently delete this home."),
                        dialogButton("Cancel", "homes", "Keep this home."))));
        p.showDialog(dialog);
    }

    @EventHandler
    public void onHomeMenuClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof HomeMenuHolder holder)) return;
        event.setCancelled(true);
        if (!holder.owner.equals(p.getUniqueId()) || event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        if (holder.screen.equals("list")) {
            if (slot == 49) { showSetHomeDialog(p); return; }
            if (slot == 45) { p.closeInventory(); return; }
            String name = holder.homeSlots.get(slot);
            if (name == null) return;
            if (event.getClick() == ClickType.LEFT) {
                Location loc = homes.getOrDefault(p.getUniqueId(), Map.of()).get(name);
                if (loc == null) { send(p, "&cThat home no longer exists."); showHomes(p); }
                else { p.closeInventory(); teleport(p, loc, "&aTeleported to home '" + name + "'."); }
            } else if (event.getClick() == ClickType.RIGHT) {
                showHomeManagement(p, name);
            }
        } else if (holder.screen.equals("manage")) {
            if (slot == 11) showRenameDialog(p, holder.homeName);
            else if (slot == 15) showDeleteConfirmation(p, holder.homeName);
            else if (slot == 22) showHomes(p);
        }
    }

    private void showTeleportRequest(Player target, Player requester, boolean here) {
        String description = requester.getName() + (here
                ? " wants you to teleport to them."
                : " wants to teleport to you.");
        List<ActionButton> buttons = List.of(
                dialogButton("Accept", "tpaccept", "Accept this teleport request."),
                dialogButton("Deny", "tpdeny", "Decline this teleport request.")
        );
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("Teleport Request", NamedTextColor.DARK_RED))
                        .body(List.of(DialogBody.plainMessage(Component.text(description, NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons, null, 2))
        );
        target.showDialog(dialog);
    }

    private boolean validName(String name) { return name.matches("[a-zA-Z0-9_-]{1,20}"); }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        String c = command.getName().toLowerCase(Locale.ROOT);
        switch (c) {
            case "homes" -> showHomes(p);
            case "sethome" -> {
                if (!p.hasPermission("smp.homes")) { send(p, "&cNo permission."); break; }
                if (args.length == 0) { showSetHomeDialog(p); break; }
                String name = args[0];
                if (!validName(name)) { send(p, "&cName must be 1-20 letters, numbers, _ or -."); break; }
                Map<String, Location> map = homes.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
                name = name.toLowerCase(Locale.ROOT);
                if (!map.containsKey(name) && map.size() >= getConfig().getInt("homes.max-per-player", 5) && !p.hasPermission("smp.admin")) { send(p, "&cYou have reached your home limit."); break; }
                if (map.containsKey(name)) { send(p, "&cA home with that name already exists."); break; }
                map.put(name, p.getLocation().clone()); saveHomes(); send(p, "&aHome '" + name + "' created.");
                showHomes(p);
            }
            case "home" -> {
                if (args.length == 0) { showHomes(p); break; }
                if (args[0].equalsIgnoreCase("rename") && args.length >= 3) {
                    Map<String, Location> map = homes.get(p.getUniqueId()); String old = args[1].toLowerCase(Locale.ROOT), next = args[2].toLowerCase(Locale.ROOT);
                    if (map == null || !map.containsKey(old) || !validName(next) || map.containsKey(next)) { send(p, "&cCannot rename that home. Check the names."); break; }
                    map.put(next, map.remove(old)); saveHomes(); send(p, "&aHome renamed."); showHomes(p); break;
                }
                if ((args[0].equalsIgnoreCase("delete") || args[0].equalsIgnoreCase("remove")) && args.length >= 2) {
                    Map<String, Location> map = homes.get(p.getUniqueId());
                    if (map == null || map.remove(args[1].toLowerCase(Locale.ROOT)) == null) { send(p, "&cHome not found."); break; }
                    saveHomes(); send(p, "&aHome deleted."); showHomes(p); break;
                }
                Map<String, Location> map = homes.get(p.getUniqueId()); Location loc = map == null ? null : map.get(args[0].toLowerCase(Locale.ROOT));
                if (loc == null) send(p, "&cHome not found. Use /homes."); else teleport(p, loc, "&aTeleported home.");
            }
            case "delhome" -> {
                if (args.length != 1) { send(p, "&eUsage: /delhome <name>"); break; }
                Map<String, Location> map = homes.get(p.getUniqueId());
                if (map == null || map.remove(args[0].toLowerCase(Locale.ROOT)) == null) send(p, "&cHome not found.");
                else { saveHomes(); send(p, "&aHome deleted."); showHomes(p); }
            }
            case "spawn" -> { if (!allowed(p)) break; if (spawn == null) send(p, "&cSpawn is not set."); else teleport(p, spawn, "&aTeleported to spawn."); }
            case "setspawn" -> { if (!p.hasPermission("smp.admin")) { send(p, "&cAdmin only."); break; } spawn = p.getLocation().clone(); saveSpawn(); send(p, "&aSpawn location saved."); }
            case "tp", "tpa", "tpahere" -> {
                if (!allowed(p)) break;
                if (args.length != 1) { send(p, "&eUsage: /" + c + " <player>"); break; }
                Player target = Bukkit.getPlayerExact(args[0]);
                if (target == null || target.equals(p)) { send(p, "&cPlayer not found."); break; }
                requests.put(target.getUniqueId(), new TeleportRequest(p.getUniqueId(), c.equals("tpahere"), System.currentTimeMillis()));
                send(p, "&aTeleport request sent to " + target.getName() + ".");
                showTeleportRequest(target, p, c.equals("tpahere"));
            }
            case "tpaccept", "tpdeny" -> {
                TeleportRequest req = requests.get(p.getUniqueId());
                if (req == null || System.currentTimeMillis() - req.created() > getConfig().getLong("teleport.request-expiry-seconds", 60) * 1000) { requests.remove(p.getUniqueId()); send(p, "&cNo pending request."); break; }
                Player requester = Bukkit.getPlayer(req.target());
                if (requester == null) { requests.remove(p.getUniqueId()); send(p, "&cRequester is offline."); break; }
                if (c.equals("tpdeny")) { requests.remove(p.getUniqueId()); send(p, "&eRequest denied."); send(requester, "&cYour teleport request was denied."); break; }
                requests.remove(p.getUniqueId());
                if (req.here()) teleport(requester, p.getLocation(), "&aPlayer accepted your request.");
                else teleport(p, requester.getLocation(), "&aTeleport request accepted.");
            }
            case "back" -> { Location loc = previous.get(p.getUniqueId()); if (loc == null) send(p, "&cNo previous location."); else teleport(p, loc, "&aReturned to your previous location."); }
            default -> { return false; }
        }
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("home") && args.length == 1) {
            List<String> out = new ArrayList<>(List.of("rename", "delete"));
            if (sender instanceof Player p) out.addAll(homes.getOrDefault(p.getUniqueId(), Map.of()).keySet());
            return out.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        return List.of();
    }
}
