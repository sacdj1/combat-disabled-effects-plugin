package dev.sacdj.scde.menu;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.util.ChatInputManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Every vanilla potion effect as its own toggle - no chat-input add/remove
 * flow, since the full effect roster (40 as of 26.2) comfortably fits the
 * menu's usable slots. An enchanted (glinting) potion means that effect is
 * currently in combat.disabled-effects.types; a plain one means it's
 * allowed to work normally during combat. Click any entry to flip it. */
public final class DisabledEffectsMenu implements MenuScreen {

    private static final Color DEFAULT_POTION_COLOR = Color.fromRGB(0xF8, 0x18, 0xB8);

    private final ScdeConfig config;
    private final ChatInputManager chatInput;
    private final List<PotionEffectType> types;

    public DisabledEffectsMenu(ScdeConfig config, ChatInputManager chatInput) {
        this.config = config;
        this.chatInput = chatInput;
        this.types = new ArrayList<>();
        for (PotionEffectType type : Registry.EFFECT) {
            types.add(type);
        }
        types.sort(Comparator.comparing(type -> type.getKey().getKey()));
    }

    @Override
    public Inventory build(Player player) {
        ScdeMenuHolder holder = new ScdeMenuHolder(this);
        Inventory inv = Bukkit.createInventory(holder, 54, "Disabled Effects");
        for (int i = 0; i < 54; i++) {
            inv.setItem(i, MenuItems.filler());
        }
        inv.setItem(0, MenuItems.nav(Material.ARROW, "<- Back"));

        int slot = 9;
        for (PotionEffectType type : types) {
            if (slot >= 54) {
                break;
            }
            inv.setItem(slot, effectItem(type));
            slot++;
        }
        return inv;
    }

    @Override
    public void onClick(Player player, int slot, MenuManager manager) {
        if (slot == 0) {
            manager.open(player, new MainMenu(config, chatInput));
            return;
        }
        int index = slot - 9;
        if (index < 0 || index >= types.size()) {
            return;
        }
        String id = types.get(index).getKey().getKey();
        if (config.disabledEffectTypeIds().contains(id)) {
            config.removeDisabledEffectType(id);
        } else {
            config.addDisabledEffectType(id);
        }
        manager.open(player, new DisabledEffectsMenu(config, chatInput));
    }

    private ItemStack effectItem(PotionEffectType type) {
        String id = type.getKey().getKey();
        boolean disabled = config.disabledEffectTypeIds().contains(id);
        ItemStack item = new ItemStack(Material.POTION);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName((disabled ? ChatColor.GREEN : ChatColor.GRAY) + label(id)
                + ChatColor.DARK_GRAY + " [" + (disabled ? "DISABLED IN COMBAT" : "allowed") + "]");
        meta.setLore(List.of(ChatColor.DARK_GRAY + "Click to toggle."));
        meta.setEnchantmentGlintOverride(disabled);
        if (meta instanceof PotionMeta potionMeta) {
            Color color = type.getColor();
            potionMeta.setColor(color != null ? color : DEFAULT_POTION_COLOR);
        }
        item.setItemMeta(meta);
        return item;
    }

    private String label(String id) {
        String[] words = id.split("_");
        StringBuilder label = new StringBuilder();
        for (String word : words) {
            if (!word.isEmpty()) {
                label.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1)).append(' ');
            }
        }
        return label.toString().trim();
    }
}
