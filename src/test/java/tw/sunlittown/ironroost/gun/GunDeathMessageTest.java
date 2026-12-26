package tw.sunlittown.ironroost.gun;

import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.testkit.Deaths;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** A player killed by a gun or a thrown weapon reads which one it was, whatever the shooter holds by then. */
class GunDeathMessageTest {

    @TempDir
    Path dir;

    @Test
    void theWeaponThatFiredIsNamedAndNotTheOneInHand() {
        BlastWorld b = new BlastWorld(dir, List.of());
        var bob = b.w.join("Bob");
        List<String> said = new ArrayList<>();
        b.w.platform.onDamage = () -> said.add(Deaths.message(b.w.core, bob.player, b.ann.player, "arrow"));
        b.zombie(0, 64, 5);
        b.hold("rifle", 1);
        b.pull();
        b.ticks(3);
        assertFalse(said.isEmpty(), "the bullet hit");
        assertEquals("death.attack.arrow.item|Bob|Ann|[ironroost.gun-types.rifle.name]", said.getFirst());

        said.clear();
        b.w.platform.onDamage = () -> said.add(Deaths.message(b.w.core, bob.player, b.ann.player, "explosion.player"));
        GunTurretInteractionTest.blast(b, b.ann, "cluster-grenade", new Vector(0, 65.6, 0), new Vector(0, 64.5, 5));
        assertEquals("death.attack.explosion.player.item|Bob|Ann|[ironroost.gun-types.cluster-grenade.name]", said.getFirst());
        assertNull(Deaths.message(b.w.core, bob.player, b.ann.player, "player"), "nothing of ours is hitting now");
    }
}
