package me.ifyouneedme.relichunt.util;

import me.ifyouneedme.relichunt.model.ParticleSpec;
import me.ifyouneedme.relichunt.model.SoundSpec;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

public final class Effects {
    private Effects() {
    }

    public static void particles(Player player, ParticleSpec spec, int cap) {
        if (spec == null || player.isInvisible() || Math.min(spec.count(), cap) <= 0) {
            return;
        }
        Location at = player.getLocation().add(0, 1, 0);
        int count = Math.min(spec.count(), cap);
        double r = spec.radius();
        Particle particle = Particle.valueOf(spec.type());
        if (particle.getDataType() == Particle.DustOptions.class) {
            player.getWorld().spawnParticle(particle, at, count, r, r, r, spec.speed(),
                    new Particle.DustOptions(Color.fromRGB(spec.color()), 1.0f));
        } else {
            player.getWorld().spawnParticle(particle, at, count, r, r, r, spec.speed());
        }
    }

    public static void sound(Player player, SoundSpec spec) {
        if (spec != null) {
            player.getWorld().playSound(player.getLocation(), spec.key(), spec.volume(), spec.pitch());
        }
    }
}
