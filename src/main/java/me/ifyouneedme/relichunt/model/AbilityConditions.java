package me.ifyouneedme.relichunt.model;

import java.util.Set;

public record AbilityConditions(boolean sneaking, boolean inWater, boolean onGround, boolean underground,
                                double minHealth, Set<String> worlds) {
    public static final AbilityConditions NONE = new AbilityConditions(false, false, false, false, 0, Set.of());
}
