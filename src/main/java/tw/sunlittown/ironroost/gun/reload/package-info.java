/**
 * Reloading (plan section 4, phase G03), rewritten from WeaponMechanics 4.3.1 ({@code weapon/reload},
 * {@code weapon/firearm}; MIT, see NOTICE) onto Ironroost-Arsenal's shared ammo kinds ({@code ammo.yml}). The reload itself runs
 * in {@link tw.sunlittown.ironroost.gun.GunReloading}; this package holds the parts that need no server: the gun's action
 * ({@link tw.sunlittown.ironroost.gun.reload.ActionSpec}), the order of a reload's steps
 * ({@link tw.sunlittown.ironroost.gun.reload.ReloadPlan}), a reload under way
 * ({@link tw.sunlittown.ironroost.gun.reload.ReloadJob}) and where the ammo comes from
 * ({@link tw.sunlittown.ironroost.gun.reload.AmmoPouch}).
 *
 * <p>The rule that holds everything together: <b>rounds are never created</b>. Items (or money) are taken before the
 * rounds they are worth go in, and every change that adds rounds is written to the gun item before memory counts it;
 * whatever goes wrong in between gives the items back. Shots only take rounds away.
 */
package tw.sunlittown.ironroost.gun.reload;
