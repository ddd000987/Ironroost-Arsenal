package tw.sunlittown.ironroost.text;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.drone.DroneType;
import tw.sunlittown.ironroost.gun.FireMode;
import tw.sunlittown.ironroost.gun.GunType;
import tw.sunlittown.ironroost.gun.GunsCore;
import tw.sunlittown.ironroost.gun.InjectionSpec;
import tw.sunlittown.ironroost.gun.MeleeSpec;
import tw.sunlittown.ironroost.gun.ShootSpec;
import tw.sunlittown.ironroost.gun.damage.DamageRules;
import tw.sunlittown.ironroost.gun.damage.DamageSpec;
import tw.sunlittown.ironroost.gun.damage.HitZone;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.ironroost.gun.shoot.FireSpec;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.StatValues;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.combat.FreezeAttack;
import tw.sunlittown.turrets.combat.HealingAttack;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Pure builders for gun, turret and drone descriptions: flavour lines (from the type's own {@code lore:} or the
 * language file) followed by a blank line and a live stat block read from the loaded config.
 */
public final class UnitDescriptions {

    private UnitDescriptions() {
    }

    // ------------------------------------------------------------------ guns

    /** Flavour lines of a gun: its own {@code item.lore} if set, else {@code gun-types.<id>.lore}. */
    public static List<Component> gunFlavour(GunType type, Lang lang) {
        if (type.settings().contains("item.lore")) {
            List<Component> out = new ArrayList<>();
            for (String line : type.item().lore()) {
                out.add(Lang.noItalic(Lang.parse(line)));
            }
            return out;
        }
        return lang == null ? List.of() : lang.itemList("gun-types." + type.id() + ".lore");
    }

    /**
     * Full description of a gun. Pass {@code currentDurability} for an actual gun item (shows {@code current / max}),
     * or {@code null} for the shop (shows {@code max}). {@code maxDurability} 0 = it doesn't wear: no line.
     */
    public static List<Component> gun(GunType type, Integer currentDurability, int maxDurability, DamageRules damageRules, Lang lang,
                                      Function<String, Component> ammoName) {
        if (lang == null) {
            return gunFlavour(type, null);
        }
        List<Component> flavour = gunFlavour(type, lang);
        List<Component> stats = gunStats(type, currentDurability, maxDurability, damageRules, lang, ammoName);
        return join(flavour, stats);
    }

    static List<Component> gunStats(GunType type, Integer currentDurability, int maxDurability,
                                    DamageRules damageRules, Lang lang,
                                    Function<String, Component> ammoName) {
        List<Component> out = new ArrayList<>();
        DamageRules rules = damageRules == null ? DamageRules.DEFAULTS : damageRules;
        DamageSpec dmg = type.part(DamageSpec.class);
        if (dmg == null) {
            dmg = DamageSpec.DEFAULTS;
        }
        ExplosionSpec exp = type.part(ExplosionSpec.class);
        if (exp == null) {
            exp = ExplosionSpec.NONE;
        }
        InjectionSpec inj = InjectionSpec.of(type);
        MeleeSpec melee = MeleeSpec.of(type);
        boolean consumed = GunsCore.consumed(type);

        if (inj.enabled()) {
            if (inj.heal() > 0) {
                out.add(lang.item("unit-stats.heal", "amount", fmt(inj.heal())));
            }
        } else if (melee.enabled()) {
            addMeleeStats(out, type, melee, dmg, rules, lang);
        } else if (consumed) {
            addThrownStats(out, dmg, exp, lang);
        } else {
            addFirearmStats(out, type, dmg, exp, rules, lang, ammoName);
        }

        int max = maxDurability;
        if (max > 0 && !consumed) {
            if (currentDurability != null) {
                int cur = Math.max(0, Math.min(max, currentDurability));
                out.add(lang.item("unit-stats.durability-item", "current", cur, "max", max));
            } else {
                out.add(lang.item("unit-stats.durability-shop", "max", max));
            }
        }
        return out;
    }

    private static void addMeleeStats(List<Component> out, GunType type, MeleeSpec melee, DamageSpec dmg, DamageRules rules,
                                      Lang lang) {
        addGunDamage(out, dmg.base(), 1, rules.zone(dmg, HitZone.HEAD), true, lang);
        if (melee.range() > 0) {
            out.add(lang.item("unit-stats.range", "range", fmt(melee.range())));
        }
        int delay = type.shoot().fire().delayTicks();
        if (delay > 0) {
            out.add(lang.item("unit-stats.fire-rate", "rate", fmtRate(20.0 / delay)));
        }
    }

