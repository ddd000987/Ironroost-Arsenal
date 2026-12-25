package tw.sunlittown.ironroost.gun;

import tw.sunlittown.ironroost.gun.reload.ActionSpec;
import tw.sunlittown.ironroost.gun.reload.ActionType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The {@code reload:} section of a gun file, with its {@code action:} (plan 4, 6.2). G01 read the magazine size and the
 * ammo kinds; G03 added the rest. The keys ({@code reload.trigger}, {@code reload.ammo-trigger}) are in {@link GunKeys}.
 * Rewritten from WeaponMechanics' {@code Reload} and {@code Firearm_Action} settings (MIT, see NOTICE).
 *
 * @param magazine      rounds a full magazine holds
 * @param ammo          the ammo.yml codes this gun loads, the first being the one a new gun starts with, in the order
 *                      the switch-ammo key goes through them; empty for a gun loaded with money or with nothing
 * @param moneyPerRound the price of a round for a gun loaded with money ({@code ammo: money}); 0 otherwise
 * @param durationTicks ticks a reload takes; for a gun with {@code roundsPerLoad}, ticks each load step takes
 * @param roundsPerLoad 0 = the whole magazine at once; above 0 = that many rounds a step, step after step, and shooting
 *                      stops it (WeaponMechanics' {@code Ammo_Per_Reload}: shotguns loaded shell by shell)
 * @param action        how the gun's action opens and closes ({@code action:})
 * @param ammoPerShot   ammo items one round of the magazine costs ({@code reload.ammo-per-shot})
 * @param mixAmmo       rounds of every kind in {@code ammo} may share the magazine ({@code reload.mix-ammo})
 */
public record ReloadSpec(int magazine, List<String> ammo, double moneyPerRound, int durationTicks, int roundsPerLoad,
                         ActionSpec action, int ammoPerShot, boolean mixAmmo) {

    public ReloadSpec(int magazine, List<String> ammo, double moneyPerRound, int durationTicks, int roundsPerLoad,
                      ActionSpec action, int ammoPerShot) {
        this(magazine, ammo, moneyPerRound, durationTicks, roundsPerLoad, action, ammoPerShot, false);
    }

    public static final int MAX_MAGAZINE = 10_000;
    public static final int MAX_AMMO_PER_SHOT = 64;
    /** The longest reload or action step: one minute. */
    public static final int MAX_TICKS = 20 * 60;
    /** The highest price of a round. */
    public static final double MAX_PRICE = 1_000_000_000d;

    public ReloadSpec {
        ammo = List.copyOf(ammo);
        if (action == null) {
            action = ActionSpec.NONE;
        }
        if (moneyPerRound < 0 || Double.isNaN(moneyPerRound)) {
            throw new IllegalArgumentException("moneyPerRound can't be negative: " + moneyPerRound);
        }
        if (moneyPerRound > 0 && !ammo.isEmpty()) {
            throw new IllegalArgumentException("a gun loads ammo items or money, not both");
        }
        if (durationTicks < 0 || roundsPerLoad < 0) {
            throw new IllegalArgumentException("ticks and rounds per load can't be negative");
        }
        if (ammoPerShot < 1 || ammoPerShot > MAX_AMMO_PER_SHOT) {
            throw new IllegalArgumentException("ammoPerShot must be from 1 to " + MAX_AMMO_PER_SHOT + ": " + ammoPerShot);
        }
    }

    /** A gun as G01 read it: whole-magazine reloads of two seconds, no action. */
    public ReloadSpec(int magazine, List<String> ammo) {
        this(magazine, ammo, 0, 40, 0, ActionSpec.NONE, 1);
    }

    /** True for a gun loaded with ammo items. */
    public boolean needsAmmo() {
        return !ammo.isEmpty();
    }

    /** True for a gun loaded with money (Vault). */
    public boolean money() {
        return moneyPerRound > 0;
    }

    /** True for a gun that loads for free ({@code ammo: none}). */
    public boolean free() {
        return !needsAmmo() && !money();
    }

    /** True for a gun that loads a few rounds a step, which shooting can stop. */
    public boolean stepwise() {
        return roundsPerLoad > 0;
    }

    /** The ammo kind a new gun starts with ("" for none). */
    public String firstAmmo() {
        return ammo.isEmpty() ? "" : ammo.getFirst();
    }

    static ReloadSpec read(GunReader in, java.util.function.Predicate<String> ammoKnown) {
        int magazine = in.integer("reload.magazine", 30, 1, MAX_MAGAZINE);
        List<String> ammo = new ArrayList<>();
        List<String> listed = in.strings("reload.ammo");
        boolean alone = listed.size() == 1;
        boolean none = alone && listed.getFirst().trim().equalsIgnoreCase("none");
        boolean money = alone && listed.getFirst().trim().equalsIgnoreCase("money");
        double price = 0;
        if (money) {
            price = in.number("reload.money-per-round", 0, 0, MAX_PRICE);
            if (!(price > 0)) {
                // never read as free: a gun meant to cost money must not load for nothing
                in.error("reload.money-per-round", in.value("reload.money-per-round"),
                        "must be above 0 for a gun with ammo: money (the price of one round, paid through Vault)");
                price = 0;
            }
        } else if (!none) {
            for (String s : listed) {
                String code = s.trim().toLowerCase(Locale.ROOT);
                if (code.equals("none") || code.equals("money")) {
                    in.warn("reload.ammo", s, "can only be used alone; skipped");
                } else if (!ammo.contains(code)) {
                    if (!ammoKnown.test(code)) {
                        // kept in the list all the same: the gun then has nothing to load it with until ammo.yml has
                        // the kind, and is never read as a gun that loads for free (at start the files are used even
                        // with errors in them)
                        in.error("reload.ammo", s, "is not an ammo kind in ammo.yml items (add it there, or fix the name)");
                    }
                    ammo.add(code);
                }
            }
        }
        int duration = in.integer("reload.duration-ticks", 40, 0, MAX_TICKS);
        int perLoad = in.integer("reload.rounds-per-load", 0, 0, magazine);
        int perShot = in.integer("reload.ammo-per-shot", 1, 1, MAX_AMMO_PER_SHOT);
        return new ReloadSpec(magazine, ammo, price, duration, perLoad, readAction(in), perShot,
                in.bool("reload.mix-ammo", false));
    }

    private static ActionSpec readAction(GunReader in) {
        String raw = in.string("action.type", "none");
        ActionType type = ActionType.parse(raw);
        if (type == null) {
            in.warn("action.type", raw, "must be none, slide, pump, lever or revolver; using none");
            type = ActionType.NONE;
        }
        if (type == ActionType.NONE) {
            return ActionSpec.NONE;
        }
        int open = in.integer("action.open-ticks", 8, 0, MAX_TICKS);
        int close = in.integer("action.close-ticks", 8, 0, MAX_TICKS);
        int frequency = in.integer("action.frequency", 1, 1, 100);
        return new ActionSpec(type, open, close, frequency);
    }
}
