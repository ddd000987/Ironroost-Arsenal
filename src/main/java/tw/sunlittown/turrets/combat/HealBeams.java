package tw.sunlittown.turrets.combat;

import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.drone.Worlds;
import tw.sunlittown.ironroost.gun.pack.UnitSounds;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.Tracer;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The beams of healing turrets and drones. A beam stays on one friend and gives health back a little at a time; every
 * other hurt friend in a circle around them gets a share of it. What a weapon heals per cooldown is spread over that
 * cooldown, and one round pays for a whole cooldown of healing, so the numbers in the files mean what they always did.
 * {@link #tick()} draws them. Main thread only.
 */
public final class HealBeams {

    /** Ticks between two portions of health. */
    public static final int PULSE = 10;
    /** Ticks a beam is still seen after its last portion was due, so that it doesn't flicker. */
    private static final int LINGER = 2;
    /** Ticks after which a beam that comes back sounds like a new one. */
    private static final int PAUSE = 40;
    /** Ticks between two chimes at the friend it is on, for those who don't hear its hum. */
    private static final int CHIME_TICKS = 60;
    /** Ticks between two pieces of its hum. A beam that goes out before the second one ends without a sound. */
    private static final int HUM_TICKS = UnitSounds.HUM_TICKS;
    /** Ticks over which health given back is added up to one number. */
    private static final int TALLY_TICKS = 20;
    /** A round begun is forgotten after this many ticks without a beam. */
    private static final int FORGET_TICKS = 1200;

    /** What the bundled files write as the beam's look: with the resource pack it is a beam of light instead. */
    static final String BUNDLED = "tracer #5CFF8A";

    /** Blocks a tick the dots fly; one leaves the muzzle on every tick. */
    private static final double SPEED = 1;
    /** Blocks between two dots of the circle, and ticks each stays. */
    private static final double RING_GAP = 1.1;
    private static final int RING_TICKS = 8;
    /** The same for a line of any other particle: blocks between them, and ticks between two lines. */
    private static final double LINE_GAP = 0.5;
    private static final int LINE_TICKS = 5;

    /** The unit a beam comes from. */
    public interface Source {
        UUID unit();

        /** False once the unit is gone. */
        boolean there();

        /** Where the beam is seen to leave from now. */
        Location front();

        /** The player who sees this beam from where it comes from, and is shown it by others; or null. */
        default UUID pilot() {
            return null;
        }

        Collection<LivingEntity> nearby(Location at, double radius);

        boolean friend(LivingEntity e);

        /** True if no wall stands between a friend in the beam and another one. */
        boolean clear(LivingEntity from, LivingEntity to);

        /** Heals; returns how much was really given back. */
        double heal(LivingEntity friend, double amount);

        /** Told now and then how much a friend got back in the meantime. */
        default void healed(LivingEntity friend, double amount, boolean critical) {
        }

        void startSound();

        /** Now and then at the friend. */
        void chime(LivingEntity friend);

        /** The next piece (from 0) of the sound it makes all the time it is on. */
        void hum(int piece);

        void stopSound();
    }

    /**
     * @param perCooldown  health the friend in the beam gets back every {@code cooldown} ticks
     * @param radius       how far the circle around them reaches (0 = none)
     * @param share        the part of it that the others in the circle get
     * @param particle     what the beam looks like: a tracer, any other particle, or none
     * @param hearts       hearts over everyone who gets health back
     */
    public record Beam(double perCooldown, int cooldown, double radius, double share, boolean lineOfSight,
                       boolean healCreative, String particle, boolean hearts) {
    }

    private static final class Tally {
        double sum;
        boolean critical;
    }

    private static final class State {
        Source source;
        Beam beam;
        List<LivingEntity> patients = List.of();
        final Map<LivingEntity, Tally> tallies = new LinkedHashMap<>();
        /** Where the pilot points it, or null for one that stays on its patients; and whom it meets there. */
        Location end;
        LivingEntity met;
        /** Ticks until a beam nobody points any more goes out. */
        int pointed;
        /** Ticks it is still on (0 or less: off for that long). */
        int left = -PAUSE;
        int age;
        int chime;
        /** Ticks since it came on. */
        int lit;
        /** Ticks of healing not paid for yet. */
        int owed;
    }

    private final Visuals visuals;
    private final EntityActions actions;
    private final Map<UUID, State> states = new HashMap<>();

    public HealBeams(Visuals visuals, EntityActions actions) {
        this.visuals = visuals;
        this.actions = actions;
    }

    /** Ticks until a weapon with this cooldown gives its next portion. */
    public static int pulse(int cooldown) {
        return Math.max(1, Math.min(PULSE, cooldown));
    }

    /** True while the unit's beam is on. */
    public boolean on(UUID unit) {
        State s = states.get(unit);
        return s != null && s.left > 0;
    }

    public void forget(UUID unit) {
        states.remove(unit);
    }

    public void clear() {
        states.clear();
    }

    /** One that can't be healed whatever the rules say of friends. */
    static boolean outOfPlay(LivingEntity e, boolean healCreative) {
        return e.isDead() || !e.isValid() || e instanceof Player p && (p.getGameMode() == GameMode.SPECTATOR
                || p.getGameMode() == GameMode.CREATIVE && !healCreative);
    }

    /** What a pulse did: how many got health back, and whether that ended a cooldown that is now to be paid for. */
    public record Pulse(int healed, boolean due) {
    }

    /** Gives everyone in these beams their portion of health. Call it every {@link #pulse} ticks. */
    public Pulse pulse(Source source, List<LivingEntity> patients, Beam beam) {
        int ticks = pulse(beam.cooldown());
        double portion = beam.perCooldown() * ticks / Math.max(1, beam.cooldown());
        State s = states.computeIfAbsent(source.unit(), k -> new State());
        Set<LivingEntity> done = new HashSet<>(patients); // nobody gets two portions
        List<LivingEntity> lit = new ArrayList<>();
        int healed = 0;
        for (LivingEntity patient : patients) {
            if (!give(source, s, patient, portion)) {
                continue;
            }
            healed++;
            lit.add(patient);
            for (LivingEntity e : around(source, patient, beam)) {
                if (done.add(e) && give(source, s, e, portion * beam.share())) {
                    healed++;
                }
            }
        }
        if (healed == 0) {
            return new Pulse(0, false);
        }
        s.end = null;
        s.met = null;
        shine(s, source, beam, lit, ticks);
        return new Pulse(healed, paid(s, beam, ticks));
    }

    /**
     * The same for a beam that is fired by hand: it shines, and is paid for, whomever it meets or nobody. {@code met}: what it
     * ends at, or null; {@code patient}: who gets its health, or null. Everyone hurt around {@code met} gets a share even
     * if {@code patient} is well. Call {@link #point} every tick, too, or it goes out.
     */
    public Pulse ahead(Source source, Location end, LivingEntity met, LivingEntity patient, Beam beam) {
        int ticks = pulse(beam.cooldown());
        double portion = beam.perCooldown() * ticks / Math.max(1, beam.cooldown());
        State s = states.computeIfAbsent(source.unit(), k -> new State());
        int healed = patient != null && !outOfPlay(patient, beam.healCreative()) && give(source, s, patient, portion) ? 1 : 0;
        List<LivingEntity> lit = healed > 0 ? List.of(patient) : List.of();
        if (met != null) {
            for (LivingEntity e : around(source, met, beam)) {
                if (e != patient && give(source, s, e, portion * beam.share())) {
                    healed++;
                }
            }
        }
        shine(s, source, beam, lit, ticks);
        point(source.unit(), end, met);
        return new Pulse(healed, paid(s, beam, ticks));
    }

    /** Where a beam fired by hand ends now, and at whom (or null). */
    public void point(UUID unit, Location end, LivingEntity met) {
        State s = states.get(unit);
        if (s != null && s.left > 0) {
            s.end = end;
            s.met = met;
            s.pointed = LINGER;
        }
    }

    private static boolean paid(State s, Beam beam, int ticks) {
        s.owed += ticks;
        if (s.owed < beam.cooldown()) {
            return false;
        }
        s.owed -= beam.cooldown();
        return true;
    }

    private static void shine(State s, Source source, Beam beam, List<LivingEntity> lit, int ticks) {
        boolean fresh = s.left <= -PAUSE;
        s.source = source;
        s.beam = beam;
        s.patients = lit;
        s.left = ticks + LINGER;
        if (fresh) {
            s.chime = CHIME_TICKS;
            source.startSound();
        }
    }

    private static boolean give(Source source, State s, LivingEntity e, double amount) {
        double got = source.heal(e, amount);
        if (!(got > 0)) {
            return false;
        }
        Tally t = s.tallies.computeIfAbsent(e, k -> new Tally());
        t.sum += got;
        t.critical |= HitNotes.heal() && HitNotes.critical();
        return true;
    }

    /** The other hurt friends in the circle around a friend in the beam. */
    private List<LivingEntity> around(Source source, LivingEntity patient, Beam beam) {
        if (beam.radius() <= 0 || beam.share() <= 0) {
            return List.of();
        }
        List<LivingEntity> out = new ArrayList<>();
        Location feet = patient.getLocation();
        for (LivingEntity e : source.nearby(feet, beam.radius())) {
            if (e != patient && !outOfPlay(e, beam.healCreative()) && Worlds.same(e.getLocation(), feet)
                    && e.getLocation().distanceSquared(feet) <= beam.radius() * beam.radius()
                    && actions.maxHealth(e) - e.getHealth() > 0.01 && source.friend(e)
                    && (!beam.lineOfSight() || source.clear(patient, e))) {
                out.add(e);
            }
        }
        return out;
    }

    /** Draws every beam. Run every tick. */
    public void tick() {
        for (Map.Entry<UUID, State> entry : List.copyOf(states.entrySet())) { // what a heal sets off may remove a unit
            State s = entry.getValue();
            s.left--;
            if (s.left > 0 && (!s.source.there() || s.end != null && s.pointed-- <= 0)) {
                s.left = 0;
            }
            if (s.left > 0) {
                s.age++;
                if (s.lit % HUM_TICKS == 0) {
                    s.source.hum(s.lit / HUM_TICKS);
                }
                s.lit++;
                draw(s);
            } else if (s.lit > 0) {
                if (s.lit > HUM_TICKS) {
                    s.source.stopSound();
                }
                s.lit = 0;
            }
            if (!s.tallies.isEmpty() && (s.left <= 0 || s.age % TALLY_TICKS == 0)) {
                tell(s);
            }
            if (s.left <= -PAUSE) {
                s.source = null; // keep nobody in memory for a beam that is off
                s.patients = List.of();
                s.end = null;
                s.met = null;
            }
            if (s.left <= -FORGET_TICKS) {
                states.remove(entry.getKey());
            }
        }
    }

    private void tell(State s) {
        Map<LivingEntity, Tally> all = new LinkedHashMap<>(s.tallies);
        s.tallies.clear();
        all.forEach((e, t) -> {
            if (e.isDead() || !e.isValid()) {
                return;
            }
            s.source.healed(e, t.sum, t.critical);
            if (s.beam.hearts()) {
                visuals.particle(e.getLocation().clone().add(0, e.getHeight() + 0.3, 0), "HEART", 1, 0.2);
            }
        });
    }

    private void draw(State s) {
        Location from = s.source.front();
        boolean chime = --s.chime <= 0;
        if (chime) {
            s.chime = CHIME_TICKS;
        }
        for (LivingEntity e : s.patients) {
            if (e.isDead() || !e.isValid() || !Worlds.same(e.getLocation(), from)) {
                continue;
            }
            if (chime) {
                s.source.chime(e);
            }
            if (s.end == null) {
                beam(s, from, Aim.point(e), e);
            }
        }
        if (s.end != null && Worlds.same(s.end, from)) {
            beam(s, from, s.end, s.met);
        }
    }

    /** True if this look of a beam is a beam of light for players with the resource pack. */
    public static boolean modelled(String particle) {
        return particle != null && particle.trim().equalsIgnoreCase(BUNDLED);
    }

    /** The beam to a point, and the circle around whoever ({@code on}, or null) stands there. */
    private void beam(State s, Location from, Location to, LivingEntity on) {
        Vector way = to.toVector().subtract(from.toVector());
        double length = way.length();
        if (length < 1e-6 || from.getWorld() == null) {
            return;
        }
        List<Player> viewers = Tracer.near(from.getWorld().getPlayers(), from, way.multiply(1 / length), length);
        if (viewers.isEmpty()) {
            return;
        }
        UUID unit = s.source.unit(), pilot = s.source.pilot();
        String particle = s.beam.particle();
        boolean modelled = modelled(particle);
        if (on != null && s.beam.radius() > 0 && s.beam.share() > 0) {
            Location feet = on.getLocation();
            List<Player> plain = !modelled ? viewers
                    : visuals.healRing(unit, on.getUniqueId(), feet, s.beam.radius(), s.patients.contains(on), viewers);
            if (!plain.isEmpty()) {
                ring(plain, feet, s);
            }
        }
        if (pilot != null) {
            viewers.removeIf(p -> pilot.equals(p.getUniqueId()));
        }
        List<Player> plain = !modelled ? viewers
                : visuals.healBeam(unit, s.end == null && on != null ? on.getUniqueId() : null, from, to, viewers);
        if (!plain.isEmpty()) {
            dots(visuals, plain, from, to, particle, s.age);
        }
    }

    /** One tick of a beam made of particles: dots that fly to its end one behind the other, or now and then a line. */
    public static void dots(Visuals visuals, List<Player> viewers, Location from, Location to, String particle, long age) {
        Vector way = to.toVector().subtract(from.toVector());
        double length = way.length();
        int color = Tracer.color(particle);
        if (color >= 0) {
            visuals.tracer(viewers, from, to, Color.fromRGB(color), (int) Math.max(1, Math.ceil(length / SPEED)));
        } else if (length > 1e-6 && age % LINE_TICKS == 0) {
            for (double d = 0; d < length; d += LINE_GAP) {
                visuals.particle(viewers, from.clone().add(way.clone().multiply(d / length)), particle, 1, 0);
            }
        }
    }

    /** The circle at the friend's feet, as wide as it heals, made of dots. A part of them is renewed every tick. */
    private void ring(List<Player> viewers, Location feet, State s) {
        double radius = s.beam.radius();
        int color = Tracer.color(s.beam.particle());
        int dots = (int) Math.max(8, Math.round(Math.PI * 2 * radius / RING_GAP));
        for (int i = s.age % RING_TICKS; i < dots; i += RING_TICKS) {
            double angle = Math.PI * 2 * i / dots;
            Location at = feet.clone().add(Math.cos(angle) * radius, 0.15, Math.sin(angle) * radius);
            if (color >= 0) {
                visuals.tracer(viewers, at, at, Color.fromRGB(color), RING_TICKS);
            } else {
                visuals.particle(viewers, at, s.beam.particle(), 1, 0);
            }
        }
    }
}