    private static void addThrownStats(List<Component> out, DamageSpec dmg, ExplosionSpec exp, Lang lang) {
        double base = exp.enabled() && exp.damage() > 0 ? exp.damage() : dmg.base();
        if (base > 0) {
            out.add(lang.item("unit-stats.damage", "damage", fmt(base)));
        }
        if (exp.enabled() && exp.shape().maxDistance() > 0) {
            out.add(lang.item("unit-stats.radius", "radius", fmt(exp.shape().maxDistance())));
        }
        if (exp.enabled()
                && exp.detonation().triggers().contains(ExplosionSpec.Trigger.SPAWN)
                && exp.detonation().delayTicks() > 0) {
            out.add(lang.item("unit-stats.fuse", "seconds", fmt(exp.detonation().delayTicks() / 20.0)));
        }
    }

    private static void addFirearmStats(List<Component> out, GunType type, DamageSpec dmg, ExplosionSpec exp,
                                        DamageRules rules, Lang lang, Function<String, Component> ammoName) {
        double base = dmg.base() > 0 ? dmg.base() : (exp.enabled() ? exp.damage() : 0);
        addGunDamage(out, base, type.shoot().fire().projectilesPerShot(),
                rules.zone(dmg, HitZone.HEAD), !exp.enabled(), lang);
        if (exp.enabled() && exp.shape().maxDistance() > 0) {
            out.add(lang.item("unit-stats.radius", "radius", fmt(exp.shape().maxDistance())));
        }
        double sps = gunShotsPerSecond(type.shoot());
        if (sps > 0) {
            out.add(lang.item("unit-stats.fire-rate", "rate", fmtRate(sps)));
        }
        if (type.reload().magazine() > 0) {
            out.add(lang.item("unit-stats.magazine", "size", type.reload().magazine()));
        }
        if (type.reload().needsAmmo()) {
            Component joined = joinAmmo(type.reload().ammo(), lang, ammoName);
            int perShot = type.reload().ammoPerShot();
            if (perShot > 1) {
                out.add(lang.item("unit-stats.ammo-per-shot", "ammo", joined, "count", perShot));
            } else {
                out.add(lang.item("unit-stats.ammo", "ammo", joined));
            }
        }
    }

    private static void addGunDamage(List<Component> out, double base, int pellets, double headMult,
                                     boolean showHead, Lang lang) {
        if (base <= 0) {
            return;
        }
        String dmgText = pellets > 1 ? pellets + " x " + fmt(base) : fmt(base);
        if (showHead && headMult > 0 && Math.abs(headMult - 1.0) > 1e-6) {
            out.add(lang.item("unit-stats.damage-head", "damage", dmgText, "head", fmt(headMult)));
        } else {
            out.add(lang.item("unit-stats.damage", "damage", dmgText));
        }
    }

    private static double gunShotsPerSecond(ShootSpec shoot) {
        FireSpec f = shoot.fire();
        if (shoot.modes().contains(FireMode.AUTO)) {
            return f.shotsPerSecond();
        }
        if (shoot.modes().contains(FireMode.BURST) && f.burstShots() > 1) {
            int cycle = (f.burstShots() - 1) * f.burstTicks() + f.delayTicks();
            return cycle > 0 ? 20.0 * f.burstShots() / cycle : 0;
        }
        return f.delayTicks() > 0 ? 20.0 / f.delayTicks() : 0;
    }

    // ------------------------------------------------------------------ turrets

    /** Full description of a turret at {@code level} (level 1 in the shop, or the item's stored level). */
    public static List<Component> turret(TurretType type, int level, AmmoRules ammoRules, AmmoCatalog catalog,
                                         Lang lang, Function<String, Component> ammoName) {
        if (lang == null) {
            return List.of();
        }
        List<Component> flavour = lang.typeLore(type);
        List<Component> stats = turretStats(type, level, ammoRules, catalog, lang, ammoName);
        return join(flavour, stats);
    }

