package me.mustik.cases;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class MustikCases extends JavaPlugin implements Listener {

    private static final List<String> TYPES = List.of("donate", "riliks", "resurse", "free", "afk");

    private File dataFile;
    private YamlConfiguration data;

    private static class Preview implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        getServer().getPluginManager().registerEvents(this, this);
    }

    private void saveData() {
        try {
            data.save(dataFile);
        } catch (IOException e) {
            getLogger().severe("Не удалось сохранить data.yml: " + e.getMessage());
        }
    }

    private String keyPath(String name, String type) {
        return "players." + name.toLowerCase(Locale.ROOT) + ".keys." + type;
    }

    private String blockId(Block b) {
        return b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private String caseAt(Block b) {
        return data.getString("blocks." + blockId(b));
    }

    private List<Map<?, ?>> rewards(String type) {
        if (type.equals("free")) return rewards("resurse");
        if (!type.equals("afk")) return getConfig().getMapList("cases." + type);
        List<Map<?, ?>> all = new ArrayList<>();
        for (String t : List.of("donate", "riliks", "resurse")) all.addAll(rewards(t));
        return all;
    }

    private int weight(Map<?, ?> reward) {
        return reward.get("weight") instanceof Number n ? Math.max(0, n.intValue()) : 0;
    }

    private void msg(CommandSender to, String text, NamedTextColor color) {
        to.sendMessage(Component.text("[Case] " + text, color));
    }

    // ---------- команды ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("free")) {
            if (sender instanceof Player p) claimFree(p);
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("keys") && sender instanceof Player p) {
            for (String type : TYPES) msg(p, type + ": " + data.getInt(keyPath(p.getName(), type)), NamedTextColor.YELLOW);
            return true;
        }
        if (!sender.isOp()) {
            msg(sender, "Твои ключи: /case keys", NamedTextColor.RED);
            return true;
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("give")) {
            String type = args[2].toLowerCase(Locale.ROOT);
            if (!args[1].matches("[A-Za-z0-9_]{1,16}") || !TYPES.contains(type) || !args[3].matches("\\d{1,4}")) return false;
            String path = keyPath(args[1], type);
            data.set(path, data.getInt(path) + Integer.parseInt(args[3]));
            saveData();
            msg(sender, "Ключи выданы.", NamedTextColor.GREEN);
            return true;
        }
        if (!(sender instanceof Player p) || args.length == 0) return false;
        Block b = p.getTargetBlockExact(6);
        if (b == null) {
            msg(p, "Смотри на блок.", NamedTextColor.RED);
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("set") && TYPES.contains(args[1].toLowerCase(Locale.ROOT))) {
            data.set("blocks." + blockId(b), args[1].toLowerCase(Locale.ROOT));
            saveData();
            msg(p, "Кейс " + args[1] + " поставлен.", NamedTextColor.GREEN);
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("remove")) {
            data.set("blocks." + blockId(b), null);
            saveData();
            msg(p, "Кейс убран.", NamedTextColor.GREEN);
            return true;
        }
        return false;
    }

    private void claimFree(Player p) {
        String next = "players." + p.getName().toLowerCase(Locale.ROOT) + ".free-next";
        long now = System.currentTimeMillis();
        long left = data.getLong(next) - now;
        if (left > 0) {
            long minutes = left / 60_000 + 1;
            msg(p, "Следующий ключ через " + minutes / 60 + " ч " + minutes % 60 + " мин.", NamedTextColor.RED);
            return;
        }
        String path = keyPath(p.getName(), "free");
        data.set(path, data.getInt(path) + 1);
        data.set(next, now + 86_400_000L);
        saveData();
        msg(p, "Ты получил ключ от фри кейса!", NamedTextColor.GREEN);
    }

    // ---------- открытие ----------

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null) return;
        String type = caseAt(b);
        if (type == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() == Action.LEFT_CLICK_BLOCK) preview(e.getPlayer(), type);
        else open(e.getPlayer(), type);
    }

    private void open(Player p, String type) {
        String path = keyPath(p.getName(), type);
        int keys = data.getInt(path);
        if (keys < 1) {
            msg(p, "Нет ключей от кейса " + type + ". Левый клик покажет призы.", NamedTextColor.RED);
            return;
        }
        List<Map<?, ?>> rewards = rewards(type);
        int total = rewards.stream().mapToInt(this::weight).sum();
        if (total <= 0) {
            msg(p, "Кейс пуст, проверь config.yml.", NamedTextColor.RED);
            return;
        }
        int roll = ThreadLocalRandom.current().nextInt(total);
        Map<?, ?> won = null;
        for (Map<?, ?> reward : rewards) {
            roll -= weight(reward);
            if (roll < 0) {
                won = reward;
                break;
            }
        }

        String commandLine = won.get("command") instanceof String c ? c.replace("%player%", p.getName()) : null;
        ItemStack stack = null;
        if (won.get("item") instanceof String line) {
            String[] parts = line.split(":");
            Material m = Material.matchMaterial(parts[0]);
            if (m != null && parts.length == 2 && parts[1].matches("[1-9]\\d{0,2}")) {
                stack = new ItemStack(m, Integer.parseInt(parts[1]));
            }
        }
        // ключ не тратится, если приз выдать нечем
        if (stack == null && (commandLine == null || Bukkit.getPluginCommand(commandLine.split(" ")[0]) == null)) {
            msg(p, "Приз сейчас выдать нельзя, ключ сохранён. Сообщи админу.", NamedTextColor.RED);
            return;
        }

        data.set(path, keys - 1);
        saveData();
        if (stack != null) {
            p.getInventory().addItem(stack).values()
                    .forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
        } else {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), commandLine);
        }
        Bukkit.broadcast(Component.text("[Case] " + p.getName() + " выбил из кейса " + type + ": "
                + won.get("name"), NamedTextColor.LIGHT_PURPLE));
    }

    private void preview(Player p, String type) {
        List<Map<?, ?>> rewards = rewards(type);
        int total = Math.max(1, rewards.stream().mapToInt(this::weight).sum());
        Preview holder = new Preview();
        holder.inventory = Bukkit.createInventory(holder, 27, Component.text("Призы: " + type));
        for (int i = 0; i < Math.min(27, rewards.size()); i++) {
            Map<?, ?> reward = rewards.get(i);
            Material icon = Material.matchMaterial(String.valueOf(reward.get("icon")));
            ItemStack item = new ItemStack(icon == null ? Material.CHEST : icon);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(Component.text(String.valueOf(reward.get("name")), NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text(String.format(Locale.ROOT, "Шанс: %.1f%%",
                    weight(reward) * 100.0 / total), NamedTextColor.GRAY)));
            item.setItemMeta(meta);
            holder.inventory.setItem(i, item);
        }
        p.openInventory(holder.inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getInventory().getHolder() instanceof Preview) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Preview) e.setCancelled(true);
    }

    // ---------- защита блоков ----------

    private boolean isCase(Block b) { return caseAt(b) != null; }

    @EventHandler
    public void onBreak(BlockBreakEvent e) { if (isCase(e.getBlock())) e.setCancelled(true); }

    @EventHandler
    public void onExplode(EntityExplodeEvent e) { e.blockList().removeIf(this::isCase); }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent e) { e.blockList().removeIf(this::isCase); }

    @EventHandler
    public void onPush(BlockPistonExtendEvent e) { if (e.getBlocks().stream().anyMatch(this::isCase)) e.setCancelled(true); }

    @EventHandler
    public void onPull(BlockPistonRetractEvent e) { if (e.getBlocks().stream().anyMatch(this::isCase)) e.setCancelled(true); }

    @EventHandler
    public void onEntityChange(EntityChangeBlockEvent e) { if (isCase(e.getBlock())) e.setCancelled(true); }
}
