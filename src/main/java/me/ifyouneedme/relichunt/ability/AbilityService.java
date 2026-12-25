package me.ifyouneedme.relichunt.ability;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.model.AbilityDefinition;
import me.ifyouneedme.relichunt.model.AbilityType;
import me.ifyouneedme.relichunt.model.EffectSpec;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.relic.InstanceRegistry;
import me.ifyouneedme.relichunt.relic.RelicItems;
import me.ifyouneedme.relichunt.relic.TradePolicy;
import me.ifyouneedme.relichunt.storage.InstanceRecord;
import me.ifyouneedme.relichunt.util.Effects;
import me.ifyouneedme.relichunt.util.Messages;
import me.ifyouneedme.relichunt.util.Text;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.Material;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Turns a right-click with an authentic relic into its ability. */
public final class AbilityService implements Listener {
    private final RelicHuntPlugin plugin;
    private final AbilityCoordinator coordinator;
    /** Players whose invisibility we granted and should lift on attack or quit, with its expiry. */
    private final Map<UUID, Long> veiled = new HashMap<>();
    private final Map<UUID, Boolean> breakOnAttack = new HashMap<>();

    public AbilityService(RelicHuntPlugin plugin, AbilityCoordinator coordinator) {
        this.plugin = plugin;
        this.coordinator = coordinator;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        var identity = plugin.items().identify(event.getItem());
        if (identity.isEmpty()) {
            return;
        }
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        boolean denied = event.useItemInHand() == Event.Result.DENY;
        // A relic is never "used" as its vanilla item.
        event.setUseItemInHand(Event.Result.DENY);
        if (block != null) {
            if (!player.isSneaking() && opensOnUse(block)) {
                return;
            }
            // Blocks such as pots and shelves would otherwise swallow the item.
            event.setUseInteractedBlock(Event.Result.DENY);
        }
        if (!denied && event.getHand() == EquipmentSlot.HAND && player.getGameMode() != GameMode.SPECTATOR) {
            use(player, identity.get());
        }
    }

    private static boolean opensOnUse(Block block) {
        Material type = block.getType();
        return block.getState(false) instanceof Container || Tag.DOORS.isTagged(type)
                || Tag.TRAPDOORS.isTagged(type) || Tag.FENCE_GATES.isTagged(type) || Tag.BUTTONS.isTagged(type)
                || type == Material.LEVER || type == Material.ENDER_CHEST || type == Material.CRAFTING_TABLE
                || type == Material.ENCHANTING_TABLE;
    }

    private void use(Player player, RelicItems.Identity identity) {
        if (plugin.players().require(player) == null) {
            return;
        }
        InstanceRegistry.Verdict verdict = plugin.registry().check(identity.instance(), identity.relic());
        if (verdict != InstanceRegistry.Verdict.VALID) {
            plugin.messages().send(player, "relic-invalid");
            plugin.guard().scan(player, false);
            return;
        }
        // Drop extra copies first; a copy held elsewhere removes this one.
        plugin.guard().scan(player, true);
        if (!plugin.guard().holds(player, identity.instance())) {
            return;
        }
        RelicDefinition relic = plugin.bundle().relics().get(identity.relic());
        AbilityDefinition ability = relic == null ? null : plugin.bundle().abilities().get(relic.ability());
        if (ability == null) {
            plugin.messages().send(player, "relic-inert");
            return;
        }
        InstanceRecord record = plugin.registry().get(identity.instance());
        if (!TradePolicy.mayHold(relic.trade(), record.issuedTo(), player.getUniqueId())) {
            plugin.messages().send(player, "relic-bound");
            return;
        }
        Block feet = player.getLocation().getBlock();
        ActivationContext context = new ActivationContext(player.getWorld().getName(), player.isSneaking(),
                player.isInWater(), ((Entity) player).isOnGround(),
                feet.getLightFromSky() == 0 && feet.getY() < player.getWorld().getSeaLevel(),
                player.getHealth(), player::hasPermission);
        ActivationResult result = coordinator.activate(ability, player.getUniqueId(), identity.instance(),
                context, System.currentTimeMillis());
        var name = Messages.styled("ability", ability.name());
        switch (result.status()) {
            case OK -> {
                Map<String, Long> started = result.started();
                plugin.storage().run(storage -> storage.saveCooldowns(started));
                perform(player, ability);
                plugin.messages().send(player, "ability-used", name);
            }
            case COOLDOWN -> plugin.messages().send(player, "ability-cooldown", name,
                    Messages.text("time", Text.duration(result.remainingMillis())));
            case NO_PERMISSION -> plugin.messages().send(player, "ability-no-permission");
            case WRONG_WORLD -> plugin.messages().send(player, "ability-wrong-world");
            case NEED_WATER -> plugin.messages().send(player, "ability-need-water");
            case NEED_SNEAK -> plugin.messages().send(player, "ability-need-sneak");
            case NEED_GROUND -> plugin.messages().send(player, "ability-need-ground");
            case NEED_UNDERGROUND -> plugin.messages().send(player, "ability-need-underground");
            case LOW_HEALTH -> plugin.messages().send(player, "ability-low-health");
        }
    }

    private void perform(Player player, AbilityDefinition ability) {
        boolean wasInvisible = player.hasPotionEffect(PotionEffectType.INVISIBILITY);
        int ticks = ability.durationSeconds() * 20;
        if (ticks > 0) {
            for (EffectSpec effect : ability.effects()) {
                PotionEffectType type = Registry.MOB_EFFECT.get(NamespacedKey.fromString(effect.type()));
                if (type != null) {
                    player.addPotionEffect(new PotionEffect(type, ticks, effect.amplifier(), false, true, true));
                }
            }
        }
        switch (ability.type()) {
            case DASH -> {
                if (!player.isInsideVehicle()) {
                    Vector direction = player.getLocation().getDirection().setY(0);
                    if (direction.lengthSquared() > 1.0e-4) {
                        direction.normalize();
                    }
                    player.setVelocity(direction.multiply(ability.setting("strength", 1.0))
                            .setY(ability.setting("vertical", 0.3)));
                }
            }
            case EMBER -> {
                double radius = ability.setting("radius", 4);
                int fire = (int) (ability.setting("fire-seconds", 3) * 20);
                // Hostile mobs only: never players, pets or villagers.
                for (Entity nearby : player.getNearbyEntities(radius, radius, radius)) {
                    if (nearby instanceof Enemy) {
                        nearby.setFireTicks(Math.max(nearby.getFireTicks(), fire));
                    }
                }
            }
            case SHADOW, POTION -> {
                // Entirely covered by the potion effects above.
            }
        }
        if (ability.type() == AbilityType.SHADOW && !wasInvisible && ticks > 0) {
            veiled.put(player.getUniqueId(), System.currentTimeMillis() + ability.durationSeconds() * 1000L);
            breakOnAttack.put(player.getUniqueId(), ability.setting("break-on-attack", 1) != 0);
        }
        Effects.particles(player, ability.particles(), plugin.bundle().settings().maxParticles());
        Effects.sound(player, ability.sound());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        Entity source = event.getDamager();
        if (source instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            source = shooter;
        }
        if (source instanceof Player player && breakOnAttack.getOrDefault(player.getUniqueId(), false)) {
            end(player);
        }
    }

    /** Lifts an invisibility this plugin granted, if it is still running. */
    public void end(Player player) {
        Long expires = veiled.remove(player.getUniqueId());
        breakOnAttack.remove(player.getUniqueId());
        if (expires != null && System.currentTimeMillis() < expires) {
            player.removePotionEffect(PotionEffectType.INVISIBILITY);
        }
    }
}
