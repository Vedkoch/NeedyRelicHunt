package me.ifyouneedme.relichunt.util;

import me.ifyouneedme.relichunt.config.Validator;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;

public final class BukkitValidator implements Validator {
    @Override
    public boolean isItemMaterial(String name) {
        Material material = Material.matchMaterial(name);
        return material != null && material.isItem() && !material.isAir();
    }

    @Override
    public boolean isParticle(String name) {
        try {
            Class<?> data = Particle.valueOf(name).getDataType();
            return data == Void.class || data == Particle.DustOptions.class;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public boolean isPotionEffect(String key) {
        NamespacedKey parsed = NamespacedKey.fromString(key);
        return parsed != null && Registry.MOB_EFFECT.get(parsed) != null;
    }
}
