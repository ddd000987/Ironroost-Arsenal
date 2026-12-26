package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.testkit.Deaths;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** A player killed by a drone or a turret reads which one and whose, in the game's own sentence. */
class UnitDeathMessageTest {

    @TempDir
    Path dir;

    @Test
    void aDroneIsNamedInsteadOfWhatItsOwnerHolds() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer ann = w.join("Ann").with("ironroost.arsenal.drone.ammo.infinite.machine_gun");
        Mocks.TestPlayer bob = w.join("Bob");
        w.unlock(ann);
        w.summon(ann);
        w.zombie(6, 64, 0);
        List<String> said = new ArrayList<>();
        w.platform.onDamage = () -> {
            said.add(Deaths.message(w.core, bob.player, ann.player, "player"));
            said.add(Deaths.message(w.core, ann.player, bob.player, "thorns"));
        };
        w.ticks(6);
        assertEquals("death.attack.player.item|Bob|Ann|[ironroost.drone-types.machine_gun.name]", said.get(0));
        assertNull(said.get(1), "Bob's thorns killed Ann, not her drone");
        assertNull(Deaths.message(w.core, bob.player, ann.player, "player"), "Ann's own sword");
    }

    @Test
    void aTurretIsNamedWithItsOwnerEvenWhenTheyAreAway() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer ann = w.join("Ann");
        Mocks.TestPlayer bob = w.join("Bob");
        when(ann.player.teamDisplayName()).thenReturn(Component.text("Ann"));
        var type = w.core.turrets().types().get("machine_gun");
        BlockPos pos = new BlockPos("world", 0, 64, 0);
        w.platform.putBlock(pos, type.block());
        Turret t = w.core.turrets().service().place(ann.player, type, pos);
        w.core.turrets().ammo().setByCommand(t, 100);
        w.zombie(4, 64, 0);
        List<String> said = new ArrayList<>();
        w.platform.onDamage = () -> {
            for (String id : List.of("arrow", "explosion", "freeze")) {
                said.add(Deaths.message(w.core, bob.player, null, id));
            }
            var online = w.platform.players.remove(ann.id);
            said.add(Deaths.message(w.core, bob.player, null, "arrow"));
            w.platform.players.put(ann.id, online);
        };
        w.ticks(40);
        String rest = "|Bob|Ann|[ironroost.turret-types.machine_gun.name]";
        assertFalse(said.isEmpty(), "the turret hit something");
        assertEquals(List.of("death.attack.arrow.item" + rest, "death.attack.explosion.player.item" + rest,
                "death.attack.player.item" + rest, "death.attack.arrow.item" + rest), said.subList(0, 4));
    }
}
