package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.api.event.GunKillEvent;
import tw.sunlittown.ironroost.combat.DamageOutcome;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.turrets.platform.Platform;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Private, subtle attacker hit, headshot, and kill audio feedback for hand-held guns.
 * <p>
 * Only confirmed landed hits trigger feedback: hits cancelled at {@link GunHitEvent} or by the server's damage event
 * (protection plugins, invulnerability) play nothing. Multiple hits for the same attacker within a single tick
 * (shotgun pellets, multi-target blasts, or a headshot that also kills) coalesce to a single cue in priority order
 * {@link Kind#KILL} &gt; {@link Kind#HEADSHOT} &gt; {@link Kind#HIT}. Drone hits ({@code zone == "drone"}) and
 * self-damage play nothing here to respect existing feedback (drone hits still reach {@link #onConfirmed}). config.yml {@code guns.hit-sounds: false} switches it all off.
 */
public final class GunHitFeedback {

    public static final PackSoundRouter.Cue PACK_HIT = new PackSoundRouter.Cue("ironroost:feedback.hit", 0.35f, 1.0f);
    public static final PackSoundRouter.Cue PACK_HEADSHOT = new PackSoundRouter.Cue("ironroost:feedback.headshot", 0.45f, 1.0f);
    public static final PackSoundRouter.Cue PACK_KILL = new PackSoundRouter.Cue("ironroost:feedback.kill", 0.50f, 1.0f);

    public static final PackSoundRouter.Cue VANILLA_HIT = new PackSoundRouter.Cue("minecraft:entity.arrow.hit_player", 0.25f, 1.2f);
    public static final PackSoundRouter.Cue VANILLA_HEADSHOT = new PackSoundRouter.Cue("minecraft:entity.arrow.hit_player", 0.35f, 1.6f);
    public static final PackSoundRouter.Cue VANILLA_KILL = new PackSoundRouter.Cue("minecraft:entity.experience_orb.pickup", 0.35f, 1.4f);

    /** Feedback tier ordered from lowest to highest priority when coalescing within a tick. */
    public enum Kind {
        HIT,
        HEADSHOT,
        KILL;

        static Kind higher(Kind a, Kind b) {
            if (a == null) {
                return b;
            }
            if (b == null) {
                return a;
            }
            return a.ordinal() >= b.ordinal() ? a : b;
        }
    }

    private record Pair(UUID attacker, UUID target) {
    }

    private final Platform platform;
    private final PackSoundRouter soundRouter;
    private final BooleanSupplier enabled;
    /** Uncancelled gun hits awaiting the server's damage outcome: (attacker, target) -> headshot. */
    private final Map<Pair, Boolean> prepared = new HashMap<>();
    /** Confirmed highest-priority feedback per attacker for the current tick. */
    private final Map<UUID, Kind> pending = new LinkedHashMap<>();
    /** Hits on drones this tick: they have their own sounds, so only the listener hears of them. */
    private final Map<UUID, Kind> silent = new LinkedHashMap<>();
    private java.util.function.BiConsumer<Player, Kind> confirmedListener = (p, k) -> { };

    public GunHitFeedback(Platform platform, PackSoundRouter soundRouter, BooleanSupplier enabled) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.soundRouter = Objects.requireNonNull(soundRouter, "soundRouter");
        this.enabled = Objects.requireNonNull(enabled, "enabled");
    }

    /** Invoked once per confirmed hit/headshot/kill, also while the sounds are off (the companion's hitmarker). */
    public void onConfirmed(java.util.function.BiConsumer<Player, Kind> listener) {
        this.confirmedListener = listener == null ? (p, k) -> { } : listener;
    }

    /** Records an uncancelled {@link GunHitEvent} so the immediately following damage outcome can confirm it. */
    public void onGunHit(GunHitEvent event) {
        if (event == null || event.isCancelled() || event.shooter() == null || event.target() == null) {
            return;
        }
        if (!(event.damage() > 0)) {
            return;
        }
        UUID shooter = event.shooter().getUniqueId();
        UUID target = event.target().getUniqueId();
        if (shooter.equals(target)) {
            return;
        }
        if ("drone".equalsIgnoreCase(event.zone())) {
            // drones already play their own configured hit/destroy feedback
            return;
        }
        prepared.put(new Pair(shooter, target), "head".equalsIgnoreCase(event.zone()));
    }

    /**
     * Confirms a prepared gun hit once the server's damage event has settled. Non-gun {@code damageBy} calls (e.g.
     * drones) have no matching prepared entry and are ignored.
     */
    public void onDamageResult(UUID attacker, UUID target, DamageResult result) {
        if (attacker == null || target == null || result == null) {
            return;
        }
        Boolean headshot = prepared.remove(new Pair(attacker, target));
        if (headshot == null || !result.landed()) {
            return;
        }
        Kind kind = result.outcome() == DamageOutcome.KILLED ? Kind.KILL : (headshot ? Kind.HEADSHOT : Kind.HIT);
        record(attacker, kind);
    }

    /** Records a confirmed gun kill, upgrading any pending hit/headshot for the same tick. */
    public void onGunKill(GunKillEvent event) {
        if (event == null || event.shooter() == null || event.victim() == null) {
            return;
        }
        UUID shooter = event.shooter().getUniqueId();
        if (shooter.equals(event.victim().getUniqueId())) {
            return;
        }
        record(shooter, Kind.KILL);
    }

    /** A gun's hit on a drone counted. */
    public void onDroneHit(UUID shooter) {
        silent.merge(shooter, Kind.HIT, Kind::higher);
    }

    private void record(UUID shooter, Kind kind) {
        pending.merge(shooter, kind, Kind::higher);
    }

    /** Plays at most one private feedback cue per attacker for the current tick and clears stale state. */
    public void flush() {
        prepared.clear();
        Map<UUID, Kind> marks = new LinkedHashMap<>(silent);
        silent.clear();
        pending.forEach((id, kind) -> marks.merge(id, kind, Kind::higher));
        if (marks.isEmpty()) {
            return;
        }
        Map<UUID, Kind> heard = Map.copyOf(pending);
        pending.clear();
        boolean sounds = enabled.getAsBoolean();
        for (Map.Entry<UUID, Kind> entry : marks.entrySet()) {
            Player shooter = platform.player(entry.getKey());
            if (shooter != null && shooter.isValid()) {
                Kind cue = heard.get(entry.getKey());
                if (sounds && cue != null) {
                    soundRouter.playPrivate(shooter, vanillaCue(cue), packCue(cue));
                }
                confirmedListener.accept(shooter, entry.getValue());
            }
        }
    }

    /** Drops any pending state for a player who left. */
    public void playerLeft(UUID player) {
        if (player == null) {
            return;
        }
        pending.remove(player);
        silent.remove(player);
        prepared.keySet().removeIf(k -> k.attacker().equals(player));
    }

    /** Clears all queued state (on plugin stop). */
    public void clear() {
        prepared.clear();
        pending.clear();
        silent.clear();
    }

    static PackSoundRouter.Cue packCue(Kind kind) {
        return switch (kind) {
            case HIT -> PACK_HIT;
            case HEADSHOT -> PACK_HEADSHOT;
            case KILL -> PACK_KILL;
        };
    }

    static PackSoundRouter.Cue vanillaCue(Kind kind) {
        return switch (kind) {
            case HIT -> VANILLA_HIT;
            case HEADSHOT -> VANILLA_HEADSHOT;
            case KILL -> VANILLA_KILL;
        };
    }
}
