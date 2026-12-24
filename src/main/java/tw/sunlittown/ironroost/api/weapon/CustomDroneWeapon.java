package tw.sunlittown.ironroost.api.weapon;

/**
 * A drone weapon another plugin adds with {@link tw.sunlittown.ironroost.api.IronroostApi#registerDroneWeapon}. A
 * weapon file ({@code weapons/<file>.yml}) uses it with {@code behavior: <id>}, and drone types use that weapon as
 * usual. Ironroost-Arsenal picks the targets (enemies, by the same rules as its own weapons), pays for every action the
 * weapon reports with {@link WeaponShot#fired()}, wears the drone and handles its death; the weapon only acts.
 * Called on the main thread.
 */
public interface CustomDroneWeapon {

    /** The behavior id: lower case letters, digits, {@code _} or {@code -}; not one Ironroost-Arsenal already uses. */
    String id();

    /**
     * Acts once on {@link WeaponShot#targets()}: call {@link WeaponShot#fired()} once for each action that really
     * happened (it is paid for), and damage only through {@link WeaponShot#strike}. Returns how many were effective.
     */
    int fire(WeaponShot shot);
}
