package tw.sunlittown.ironroost.gun;

/**
 * One tick's look at how a player moves, for the situations of their actions (WeaponMechanics' {@code MoveTask},
 * MIT, see NOTICE). The {@link GunPort} reads it from the server; {@link GunHolder#moved} keeps the state.
 *
 * @param swimming swimming, or the player's head is in water or a waterlogged block (and not riding)
 * @param airborne neither the block at the feet nor the one below has a hit box (and neither is a liquid)
 */
public record Motion(double x, double y, double z, boolean swimming, boolean airborne) {
}
