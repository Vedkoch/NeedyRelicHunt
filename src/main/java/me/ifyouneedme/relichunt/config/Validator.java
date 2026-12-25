package me.ifyouneedme.relichunt.config;

/** Platform lookups, abstracted so configuration parsing can be tested without a server. */
public interface Validator {
    boolean isItemMaterial(String name);

    /** True for particles that need no data, or DUST. */
    boolean isParticle(String name);

    boolean isPotionEffect(String key);
}
