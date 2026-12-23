package tw.sunlittown.ironroost.gun;

import tw.sunlittown.ironroost.ammo.AmmoItem;

/**
 * The smallest load of an ammo kind into a gun: exactly {@code items} ammo items give {@code rounds} rounds, when a
 * round of the magazine costs {@code reload.ammo-per-shot} items and an item is worth {@code kind.rounds()} rounds. A
 * reload only ever takes whole lots, so it never takes part of an item or loads part of a round.
 */
public record AmmoLot(long rounds, long items) {

    public static AmmoLot of(ReloadSpec gun, AmmoItem kind) {
        long a = kind.rounds();
        long b = gun.ammoPerShot();
        while (b != 0) {
            long rest = a % b;
            a = b;
            b = rest;
        }
        return new AmmoLot(kind.rounds() / a, gun.ammoPerShot() / a);
    }
}
