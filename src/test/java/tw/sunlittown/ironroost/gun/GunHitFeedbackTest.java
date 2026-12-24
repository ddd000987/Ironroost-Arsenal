package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.api.event.GunKillEvent;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.gun.pack.GunPackService;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * P06: subtle private attacker hit, headshot and kill sounds, with pack/vanilla routing, cancellation filtering,
 * pellet coalescing and preservation of existing feedback.
 */
class GunHitFeedbackTest {

    @TempDir
    Path dir;

    private final List<IronroostCore> started = new ArrayList<>();
    private static final String URL = "https://files.example.com/Ironroost-Arsenal-pack.zip";

    @AfterEach
    void stopCores() {
        Throwable failure = null;
        for (int i = started.size() - 1; i >= 0; i--) {
            try {
                started.get(i).stop();
            } catch (Throwable t) {
                if (failure == null) {
                    failure = t;
                } else {
                    failure.addSuppressed(t);
                }
            }
        }
        started.clear();
        if (failure instanceof RuntimeException e) {
            throw e;
        }
        if (failure instanceof Error e) {
            throw e;
        }
    }

    private GunWorld start(String... resourcePack) {
        GunWorld w = PackWorld.start(dir, resourcePack);
        started.add(w.core);
        return w;
    }

    private static LivingEntity target() {
        LivingEntity e = mock(LivingEntity.class);
        UUID id = UUID.randomUUID();
        when(e.getUniqueId()).thenReturn(id);
        return e;
    }

    @Test
    void confirmedLoadedShooterGetsPackHitHeadshotAndKillCues() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0", "sounds: both");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);

        GunHitFeedback feedback = w.core.gunHitFeedback();
        LivingEntity mob = target();
        w.platform.visuals.sounds.clear();

