package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.UUID;

/** What turrets do to entities besides damage: armour, shields, effects, pushes, and console commands. */
public interface EntityActions {

    record Armor(double armor, double toughness) {
        public static final Armor NONE = new Armor(0, 0);
    }

    /** The entity's armour points and toughness (from its attributes). */
    Armor armor(LivingEntity e);

    /** True if the entity is holding up a shield and facing the point. */
    boolean blockingFrom(LivingEntity e, Location from);

    /** Wears down every armour piece the entity has on by this much durability. */
    void damageArmor(LivingEntity e, int amount);

    /** Wears down the shield the entity is holding up. */
    void damageShield(LivingEntity e, int amount);

    /** Gives a potion effect (e.g. SLOWNESS). Returns false if there is no such effect. */
    boolean potion(LivingEntity e, String effect, int ticks, int amplifier, boolean particles, boolean icon);

    /** Ends a potion effect the entity has. */
    default void endPotion(LivingEntity e, String effect) {
    }

    /** The amplifier of an effect the entity has (0 = level I), or -1 if it doesn't have it. */
    int effectLevel(LivingEntity e, String effect);

    void setFire(LivingEntity e, int ticks);

    /** Freezes as if standing in powder snow for this many ticks. */
    void freeze(LivingEntity e, int ticks);

    /** Pushes away from the point (negative strength pulls towards it), with some upward push. */
    void push(LivingEntity e, Location from, double strength, double vertical);

    /** Runs a command as the server console. */
    void consoleCommand(String command);

    double maxHealth(LivingEntity e);

    /** True if this is a tamed animal owned by the player. */
    boolean isTamedBy(LivingEntity e, UUID owner);

    /** How much damage the player's hand or weapon deals (their attack damage attribute). */
    double meleeDamage(Player p);
}
