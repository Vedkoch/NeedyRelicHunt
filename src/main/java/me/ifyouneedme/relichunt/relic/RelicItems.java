package me.ifyouneedme.relichunt.relic;

import me.ifyouneedme.relichunt.config.ConfigBundle;
import me.ifyouneedme.relichunt.model.AbilityDefinition;
import me.ifyouneedme.relichunt.model.Rarity;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** Builds relic items and reads their identity tags. */
public final class RelicItems {
    /** An id that can never be issued, used for items whose instance tag is missing or garbled. */
    private static final UUID INVALID = new UUID(0, 0);

    public record Identity(UUID instance, String relic) {
    }

    private final NamespacedKey relicKey;
    private final NamespacedKey instanceKey;
    private final Supplier<ConfigBundle> config;

    public RelicItems(Plugin plugin, Supplier<ConfigBundle> config) {
        this.relicKey = new NamespacedKey(plugin, "relic");
        this.instanceKey = new NamespacedKey(plugin, "instance");
        this.config = config;
    }

    public ItemStack create(RelicDefinition relic, UUID instance) {
        ItemStack item = display(relic);
        item.editMeta(meta -> {
            meta.getPersistentDataContainer().set(relicKey, PersistentDataType.STRING, relic.id());
            meta.getPersistentDataContainer().set(instanceKey, PersistentDataType.STRING, instance.toString());
        });
        return item;
    }

    /** The relic's appearance without any identity; only suitable for menus. */
    public ItemStack display(RelicDefinition relic) {
        ItemStack item = new ItemStack(Material.matchMaterial(relic.material()));
        item.editMeta(meta -> {
            meta.displayName(Text.mm(relic.name()));
            meta.lore(lore(relic));
            meta.setMaxStackSize(1);
            if (relic.glow()) {
                meta.setEnchantmentGlintOverride(true);
            }
            if (relic.customModelData() != null) {
                CustomModelDataComponent data = meta.getCustomModelDataComponent();
                data.setFloats(List.of(relic.customModelData().floatValue()));
                meta.setCustomModelDataComponent(data);
            }
            if (!relic.itemModel().isEmpty()) {
                meta.setItemModel(NamespacedKey.fromString(relic.itemModel()));
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        return item;
    }

    private List<Component> lore(RelicDefinition relic) {
        ConfigBundle bundle = config.get();
        List<Component> lines = new ArrayList<>();
        relic.lore().forEach(line -> lines.add(Text.mm(line)));
        lines.add(Component.empty());
        Rarity rarity = bundle.rarities().get(relic.rarity());
        if (rarity != null) {
            lines.add(Text.mm(rarity.name()));
        }
        AbilityDefinition ability = bundle.abilities().get(relic.ability());
        if (ability != null) {
            lines.add(Component.text("Right-click: ", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false).append(Text.mm(ability.name())));
            lines.add(line(ability.description()));
            lines.add(line("Cooldown " + ability.cooldownSeconds() + "s, duration "
                    + ability.durationSeconds() + "s"));
        }
        if (relic.trade().bound()) {
            lines.add(line("Bound to its finder"));
        }
        return lines;
    }

    private static Component line(String text) {
        return Component.text(text, NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false);
    }

    public Optional<Identity> identify(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return Optional.empty();
        }
        var data = item.getPersistentDataContainer();
        String relic = data.get(relicKey, PersistentDataType.STRING);
        String raw = data.get(instanceKey, PersistentDataType.STRING);
        if (relic == null && raw == null) {
            return Optional.empty();
        }
        UUID instance = INVALID;
        if (raw != null) {
            try {
                instance = UUID.fromString(raw);
            } catch (IllegalArgumentException ignored) {
                // stays invalid
            }
        }
        return Optional.of(new Identity(instance, relic == null ? "" : relic));
    }
}
