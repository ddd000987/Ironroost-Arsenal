package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.resource.ResourcePackInfo;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.ironroost.gun.pack.GunPackService;
import tw.sunlittown.ironroost.gun.pack.PackBuilder;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The acceptance cases for 0.11 that no other test covers from end to end. The map of every case to
 * its tests is {@code docs/acceptance-guns.md}.
 */
class GunAcceptanceTest {

    @TempDir
    Path dir;

    static final String URL = "https://files.example.com/Ironroost-Arsenal-pack.zip";

    /** A slow bullet (10 blocks a second, so it flies for many ticks), one a tick, with plenty of rounds. */
    static final String SLOW = """
            shoot:
              mode: semi
              projectile-speed: 10
              projectile: {range: 500, trail: ""}
            reload:
              magazine: 500
              ammo: none
            """;

    // ------------------------------------------------------------------ V06

    @Test
    void v06LeavingInTheMiddleOfAutomaticFireAndComingBackNeverAddsRounds() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("rifle");
        int full = s.w.inSlot(s.ann, 0).magazine();
        s.pull();
        for (int t = 0; t < 9; t++) {
            s.tick();
            if (t % 4 == 0) {
                s.pull(); // the key is still held when the player leaves
            }
        }
        int inMemory = s.rounds();
        assertTrue(inMemory < full, "the rifle fired: " + inMemory);
        s.w.guns().playerLeft(s.ann.player);
        int written = s.w.inSlot(s.ann, 0).magazine();
        assertEquals(inMemory, written, "leaving writes what is left, not the full magazine the item had");
        s.ticks(40);
        assertEquals(written, s.w.inSlot(s.ann, 0).magazine(), "nothing fires for a player who is gone");

