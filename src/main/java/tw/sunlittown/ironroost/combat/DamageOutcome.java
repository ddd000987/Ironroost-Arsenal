package tw.sunlittown.ironroost.combat;

/**
 * What became of one attempt to hurt something (plan section 3.2 {@code DamageGateway}). Asking the server to deal
 * damage doesn't mean it was dealt: another plugin may cancel it, or the server may skip it (invulnerability).
 */
public enum DamageOutcome {
    /** No damage was asked for (the hit was meant to do no damage, or a shield took all of it before). */
    NONE,
    /** Damage was dealt. */
    DEALT,
    /** Damage was dealt and the target died of it. */
    KILLED,
    /** The damage event was cancelled (a protection plugin, a game rule…). */
    CANCELLED,
    /** No damage event came back, so whether anything happened can't be told. */
    UNKNOWN;

    /** True if damage really reached the target. */
    public boolean landed() {
        return this == DEALT || this == KILLED;
    }

    /**
     * True if what the hit meant to do happened: damage landed, or none was meant. Effects that follow a hit
     * (slowness, knockback, commands, damage numbers) only follow these.
     */
    public boolean effective() {
        return this == NONE || landed();
    }
}
