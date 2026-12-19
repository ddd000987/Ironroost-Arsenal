package tw.sunlittown.turrets.rule;

/**
 * The rules for one turret type: config.yml's values with the type file's overrides applied.
 * {@code maxPerPlayer} of -1 means only the overall limit applies.
 */
public record TypeRules(Peacekeeping peacekeeping, RulesConfig.OwnerOffline ownerOffline, double minDistance,
                        int maxPerPlayer) {
}
