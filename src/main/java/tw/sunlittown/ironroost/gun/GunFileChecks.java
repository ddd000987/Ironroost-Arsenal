package tw.sunlittown.ironroost.gun;

import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.List;
import java.util.Map;

/** Warnings about the gun files that need the ammo kinds or the server's list of effects. */
final class GunFileChecks {

    private GunFileChecks() {
    }

    /**
     * An effect the server doesn't know (a misspelt name) would only fail quietly when the weapon is used: it is
     * warned about when the files are read. The weapon still loads; the effect is skipped when used.
     */
    static void warnUnknownEffects(Map<String, GunType> types, java.util.function.Predicate<String> known,
                                   List<String> found) {
        for (GunType t : types.values()) {
            InjectionSpec injection = InjectionSpec.of(t);
            if (injection.enabled()) {
                warnEffects(t, "injection.effects", injection.effects(), known, found);
            }
            tw.sunlittown.ironroost.gun.explode.ExplosionSpec blast = GunExplosions.explosion(t);
            if (blast.enabled()) {
                warnEffects(t, "explosion.effects", blast.effects(), known, found); // bomblets share these
                warnEffects(t, "explosion.sight.effects", blast.sight().effects(), known, found);
            }
        }
    }

    private static void warnEffects(GunType t, String path, List<EffectSpec> effects,
                                    java.util.function.Predicate<String> known, List<String> found) {
        for (EffectSpec fx : effects) {
            if (!known.test(fx.effect())) {
                found.add(tw.sunlittown.ironroost.config.ConfigProblems.format(t.file(), path, fx.effect(),
                        "is not an effect this server knows (misspelt?); it will be skipped when the weapon is used"));
            }
        }
    }

    /** An ammo kind worth more rounds than a gun's magazine (or one load step) holds can never be loaded into it. */
    static void warnAmmoTooBig(Map<String, GunType> types, AmmoCatalog ammo, List<String> found) {
        if (ammo == null) {
            return;
        }
        for (GunType t : types.values()) {
            ReloadSpec r = t.reload();
            int most = r.stepwise() ? r.roundsPerLoad() : r.magazine();
            for (String code : r.ammo()) {
                tw.sunlittown.ironroost.ammo.AmmoItem kind = ammo.get(code);
                long lot = kind == null ? 0 : AmmoLot.of(r, kind).rounds();
                if (lot > most) {
                    found.add(tw.sunlittown.ironroost.config.ConfigProblems.format(t.file(), "reload.ammo", code,
                            "one " + code + " item is worth " + lot + " rounds, more than "
                                    + (r.stepwise() ? "one load step (reload.rounds-per-load)" : "the magazine")
                                    + " holds, so this gun can never load it"));
                }
            }
        }
    }
}
