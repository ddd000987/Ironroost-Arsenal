package tw.sunlittown.ironroost.gun;

/**
 * The {@code cancel:} section of a gun file: what holding the gun stops the base item doing (WeaponMechanics'
 * {@code Info.Cancel}, MIT, see NOTICE). Every key defaults to true.
 *
 * @param blockInteractions right-clicking a block (a door, a chest) with the gun doesn't use the block
 * @param breakBlocks the gun can't break blocks
 * @param swapHands the swap-hands key never moves the gun to the off hand, even when no gun action uses it
 *                  (the drone hotkey still gets the key first then)
 */
public record CancelSpec(boolean blockInteractions, boolean breakBlocks, boolean swapHands) {

    public static final CancelSpec ALL = new CancelSpec(true, true, true);

    static CancelSpec read(GunReader in) {
        return new CancelSpec(in.bool("cancel.block-interactions", true), in.bool("cancel.break-blocks", true),
                in.bool("cancel.swap-hands", true));
    }
}
