package me.ifyouneedme.relichunt.model;

public enum TimeCondition {
    ANY, DAY, NIGHT;

    /** @param worldTime ticks within the Minecraft day, 0-23999 */
    public boolean matches(long worldTime) {
        long time = Math.floorMod(worldTime, 24000L);
        boolean night = time >= 13000 && time < 23000;
        return switch (this) {
            case ANY -> true;
            case DAY -> !night;
            case NIGHT -> night;
        };
    }
}