        s.w.guns().playerJoined(s.ann.player);
        s.w.port().select(s.ann.player, 0);
        s.w.guns().keys().slotChanged(s.ann.player, 0);
        assertEquals(written, s.rounds(), "coming back reads the item");
        s.ticks(40);
        assertEquals(written, s.rounds(), "and the old held key does not carry on firing");
        assertTrue(s.rounds() <= inMemory);
    }

    // ------------------------------------------------------------------ V09

    @Test
    void v09TheReloadCommandGivesAGunInHandTheNewValuesAndItKeepsWorking() {
        GunWorld w = new GunWorld(dir);
        Mocks.TestPlayer ann = w.join("Ann");
        w.hold(ann, "rifle", 0);
        assertEquals(30, w.inSlot(ann, 0).magazine());
        java.util.UUID id = w.inSlot(ann, 0).gunId();
        GunWorld.write(dir, "rifle.yml", GunWorld.RIFLE.replace("magazine: 30", "magazine: 20")
                .replace("<gold>Assault Rifle", "<gold>Battle Rifle"));
        Mocks.TestPlayer admin = Mocks.admin(w.platform, "Op");
        new IronroostCommand(w.core, new TurretCommand(w.core.turrets()))
                .onCommand(admin.player, null, "ars", new String[] {"reload"});
        assertTrue(w.core.turrets().reloadErrors().isEmpty(), w.core.turrets().reloadErrors().toString());
        assertEquals(20, w.inSlot(ann, 0).magazine(), "the gun in hand is cut to the new magazine at once");
        assertEquals(id, w.inSlot(ann, 0).gunId(), "the same gun: nothing was swapped or lost");
        assertTrue(w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK).handled());
        assertEquals(19, w.guns().holder(ann.player).current().magazine(), "and it still fires");
    }

    // ------------------------------------------------------------------ V11

    @Test
    void v11TheProjectileLimitInConfigHoldsAndShotsThatCantFlyUseNothing() throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("config.yml"), "config-version: 1\nguns:\n  max-projectiles-in-air: 100\n");
        GunWorld w = new GunWorld(dir, List.<String[]>of(new String[] {"slow.yml", SLOW}));
        assertEquals(100, w.guns().firing().flights().max(), "the owner's limit is read");
        List<Mocks.TestPlayer> shooters = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            Mocks.TestPlayer p = w.join("P" + i);
            w.hold(p, "slow", 0);
            shooters.add(p);
        }
        int most = 0;
        for (int t = 0; t < 10; t++) {
            for (Mocks.TestPlayer p : shooters) {
                w.guns().keys().input(p.player, GunTrigger.Key.RIGHT_CLICK);
            }
            w.tick();
            most = Math.max(most, w.guns().firing().flights().flying());
            assertTrue(w.guns().firing().flights().waiting() <= 100);
        }
        assertEquals(100, most, "at most 100 fly at once");
        int used = 0;
        for (Mocks.TestPlayer p : shooters) {
            used += 500 - w.guns().holder(p.player).current().magazine();
        }
        var f = w.guns().firing().flights();
        assertEquals(f.flying() + f.waiting(), used,
                "every round used is a bullet flying or waiting: a shot with no room took nothing (300 pulls, 200 taken)");
    }

    // ------------------------------------------------------------------ V12

    @Test
    void v12TheMagazineIsWrittenBackBeforeASyncPluginSavesTheInventory() throws Exception {
        EventHandler h = GunListener.class.getMethod("onQuit", PlayerQuitEvent.class).getAnnotation(EventHandler.class);
        assertNotNull(h);
        assertEquals(EventPriority.LOWEST, h.priority(),
                "the first quit listener: HuskSync and the like save the inventory later, with the rounds already on the item");
    }

    // ------------------------------------------------------------------ V14

    @Test
    void v14TheRebuildCommandSendsTheNewPackNextToOtherPacksToThoseWhoHadIt() throws Exception {
        GunWorld w = PackWorld.start(dir, "delivery: url", "url: " + URL, "send-delay-ticks: 0", "theme: modern");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer admin = Mocks.admin(w.platform, "Ada").with(GunCommand.PERM_PACK);
        w.guns().playerJoined(admin.player);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID,
                PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);
        // another plugin's pack (or the server.properties pack) answering does not disturb the gun pack's state
        w.guns().pack().statusChanged(ann.player, java.util.UUID.randomUUID(),
                PlayerResourcePackStatusEvent.Status.DECLINED);
        changeATexture();
        new GunCommand(w.guns()).onCommand(admin.player, null, "ars gun", new String[] {"pack", "rebuild"});
        String sha = w.guns().pack().built().sha1Hex();
        assertTrue(admin.messages.stream().anyMatch(m -> m.contains(sha)), admin.messages.toString());
        var got = PackWorld.sent(ann);
        assertEquals(2, got.size(), "the player who had it gets the new one");
        assertFalse(got.get(1).replace(), "added next to the other packs, never replacing them");
        assertEquals(sha, got.get(1).packs().get(0).hash());
    }

    @Test
    void v14WithDeliveryNoneTheRebuildCommandOnlyRewritesTheZip() throws Exception {
        GunWorld w = PackWorld.start(dir, "delivery: none", "send-delay-ticks: 0", "theme: modern");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer admin = Mocks.admin(w.platform, "Ada").with(GunCommand.PERM_PACK);
        w.guns().playerJoined(admin.player);
        w.tick();
        String before = w.guns().pack().built().sha1Hex();
        changeATexture();
        new GunCommand(w.guns()).onCommand(admin.player, null, "ars gun", new String[] {"pack", "rebuild"});
        String sha = w.guns().pack().built().sha1Hex();
        assertNotEquals(before, sha);
        Path zip = dir.resolve("resourcepack").resolve(PackBuilder.zipName("modern"));
        assertEquals(sha, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(zip))),
                "the zip for the owner to hand out is the new one");
        assertTrue(admin.messages.stream().anyMatch(m -> m.contains(sha)), admin.messages.toString());
        assertEquals(List.of(), PackWorld.sent(ann), "players install the pack themselves: nothing is sent");
    }

    // ------------------------------------------------------------------ V16

    @Test
    void v16TwoBackendServersOfferTheSamePackIdAndHash() {
        GunWorld a = PackWorld.start(dir.resolve("lobby"), "delivery: url", "url: " + URL, "send-delay-ticks: 0");
        GunWorld b = PackWorld.start(dir.resolve("survival"), "delivery: url", "url: " + URL, "send-delay-ticks: 0");
        try {
            Mocks.TestPlayer onA = PackWorld.join(a, "Ann", null);
            Mocks.TestPlayer onB = PackWorld.join(b, "Ann", null);
            a.tick();
            b.tick();
            ResourcePackInfo first = PackWorld.sent(onA).get(0).packs().get(0);
            ResourcePackInfo second = PackWorld.sent(onB).get(0).packs().get(0);
            assertEquals(first.id(), second.id(), "the same pack id on every server");
            assertEquals(first.hash(), second.hash(), "the same SHA-1: a client that has it need not download it again");
            assertEquals(a.guns().pack().built().sha1Hex(), b.guns().pack().built().sha1Hex());
        } finally {
            a.core.stop();
            b.core.stop();
        }
    }

    private void changeATexture() {
        try {
            Path tex = dir.resolve("resourcepack/overrides/assets/ironroost/textures/item/gun/rifle.png");
            Files.createDirectories(tex.getParent());
            Files.write(tex, new byte[] {9, 9, 9});
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
