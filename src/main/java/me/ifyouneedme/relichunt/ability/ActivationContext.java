package me.ifyouneedme.relichunt.ability;

import java.util.function.Predicate;

public record ActivationContext(String world, boolean sneaking, boolean inWater, boolean onGround,
                                boolean underground, double health, Predicate<String> permission) {
}
