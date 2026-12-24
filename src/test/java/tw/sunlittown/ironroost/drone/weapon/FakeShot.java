package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.weapon.StatValues;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.testkit.FakeActions;
import tw.sunlittown.turrets.testkit.FakeVisuals;
import tw.sunlittown.turrets.testkit.Mocks;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

import static org.mockito.Mockito.when;

/** One action of a drone hovering at (0, 65, 0), with a world made of lists and rules a test sets. */
final class FakeShot implements DroneShot {

    /** A creature a test can move, hurt and kill. */
    static final class Mob {
        final Zombie entity;
        Location at;
        double health = 20;
        boolean valid = true;
        /** What the server says of one that was killed, and of one that only left. */
        boolean dead;

        Mob(double x, double y, double z) {
            at = new Location(Mocks.WORLD, x, y, z);
            entity = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, y, z, 20);
            when(entity.getLocation()).thenAnswer(i -> at.clone());
            when(entity.getHealth()).thenAnswer(i -> health);
            when(entity.isValid()).thenAnswer(i -> valid);
            when(entity.isDead()).thenAnswer(i -> dead);
        }

        void die() {
            health = 0;
            dead = true;
            valid = false;
        }
    }

    record Strike(LivingEntity target, double damage, Location from) { }

    final YamlConfiguration settings = new YamlConfiguration();
    final Map<String, Double> extra = new HashMap<>();
    double damage = 4;
    double range = 16;
    double accuracy = 1;
    final Mocks.TestPlayer pilot = new Mocks.TestPlayer("Pilot", UUID.randomUUID());
    Location muzzle = new Location(Mocks.WORLD, 0, 65, 0);
    final List<LivingEntity> targets = new ArrayList<>();
    final List<LivingEntity> held = new ArrayList<>();
    String particle = "";
    final List<LivingEntity> world = new ArrayList<>();
    final Set<LivingEntity> friends = new HashSet<>();
    final Set<LivingEntity> hidden = new HashSet<>();
    final FakeVisuals visuals = new FakeVisuals();
    final FakeActions actions = new FakeActions();
    final List<Projectile> launched = new ArrayList<>();
    final List<Strike> strikes = new ArrayList<>();
    final Map<LivingEntity, Double> heals = new HashMap<>();
    final List<Location> lookedAt = new ArrayList<>();
    BiPredicate<Location, Location> blocked = (a, b) -> false;
    Predicate<Location> unloaded = l -> false;
    Predicate<LivingEntity> forbidden = e -> false;
    DamageResult outcome = DamageResult.dealt(1);
    int room = 8;
    boolean current = true;
    int fired;
    int shootEffects;
    int beams;
    int sightChecks;

    FakeShot aim(LivingEntity e) {
        targets.add(e);
        world.add(e);
        return this;
    }

    Mob mob(double x, double y, double z) {
        Mob m = new Mob(x, y, z);
        world.add(m.entity);
        return m;
    }

    Mob target(double x, double y, double z) {
        Mob m = mob(x, y, z);
        targets.add(m.entity);
        return m;
    }

    /** Moves the one projectile until it is over (at most {@code most} ticks); returns where it was after each tick. */
    List<Location> fly(int most) {
        List<Location> way = new ArrayList<>();
        Projectile p = launched.getFirst();
        for (int i = 0; i < most; i++) {
            boolean over = p.step();
            way.add(p.location());
            if (over) {
                return way;
            }
        }
        throw new AssertionError("still in the air after " + most + " ticks, at " + p.location());
    }

    private void looked(Location at) {
        lookedAt.add(at.clone());
    }

    public UUID unitId() { return pilot.id; }
    public Player owner() { return pilot.player; }
    public String typeId() { return "test"; }
    public int level() { return 1; }
    public StatValues values() { return new StatValues(range, damage, damage, 0, 20, 1, accuracy, extra); }
    public Location muzzle() { return muzzle.clone(); }
    public List<LivingEntity> targets() { return targets; }
    public List<LivingEntity> held() { return held; }
    public String particle() { return particle; }
    private final RandomGenerator random = new SplittableRandom(1);
    public RandomGenerator random() { return random; }

    public ConfigurationSection section(String name) {
        ConfigurationSection s = settings.getConfigurationSection(name);
        return s == null ? new YamlConfiguration() : s;
    }

    public double number(String behavior, String key, double fallback) {
        return extra.containsKey(key) ? extra.get(key) : section(behavior).getDouble(key, fallback);
    }

    public void fired() { fired++; }

    public DamageResult strike(LivingEntity target, double damage, Location from) {
        strikes.add(new Strike(target, damage, from.clone()));
        return outcome;
    }

    public double heal(LivingEntity target, double amount) {
        double real = Math.max(0, Math.min(amount, actions.maxHealth(target) - target.getHealth()));
        heals.put(target, real);
        return real;
    }

    public boolean mayHit(LivingEntity e, Location at, SiegeAttack.Splash mode, LivingEntity aimedAt) {
        return !e.isDead() && !forbidden.test(e) && e != pilot.player;
    }

    public boolean stillTarget(LivingEntity e, Location at) { return !forbidden.test(e); }
    public boolean friend(LivingEntity e, Friends.Who who) { return friends.contains(e); }
    public boolean sees(LivingEntity e) { sightChecks++; return !hidden.contains(e); }

    public Collection<LivingEntity> nearby(Location at, double radius) {
        looked(at);
        // like the server, also gives some that are a little further away
        return world.stream().filter(e -> e.getLocation().getWorld() == at.getWorld()
                && e.getLocation().distance(at) <= radius + 3).toList();
    }

    public boolean clear(Location from, Location to) {
        looked(from);
        looked(to);
        return !blocked.test(from, to);
    }

    public boolean loaded(Location at) { return !unloaded.test(at); }

    public boolean launch(Projectile projectile) {
        return launched.size() < room && launched.add(projectile);
    }

    public boolean current() { return current; }
    public void shootEffect() { shootEffects++; }
    /** What a beam was heard doing: "hum <piece>", "chime" and "stop". */
    public final List<String> heard = new ArrayList<>();
    public void humEffect(int piece) { heard.add("hum " + piece); }
    public void struckEffect(LivingEntity target) { heard.add("chime"); }
    public void stoppedEffect() { heard.add("stop"); }
    public void beam(LivingEntity target, boolean hit) { beams++; }
    public String damageType() { return "minecraft:player_explosion"; }
    public Visuals visuals() { return visuals; }
    public EntityActions actions() { return actions; }
}