        // normal hit
        feedback.onGunHit(new GunHitEvent(ann.player, "rifle", mob, 5.0, "body", false));
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.dealt(5.0));
        feedback.flush();
        org.bukkit.Location feedbackAt = ann.player.getLocation();
        verify(ann.player).playSound(feedbackAt, "ironroost:feedback.hit",
                GunHitFeedback.PACK_HIT.volume(), GunHitFeedback.PACK_HIT.pitch());

        // headshot
        feedback.onGunHit(new GunHitEvent(ann.player, "rifle", mob, 8.0, "head", false));
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.dealt(8.0));
        feedback.flush();
        verify(ann.player).playSound(feedbackAt, "ironroost:feedback.headshot",
                GunHitFeedback.PACK_HEADSHOT.volume(), GunHitFeedback.PACK_HEADSHOT.pitch());

        // kill
        feedback.onGunHit(new GunHitEvent(ann.player, "rifle", mob, 10.0, "body", false));
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.killed(10.0));
        feedback.onGunKill(new GunKillEvent(ann.player, "rifle", mob, false));
        feedback.flush();
        verify(ann.player).playSound(feedbackAt, "ironroost:feedback.kill",
                GunHitFeedback.PACK_KILL.volume(), GunHitFeedback.PACK_KILL.pitch());

        assertEquals(List.of(), w.platform.visuals.sounds, "feedback must be private to the attacker");
    }

    @Test
    void unconfirmedShooterInBothModeGetsVanillaFallbackCues() {
        GunWorld w = start("delivery: none", "sounds: both");
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        GunHitFeedback feedback = w.core.gunHitFeedback();
        LivingEntity mob = target();

        feedback.onGunHit(new GunHitEvent(bob.player, "rifle", mob, 5.0, "body", false));
        feedback.onDamageResult(bob.id, mob.getUniqueId(), DamageResult.dealt(5.0));
        feedback.flush();
        org.bukkit.Location feedbackAt = bob.player.getLocation();
        verify(bob.player).playSound(feedbackAt, GunHitFeedback.VANILLA_HIT.name(),
                GunHitFeedback.VANILLA_HIT.volume(), GunHitFeedback.VANILLA_HIT.pitch());

        feedback.onGunHit(new GunHitEvent(bob.player, "rifle", mob, 8.0, "head", false));
        feedback.onDamageResult(bob.id, mob.getUniqueId(), DamageResult.dealt(8.0));
        feedback.flush();
        verify(bob.player).playSound(feedbackAt, GunHitFeedback.VANILLA_HEADSHOT.name(),
                GunHitFeedback.VANILLA_HEADSHOT.volume(), GunHitFeedback.VANILLA_HEADSHOT.pitch());

        feedback.onGunHit(new GunHitEvent(bob.player, "rifle", mob, 10.0, "head", false));
        feedback.onDamageResult(bob.id, mob.getUniqueId(), DamageResult.killed(10.0));
        feedback.onGunKill(new GunKillEvent(bob.player, "rifle", mob, false));
        feedback.flush();
        verify(bob.player).playSound(feedbackAt, GunHitFeedback.VANILLA_KILL.name(),
                GunHitFeedback.VANILLA_KILL.volume(), GunHitFeedback.VANILLA_KILL.pitch());
    }

    @Test
    void hitSoundsFalseSilencesEveryCueUntilSwitchedBackOn() throws Exception {
        GunWorld w = start("delivery: none", "sounds: both");
        assertTrue(w.guns().settings().hitSounds(), "on for servers whose config.yml doesn't have the setting yet");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        LivingEntity mob = target();
        Path config = w.platform.dataFolder.resolve("config.yml");
        String on = java.nio.file.Files.readString(config);
        assertTrue(on.contains("hit-sounds: true"), "the setting is added to an older config.yml");

        java.nio.file.Files.writeString(config, on.replace("hit-sounds: true", "hit-sounds: false"));
        w.core.turrets().reload();
        assertFalse(w.guns().settings().hitSounds());
        hit(w, ann, mob);
        verify(ann.player, never()).playSound(any(org.bukkit.Location.class), anyString(), anyFloat(), anyFloat());

        java.nio.file.Files.writeString(config, on);
        w.core.turrets().reload();
        hit(w, ann, mob);
        verify(ann.player, times(1)).playSound(any(org.bukkit.Location.class), anyString(), anyFloat(), anyFloat());
    }

    private static void hit(GunWorld w, Mocks.TestPlayer shooter, LivingEntity mob) {
        GunHitFeedback feedback = w.core.gunHitFeedback();
        feedback.onGunHit(new GunHitEvent(shooter.player, "rifle", mob, 5.0, "body", false));
        feedback.onDamageResult(shooter.id, mob.getUniqueId(), DamageResult.dealt(5.0));
        feedback.flush();
    }

    @Test
    void shotgunPelletsAndHeadshotKillsCoalesceToOneSoundPerTick() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0", "sounds: both");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);

        GunHitFeedback feedback = w.core.gunHitFeedback();
        LivingEntity mob = target();

        // 6 pellets in one tick: 4 body + 2 head -> single headshot cue
        for (int i = 0; i < 4; i++) {
            feedback.onGunHit(new GunHitEvent(ann.player, "shotgun", mob, 2.0, "body", false));
            feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.dealt(2.0));
        }
        for (int i = 0; i < 2; i++) {
            feedback.onGunHit(new GunHitEvent(ann.player, "shotgun", mob, 3.0, "head", false));
            feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.dealt(3.0));
        }
        feedback.flush();
        verify(ann.player, times(1)).playSound(any(org.bukkit.Location.class), eq("ironroost:feedback.headshot"), anyFloat(), anyFloat());
        verify(ann.player, never()).playSound(any(org.bukkit.Location.class), eq("ironroost:feedback.hit"), anyFloat(), anyFloat());

        // headshot that kills -> single kill cue (no stacked headshot + kill)
        feedback.onGunHit(new GunHitEvent(ann.player, "sniper", mob, 20.0, "head", false));
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.killed(20.0));
        feedback.onGunKill(new GunKillEvent(ann.player, "sniper", mob, false));
        feedback.flush();
        verify(ann.player, times(1)).playSound(any(org.bukkit.Location.class), eq("ironroost:feedback.kill"), anyFloat(), anyFloat());
        verify(ann.player, times(1)).playSound(any(org.bukkit.Location.class), eq("ironroost:feedback.headshot"), anyFloat(), anyFloat());
    }

    @Test
    void cancelledZeroDamageSelfDroneAndNonGunHitsPlayNothing() {
        GunWorld w = start("delivery: none", "sounds: both");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        GunHitFeedback feedback = w.core.gunHitFeedback();
        LivingEntity mob = target();

        // 1. Cancelled GunHitEvent
        GunHitEvent cancelledEvent = new GunHitEvent(ann.player, "rifle", mob, 5.0, "body", false);
        cancelledEvent.setCancelled(true);
        feedback.onGunHit(cancelledEvent);
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.dealt(5.0));

        // 2. EntityDamageEvent cancelled by protection plugin
        feedback.onGunHit(new GunHitEvent(ann.player, "rifle", mob, 5.0, "head", false));
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.CANCELLED);

        // 3. Invulnerable target (UNKNOWN outcome)
        feedback.onGunHit(new GunHitEvent(ann.player, "rifle", mob, 5.0, "body", false));
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.UNKNOWN);

        // 4. Zero damage hit
        feedback.onGunHit(new GunHitEvent(ann.player, "rifle", mob, 0.0, "body", false));
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.dealt(0.0));

        // 5. Drone hit (drones already have their own hit feedback)
        feedback.onGunHit(new GunHitEvent(ann.player, "rifle", mob, 5.0, "drone", false));
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.dealt(5.0));

        // 6. Self-damage and self-kill from own explosive
        feedback.onGunHit(new GunHitEvent(ann.player, "grenade", ann.player, 6.0, "explosion", true));
        feedback.onDamageResult(ann.id, ann.id, DamageResult.dealt(6.0));
        feedback.onGunKill(new GunKillEvent(ann.player, "grenade", ann.player, true));

        // 7. Non-gun damageBy (e.g. drone attack) without preceding GunHitEvent
        feedback.onDamageResult(ann.id, mob.getUniqueId(), DamageResult.dealt(4.0));

        feedback.flush();
        verify(ann.player, never()).playSound(any(org.bukkit.Location.class), anyString(), anyFloat(), anyFloat());
    }
}
