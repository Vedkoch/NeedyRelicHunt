package me.ifyouneedme.relichunt.model;

/** @param color RGB value, only used by DUST particles */
public record ParticleSpec(String type, int count, double radius, double speed, int color) {
}
