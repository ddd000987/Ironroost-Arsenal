package tw.sunlittown.ironroost.gun;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The {@code reload:} section of a gun file. G01 reads the magazine size and the ammo kinds; G03 adds the reload time,
 * one-at-a-time loading and the rest (in this record and its {@link #read}). The keys ({@code reload.trigger},
 * {@code reload.ammo-trigger}) are in {@link GunKeys}.
 *
 * @param magazine rounds a full magazine holds
 * @param ammo the ammo.yml codes this gun loads, the first being the one a new gun starts with; empty for a gun that
 *             needs no ammo ({@code ammo: none})
 */
public record ReloadSpec(int magazine, List<String> ammo) {

    public static final int MAX_MAGAZINE = 10_000;

    public ReloadSpec {
        ammo = List.copyOf(ammo);
    }

    public boolean needsAmmo() {
        return !ammo.isEmpty();
    }

    /** The ammo kind a new gun starts with ("" for none). */
    public String firstAmmo() {
        return ammo.isEmpty() ? "" : ammo.getFirst();
    }

    static ReloadSpec read(GunReader in, java.util.function.Predicate<String> ammoKnown) {
        int magazine = in.integer("reload.magazine", 30, 1, MAX_MAGAZINE);
        List<String> ammo = new ArrayList<>();
        List<String> listed = in.strings("reload.ammo");
        boolean none = listed.size() == 1 && listed.getFirst().trim().equalsIgnoreCase("none");
        if (!none) {
            for (String s : listed) {
                String code = s.trim().toLowerCase(Locale.ROOT);
                if (code.equals("none")) {
                    in.warn("reload.ammo", s, "can only be used alone; skipped");
                } else if (!ammoKnown.test(code)) {
                    in.error("reload.ammo", s, "is not an ammo kind in ammo.yml items (add it there, or fix the name)");
                } else if (!ammo.contains(code)) {
                    ammo.add(code);
                }
            }
        }
        return new ReloadSpec(magazine, ammo);
    }
}
