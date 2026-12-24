/**
 * Hand-held guns (Ironroost-Arsenal 1.1.0), rewritten from WeaponMechanics 4.3.1 (MIT, see NOTICE).
 * <p>
 * {@link tw.sunlittown.ironroost.gun.GunsCore} is the entry point: gun types from {@code guns/*.yml}
 * ({@link tw.sunlittown.ironroost.gun.GunTypeLoader}), the key routing ({@link tw.sunlittown.ironroost.gun.GunKeys}),
 * each player's {@link tw.sunlittown.ironroost.gun.GunHolder}, gun item identity
 * ({@link tw.sunlittown.ironroost.gun.GunItemData}, {@link tw.sunlittown.ironroost.gun.GunIdentities}) and the server
 * port ({@link tw.sunlittown.ironroost.gun.GunPort}). The G00 probes are {@link tw.sunlittown.ironroost.gun.ViewRotation}
 * (plan risk R1) and {@link tw.sunlittown.ironroost.gun.ZoomMath} (R2).
 */
package tw.sunlittown.ironroost.gun;
