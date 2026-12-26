package tw.sunlittown.turrets.testkit;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.combat.TurretExplosion;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shells, blasts, numbers and heads kept in lists; a test lands shells by hand with {@link #landAll()}. */
public final class FakeVisuals implements Visuals {

    public record Lob(Location from, Location to, int ticks, double arc, ShellStyle style, Runnable onLand) { }
    public record Blast(Location at, double radius) { }
    public record Explosion(Location at, float power, boolean breakBlocks, boolean fire, boolean whileActive,
                            boolean damagesTurrets) { }
    public record Number(Location at, String text, List<UUID> viewers) { }

    public final List<Lob> lobs = new ArrayList<>();
    public final List<Blast> blasts = new ArrayList<>();
    public final List<BlastStyle> blastStyles = new ArrayList<>();
    public final List<Explosion> explosions = new ArrayList<>();
    public final List<String> particles = new ArrayList<>();
    /** Where each of {@link #particles} shown to everyone was. */
    public final List<Location> particlesAt = new ArrayList<>();
    public final List<String> sounds = new ArrayList<>();
    public final List<Number> numbers = new ArrayList<>();
    public final Map<UUID, HeadStyle> heads = new HashMap<>();
    public final Map<UUID, float[]> aims = new HashMap<>();
    public int headsMade;
    /** Which launch tubes each turret was last shown with, and how often its antenna was told to turn on. */
    public final Map<UUID, Integer> tubes = new HashMap<>();
    public final Map<UUID, Integer> radars = new HashMap<>();

    public void tubes(UUID turret, int loaded) { tubes.put(turret, loaded); }
    public void radar(UUID turret, int ticks) { radars.merge(turret, 1, Integer::sum); }
    /** The entities standing for the clickable upper half of a turret. */
    public final Map<org.bukkit.entity.Entity, UUID> upperHalves = new HashMap<>();

    public UUID turretOf(org.bukkit.entity.Entity entity) {
        return upperHalves.get(entity);
    }

    public org.bukkit.entity.Entity upperHalf(UUID turret) {
        return upperHalves.entrySet().stream().filter(e -> e.getValue().equals(turret)).map(Map.Entry::getKey)
                .findFirst().orElse(null);
    }

    /** Positions of the taken-away turrets, and of the turrets checked for leftovers. */
    public final List<BlockPos> forgotten = new ArrayList<>();
    public final List<BlockPos> tidied = new ArrayList<>();
    /** Run during an explosion (e.g. a listener's reaction). */
    public Runnable duringExplosion;

    /** Lands every shell in the air, in the order they were thrown. */
    public void landAll() {
        List<Lob> now = new ArrayList<>(lobs);
        lobs.clear();
        for (Lob l : now) {
            l.onLand().run();
        }
    }

    public Shown lob(Location from, Location to, int flightTicks, double arcHeight, ShellStyle style, Runnable onLand) {
        Lob lob = new Lob(from, to, flightTicks, arcHeight, style, onLand);
        lobs.add(lob);
        return new Shown() {
            public void move(Location to) { }
            public void remove() { lobs.remove(lob); }
        };
    }

    /** A projectile shown in the air: where it was put, one place a move, and whether it is gone. */
    public static final class Seen implements Shown {
        public final ShellStyle style;
        public final List<Location> way = new ArrayList<>();
        public boolean gone;
        public boolean burning;

        public void burn() {
            burning = true;
        }

        Seen(Location at, ShellStyle style) {
            this.style = style;
            way.add(at.clone());
        }

        public void move(Location to) {
            way.add(to.clone());
        }

        public void remove() {
            gone = true;
        }
    }

    /** An empty case thrown out by a unit's gun. */
    public record Case(UUID unit, tw.sunlittown.turrets.platform.Casing kind, Location at) { }

    public final List<Case> cases = new ArrayList<>();
    public ShotStyle shotStyle;

    @Override
    public void shotStyle(ShotStyle style) { shotStyle = style; }
    @Override
    public void casing(UUID unit, tw.sunlittown.turrets.platform.Casing kind, Location at) { cases.add(new Case(unit, kind, at)); }

    /** The fire at a muzzle ({@code size} blocks) or the light of a shot (its level). */
    public record Flash(UUID unit, Location at, double size) { }

    public final List<Flash> flashes = new ArrayList<>();
    /** Shields seen where they were hit: whose, and the place, looking the way they face. */
    public final Map<UUID, List<Location>> barriers = new java.util.HashMap<>();
    public void barrier(Location at, double size, UUID wearer) {
        barriers.computeIfAbsent(wearer, k -> new ArrayList<>()).add(at.clone());
    }
    public final List<Flash> lights = new ArrayList<>();
    /** With each light, the ticks to the next shot. */
    public final List<Integer> pauses = new ArrayList<>();
    public LightStyle lightStyle;

    @Override
    public void flash(UUID unit, Location at, double size) { if (size > 0) flashes.add(new Flash(unit, at.clone(), size)); }
    @Override
    public void lightStyle(LightStyle style) { lightStyle = style; }
    @Override
    public void light(UUID shooter, Location at, int level, int pause) {
        if (level > 0) {
            lights.add(new Flash(shooter, at.clone(), level));
            pauses.add(pause);
        }
    }

    public final List<Seen> seen = new ArrayList<>();

    @Override
    public Shown show(Location at, org.bukkit.util.Vector motion, ShellStyle style) {
        Seen s = new Seen(at, style);
        seen.add(s);
        return s;
    }

    public void blast(Location at, double radius, BlastStyle style) {
        blasts.add(new Blast(at, radius));
        blastStyles.add(style);
    }

    public void breakBlocks(Location at, float power, boolean breakBlocks, boolean fire) {
        explosions.add(new Explosion(at, power, breakBlocks, fire, TurretExplosion.active(), TurretExplosion.damagesTurrets()));
        if (duringExplosion != null) {
            duringExplosion.run();
        }
    }

    public void particle(Location at, String particle, int count, double spread) {
        particles.add(particle);
        particlesAt.add(at.clone());
    }

    public record Mark(UUID viewer, Location tip, tw.sunlittown.turrets.platform.OrderMark kind) { }

    /** The marks over targets and places, one for each tick, and whether players see them (they have the resource pack). */
    public final List<Mark> marks = new ArrayList<>();
    public boolean seesMarks;

    @Override
    public boolean orderMark(Player viewer, Location tip, tw.sunlittown.turrets.platform.OrderMark kind) {
        if (seesMarks) {
            marks.add(new Mark(viewer.getUniqueId(), tip.clone(), kind));
        }
        return seesMarks;
    }

    /** What only some players were shown: a particle, or a tracer with where it goes ({@code to} is null for a particle). */
    public record Shot(List<UUID> viewers, String particle, Location from, Location to, int ticks) { }

    public final List<Shot> shots = new ArrayList<>();

    @Override
    public void particle(Collection<? extends Player> viewers, Location at, String particle, int count, double spread) {
        particles.add(particle);
        shots.add(new Shot(viewers.stream().map(Player::getUniqueId).toList(), particle, at.clone(), null, 0));
    }

    @Override
    public void tracer(Collection<? extends Player> viewers, Location from, Location to, org.bukkit.Color color, int ticks) {
        shots.add(new Shot(viewers.stream().map(Player::getUniqueId).toList(),
                String.format("tracer %06X", color.asRGB()), from.clone(), to.clone(), ticks));
    }

    /** The tracers a player was shown. */
    public List<Shot> tracers(UUID viewer) {
        return shots.stream().filter(s -> s.to() != null && s.viewers().contains(viewer)).toList();
    }
    public void sound(Location at, String sound, float volume, float pitch) { sounds.add(sound); }

    public void number(Location at, Component text, NumberStyle style, Collection<? extends Player> viewers) {
        numbers.add(new Number(at, Lang.plain(text), viewers == null ? null : viewers.stream().map(Player::getUniqueId).toList()));
    }

    public List<String> numberTexts() { return numbers.stream().map(Number::text).toList(); }

    public boolean head(UUID turret, BlockPos pos, HeadStyle style, float facing) {
        boolean made = !style.equals(heads.get(turret));
        if (made) {
            headsMade++;
        }
        heads.put(turret, style);
        return made;
    }

    /** Hears every turn a head is told to make; barrels null = they only follow. */
    public interface OnAim {
        void aim(float yaw, int ticks, float recoil, Barrels barrels);
    }

    public OnAim onAim = (yaw, ticks, recoil, barrels) -> { };

    public void aim(UUID turret, float yaw, float pitch, int turnTicks) { aim(turret, yaw, pitch, turnTicks, 0f, null); }
    @Override
    public void aim(UUID turret, float yaw, float pitch, int turnTicks, float recoil) { aim(turret, yaw, pitch, turnTicks, recoil, null); }
    @Override
    public void aim(UUID turret, float yaw, float pitch, int turnTicks, float recoil, Barrels barrels) {
        aims.put(turret, new float[]{yaw, pitch});
        onAim.aim(yaw, turnTicks, recoil, barrels);
    }
    public void removeHead(UUID turret) { heads.remove(turret); aims.remove(turret); }
    public void forgetTurret(UUID turret, BlockPos pos) { forgotten.add(pos); removeHead(turret); }
    public void tidy(UUID turret, BlockPos pos) { tidied.add(pos); }
    public void removeAllHeads() { heads.clear(); aims.clear(); }
}
