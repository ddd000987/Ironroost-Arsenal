package tw.sunlittown.ironroost.gun.damage;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Which part of a body a bullet hit (WeaponMechanics' {@code HitHandler#getDamagePoint}, MIT, see NOTICE). Each kind of
 * entity's hit box is cut from the top down into head, body, legs and feet by shares of its height; a body hit from
 * the side (the shot and the entity's facing less than 60° from square) is an arm on entities with arms; on four-legged
 * animals ({@code horizontal}) the head is the front 0.2 blocks of the box instead of its top. The shares come from the
 * bundled {@code gun-hitboxes.yml} (WeaponMechanics' table), changed per type in config.yml {@code guns.hitboxes}.
 * Pure maths on Bukkit's {@link BoundingBox} and {@link Vector}, which need no server.
 */
public final class HitZones {

    /** WeaponMechanics' FRONT_HIT: how deep the front of a horizontal entity's box is its head. */
    public static final double FRONT = 0.2;

    /** The shares of one kind of entity. */
    public record Shape(double head, double body, double legs, double feet, boolean arms, boolean horizontal) {
        /** All body: what an entity not in the table gets. */
        public static final Shape ALL_BODY = new Shape(0, 1, 0, 0, false, false);
    }

    private final Map<String, Shape> shapes;

    public HitZones(Map<String, Shape> shapes) {
        this.shapes = Map.copyOf(shapes);
    }

    public static final HitZones NONE = new HitZones(Map.of());

    /** The shape of a kind of entity (its type name, any case), or {@link Shape#ALL_BODY}. */
    public Shape shape(String entityType) {
        return entityType == null ? Shape.ALL_BODY
                : shapes.getOrDefault(entityType.toLowerCase(Locale.ROOT), Shape.ALL_BODY);
    }

    /**
     * The zone hit at {@code hit} on an entity of {@code entityType} with hit box {@code box}, for a bullet flying along
     * {@code shot}, the entity facing {@code facing} (its look direction; only the horizontal part counts).
     */
    public HitZone zone(String entityType, BoundingBox box, Vector hit, Vector shot, Vector facing) {
        Shape s = shape(entityType);
        double height = box.getHeight();
        double y = hit.getY();
        double top = box.getMaxY();
        if (s.head() > 0 && top - height * s.head() < y) {
            return HitZone.HEAD;
        }
        if (s.body() >= 1.0 || s.body() > 0 && top - height * (s.head() + s.body()) < y) {
            if (s.horizontal() || s.arms()) {
                Vector face = facing == null ? new Vector() : facing.clone().setY(0);
                if (face.lengthSquared() > 1e-9) {
                    face.normalize();
                    if (s.horizontal() && !box.clone().expand(face, -FRONT).contains(nudge(hit, box))) {
                        return HitZone.HEAD;
                    }
                    Vector along = shot == null ? new Vector() : shot.clone().setY(0);
                    if (s.arms() && along.lengthSquared() > 1e-9 && Math.abs(along.normalize().dot(face)) < 0.5) {
                        return HitZone.ARMS;
                    }
                }
            }
            return HitZone.BODY;
        }
        if (s.legs() > 0 && top - height * (s.head() + s.body() + s.legs()) < y) {
            return HitZone.LEGS;
        }
        return s.feet() > 0 ? HitZone.FEET : HitZone.BODY;
    }

    /** The hit point pulled into the box by a hair, so a point on its surface counts as inside it. */
    private static Vector nudge(Vector hit, BoundingBox box) {
        return box.getCenter().subtract(hit).multiply(1e-6).add(hit);
    }

    /**
     * The bundled table with config.yml's changes on top ({@code guns.hitboxes.<type>: {head, body, legs, feet, arms,
     * horizontal}}). Shares that don't add up to 1 are a warning and that type is all body, as in WeaponMechanics.
     */
    public static HitZones read(ConfigurationSection bundled, ConfigurationSection overrides, List<String> problems) {
        Map<String, Shape> out = new HashMap<>();
        if (bundled != null) {
            for (String type : bundled.getKeys(false)) {
                Shape s = shape(bundled.getConfigurationSection(type), Shape.ALL_BODY);
                if (s != null) {
                    out.put(type.toLowerCase(Locale.ROOT), s);
                }
            }
        }
        if (overrides != null) {
            for (String type : overrides.getKeys(false)) {
                String key = type.toLowerCase(Locale.ROOT);
                Shape s = shape(overrides.getConfigurationSection(type), out.getOrDefault(key, Shape.ALL_BODY));
                if (s == null) {
                    problems.add(ConfigProblems.format("config.yml", "guns.hitboxes." + type, null,
                            "head, body, legs and feet must be 0 to 1 and add up to 1 (a horizontal entity has head 0); "
                                    + "this type is all body"));
                    s = Shape.ALL_BODY;
                }
                out.put(key, s);
            }
        }
        return new HitZones(out);
    }

    private static Shape shape(ConfigurationSection c, Shape d) {
        if (c == null) {
            return null;
        }
        double head = c.getDouble("head", d.head());
        double body = c.getDouble("body", d.body());
        double legs = c.getDouble("legs", d.legs());
        double feet = c.getDouble("feet", d.feet());
        boolean arms = c.getBoolean("arms", d.arms());
        boolean horizontal = c.getBoolean("horizontal", d.horizontal());
        for (double v : new double[] {head, body, legs, feet}) {
            if (!(v >= 0 && v <= 1)) {
                return null;
            }
        }
        if (Math.abs(head + body + legs + feet - 1.0) > 1e-5 || horizontal && head > 0) {
            return null;
        }
        return new Shape(head, body, legs, feet, arms, horizontal);
    }
}