    static List<Component> turretStats(TurretType type, int level, AmmoRules ammoRules, AmmoCatalog catalog,
                                       Lang lang, Function<String, Component> ammoName) {
        List<Component> out = new ArrayList<>();
        LevelStats st = type.stats(level);
        String attack = type.attack() == null ? "" : type.attack();

        if ("healing".equals(attack)) {
            double heal = st.extra("heal", 0);
            if (heal > 0) {
                addHealLines(out, heal, heal, st.cooldownTicks(), HealingAttack.radius(type, st), lang);
            }
        } else if ("freeze".equals(attack)) {
            if (st.damage() > 0) {
                out.add(lang.item("unit-stats.damage", "damage", fmt(st.damage())));
            }
            double sec = st.extra("slow-seconds", 0);
            int amp = (int) st.extra("slow-amplifier", 0);
            if (sec > 0) {
                out.add(lang.item("unit-stats.slowness", "level", amp + 1, "seconds", fmt(sec)));
            }
            double radius = FreezeAttack.radius(st);
            if (radius > 0) {
                out.add(lang.item("unit-stats.freeze-radius", "radius", fmt(radius)));
            }
        } else {
            String dmgText = formatRange(st.damage(), st.extra("damage-max", st.damage()),
                    st.extra("bonus-roll-chance", 0));
            if (!dmgText.isEmpty()) {
                out.add(lang.item("unit-stats.damage", "damage", dmgText));
            }
        }

        if (st.range() > 0) {
            out.add(lang.item("unit-stats.range", "range", fmt(st.range())));
        }
        if (!"healing".equals(attack)) { // a beam is always on
            addCooldownLine(out, st.cooldownTicks(), lang);
        }
        addUnitAmmoLine(out, ammoRules, catalog, lang, ammoName);
        double hp = st.extra("health", 0);
        if (hp > 0) {
            out.add(lang.item("unit-stats.health", "health", fmt(hp)));
        }
        return out;
    }

    /** What a healing beam gives back each second, and how wide its circle is. */
    private static void addHealLines(List<Component> out, double least, double most, int cooldown, double radius, Lang lang) {
        double times = 20.0 / Math.max(1, cooldown);
        out.add(lang.item("unit-stats.heal-rate", "amount", formatRange(least * times, most * times, 0)));
        if (radius > 0) {
            out.add(lang.item("unit-stats.heal-radius", "radius", fmt(radius)));
        }
    }

    // ------------------------------------------------------------------ drones

    /** Flavour lines of a drone: its own {@code lore:} if set, else {@code drone-types.<id>.lore}. */
    public static List<Component> droneFlavour(DroneType type, Lang lang) {
        ConfigurationSection s = type.def().settings();
        if (s != null && s.contains("lore")) {
            List<Component> out = new ArrayList<>();
            if (s.isList("lore")) {
                for (String line : s.getStringList("lore")) {
                    out.add(Lang.noItalic(Lang.parse(line)));
                }
            } else {
                String single = s.getString("lore");
                if (single != null && !single.isEmpty()) {
                    out.add(Lang.noItalic(Lang.parse(single)));
                }
            }
            return out;
        }
        return lang == null ? List.of() : lang.itemList("drone-types." + type.id() + ".lore");
    }

    /** Full description of a drone at {@code stats} (level 1 in the shop, or the drone's current level). */
    public static List<Component> drone(DroneType type, ResolvedStats stats, AmmoRules ammoRules, AmmoCatalog catalog,
                                        Lang lang, Function<String, Component> ammoName) {
        if (lang == null) {
            return droneFlavour(type, null);
        }
        List<Component> flavour = droneFlavour(type, lang);
        List<Component> statLines = droneStats(stats, ammoRules, catalog, lang, ammoName);
        if (stats != null && !type.stationary()) {
            statLines.add(lang.item("unit-stats.flight-speed", "speed", fmt(type.speed(stats))));
        }
        return join(flavour, statLines);
    }

