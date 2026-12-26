package tw.sunlittown.turrets.rule;

/**
 * The rules for one turret type: config.yml's values with the type file's overrides applied.
 * {@code maxPerPlayer} of -1 means only the overall limit applies; {@code tiers} (by permission name, as in
 * config.yml {@code limits.tiers}) take its place for players who hold one.
 */
public record TypeRules(Peacekeeping peacekeeping, RulesConfig.OwnerOffline ownerOffline, double minDistance,
                        int maxPerPlayer, java.util.Map<String, Integer> tiers) {
}