    static List<Component> droneStats(ResolvedStats stats, AmmoRules ammoRules, AmmoCatalog catalog,
                                      Lang lang, Function<String, Component> ammoName) {
        List<Component> out = new ArrayList<>();
        if (stats == null) {
            return out;
        }
        StatValues v = stats.values();
        String behavior = stats.behavior() == null ? "" : stats.behavior();

        if ("healing".equals(behavior)) {
            double heal = v.extra("heal", 0);
            double most = heal > 0 ? heal : v.damageMax();
            if (most > 0) {
                addHealLines(out, heal > 0 ? heal : v.damage(), most, stats.cooldownTicks(), v.extra("heal-radius", 0), lang);
            }
        } else if ("shield".equals(behavior)) {
            if (v.extra("shield-seconds", 0) > 0) {
                out.add(lang.item("unit-stats.shield", "hearts", fmt(v.extra("absorption-level", 0) * 2),
                        "seconds", fmt(v.extra("shield-seconds", 0))));
            }
            if (v.extra("shield-radius", 0) > 0) {
                out.add(lang.item("unit-stats.shield-radius", "radius", fmt(v.extra("shield-radius", 0))));
            }
            if (stats.cooldownTicks() > 0) {
                out.add(lang.item("unit-stats.shield-cooldown", "seconds", fmt(stats.cooldownTicks() / 20.0)));
            }
        } else {
            String text = formatRange(v.damage(), v.damageMax(), v.bonusRollChance());
            if (!text.isEmpty()) {
                out.add(lang.item("unit-stats.damage", "damage", text));
            }
        }

        if (v.range() > 0) {
            out.add(lang.item("shield".equals(behavior) ? "unit-stats.shield-range" : "unit-stats.range", "range", fmt(v.range())));
        }

        AmmoRules effectiveRules = ammoRules;
        if (effectiveRules != null) {
            Double levelPerShot = v.extra().get("rounds-per-shot");
            if (levelPerShot != null && levelPerShot >= 1 && Math.round(levelPerShot) != effectiveRules.roundsPerShot()) {
                effectiveRules = new AmmoRules(effectiveRules.required(), effectiveRules.order(),
                        effectiveRules.acceptAll(), Math.round(levelPerShot), effectiveRules.startingAmmo());
            }
            addUnitAmmoLine(out, effectiveRules, catalog, lang, ammoName);
        }

        double hp = stats.health(0);
        if (hp > 0) {
            out.add(lang.item("unit-stats.health", "health", fmt(hp)));
        }
        return out;
    }

    // ------------------------------------------------------------------ shared helpers

    private static List<Component> join(List<Component> flavour, List<Component> stats) {
        if (flavour.isEmpty()) {
            return List.copyOf(stats);
        }
        if (stats.isEmpty()) {
            return List.copyOf(flavour);
        }
        List<Component> out = new ArrayList<>(flavour.size() + 1 + stats.size());
        out.addAll(flavour);
        out.add(Component.empty());
        out.addAll(stats);
        return out;
    }

    private static void addCooldownLine(List<Component> out, int cooldownTicks, Lang lang) {
        if (cooldownTicks <= 0) {
            return;
        }
        if (cooldownTicks <= 20) {
            out.add(lang.item("unit-stats.fire-rate", "rate", fmtRate(20.0 / cooldownTicks)));
        } else {
            out.add(lang.item("unit-stats.fire-interval", "seconds", fmt(cooldownTicks / 20.0)));
        }
    }

    private static void addUnitAmmoLine(List<Component> out, AmmoRules rules, AmmoCatalog catalog,
                                        Lang lang, Function<String, Component> ammoName) {
        if (rules == null || !rules.required()) {
            return;
        }
        Component ammoText;
        if (rules.acceptAll()) {
            ammoText = lang.get("unit-stats.ammo-any");
        } else {
            List<String> ids = new ArrayList<>();
            if (catalog != null) {
                for (AmmoItem item : rules.accepted(catalog)) {
                    ids.add(item.id());
                }
            }
            if (ids.isEmpty()) {
                ids.addAll(rules.order());
            }
            if (ids.isEmpty()) {
                return;
            }
            ammoText = joinAmmo(ids, lang, ammoName);
        }
        if (rules.roundsPerShot() > 1) {
            out.add(lang.item("unit-stats.ammo-per-shot", "ammo", ammoText, "count", rules.roundsPerShot()));
        } else {
            out.add(lang.item("unit-stats.ammo", "ammo", ammoText));
        }
    }

    private static Component joinAmmo(List<String> ids, Lang lang, Function<String, Component> ammoName) {
        Component sep = lang.get("unit-stats.ammo-separator");
        Component result = Component.empty();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                result = result.append(sep);
            }
            String id = ids.get(i);
            Component name = ammoName == null ? null : ammoName.apply(id);
            result = result.append(name == null ? Component.text(id) : name);
        }
        return result;
    }

    private static String formatRange(double min, double max, double bonusRollChance) {
        if (bonusRollChance > 0 && max > min) {
            return fmt(min) + "-" + fmt(max);
        }
        return min > 0 ? fmt(min) : "";
    }

    static String fmt(double value) {
        BigDecimal bd = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.compareTo(BigDecimal.ZERO) == 0 ? "0" : bd.toPlainString();
    }

    static String fmtRate(double value) {
        BigDecimal bd = BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.compareTo(BigDecimal.ZERO) == 0 ? "0" : bd.toPlainString();
    }
}
