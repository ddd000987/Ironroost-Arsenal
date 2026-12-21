package tw.sunlittown.ironroost.gun;

import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import tw.sunlittown.ironroost.gun.scope.AttributeZoom;
import tw.sunlittown.ironroost.gun.scope.WalkSpeedZoom;
import tw.sunlittown.ironroost.gun.scope.ZoomMethod;
import tw.sunlittown.ironroost.gun.scope.ZoomNightVision;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * G04: the zoom drivers on a (stand-in) server, plan 6.4. The attribute way's modifier, the walk speed way (walk speed
 * kept before it is changed, the speed put back, another plugin's walk speed kept, a crash undone on joining) and the
 * scope's night vision (only what it added is taken away). ZoomMath for the walk speed way.
 */
class ZoomDriversTest {

    /** A player whose walk speed is kept, with one movement speed attribute. */
    static final class P {
        final Player player = mock(Player.class);
        final AttributeInstance speed = mock(AttributeInstance.class);
        float walk = 0.2f;
        AttributeModifier modifier;
        /** The player's night vision effect, or null. */
        ZoomNightVision.Effect effect;

        P() {
            when(player.getUniqueId()).thenReturn(UUID.randomUUID());
            when(player.getWalkSpeed()).thenAnswer(i -> walk);
            doAnswer(i -> walk = i.getArgument(0)).when(player).setWalkSpeed(anyFloat());
            when(speed.getValue()).thenReturn(0.1); // what the player really moves at (the modifier keeps it there)
            doAnswer(i -> modifier = i.getArgument(0)).when(speed).addTransientModifier(any());
            doAnswer(i -> modifier = null).when(speed).removeModifier(any(net.kyori.adventure.key.Key.class));
            when(speed.getModifier(any(net.kyori.adventure.key.Key.class))).thenAnswer(i -> modifier);
        }
    }

    /** The night vision effect kept on {@link P#effect}. */
    static final class Effects implements ZoomNightVision.Effects {
        final Map<Player, P> players = new HashMap<>();

        public ZoomNightVision.Effect get(Player p) {
            P q = players.get(p);
            return q == null ? null : q.effect;
        }

        public void add(Player p, int duration) {
            players.get(p).effect = new ZoomNightVision.Effect(0, duration, true, false, false);
        }

        public void remove(Player p) {
            players.get(p).effect = null;
        }
    }

    static ZoomNightVision night() {
        return new ZoomNightVision(new Effects());
    }

    /** Walk speeds kept in memory instead of the player's data. */
    static final class Memo implements WalkSpeedZoom.Memo {
        float[] kept;

        public float[] get(Player p) {
            return kept;
        }

        public void put(Player p, float before, float set) {
            kept = new float[] {before, set};
        }

        public void clear(Player p) {
            kept = null;
        }
    }

    @Test
    void theAttributeWayAddsATransientSlowdownAndTakesItOff() {
        P p = new P();
        AttributeZoom z = new AttributeZoom(night(), pl -> p.speed);
        assertEquals(ZoomMethod.ATTRIBUTE, z.method());
        z.zoom(p.player, 1.5);
        assertEquals(AttributeZoom.KEY, p.modifier.getKey());
        assertEquals(AttributeModifier.Operation.MULTIPLY_SCALAR_1, p.modifier.getOperation());
        assertEquals(ZoomMath.attributeModifier(1.5), p.modifier.getAmount(), 1e-12);
        verify(p.speed, never()).addModifier(any()); // never saved with the player
        z.zoom(p.player, 10);
        assertEquals(ZoomMath.MIN_ATTRIBUTE_MODIFIER, p.modifier.getAmount(), 1e-12, "capped: at most about 1.8x");
        z.zoom(p.player, 0);
        assertNull(p.modifier);
        assertEquals(0.2f, p.walk, "the walk speed is not touched");
    }

    @Test
    void theWalkSpeedWayKeepsTheOldWalkSpeedFirstAndPutsTheSpeedBack() {
        P p = new P();
        Memo memo = new Memo();
        WalkSpeedZoom z = new WalkSpeedZoom(memo, night(), pl -> p.speed);
        z.zoom(p.player, 4);
        float expected = (float) (2 * ZoomMath.packetWalkSpeed(4)); // Bukkit's scale is twice the packet's
        assertEquals(expected, p.walk, 1e-6f);
        assertEquals(-0.4f, p.walk, 1e-6f, "4x: the packet's walk speed -0.2, which Bukkit allows (-1 to 1)");
        assertEquals(AttributeModifier.Operation.ADD_NUMBER, p.modifier.getOperation());
        assertEquals(0.1 - p.walk / 2.0, p.modifier.getAmount(), 1e-6, "the base follows the walk speed; this puts it back to 0.1");
        assertEquals(0.2f, memo.kept[0]);
        assertEquals(p.walk, memo.kept[1]);
        z.zoom(p.player, 10);
        assertEquals((float) (2 * ZoomMath.packetWalkSpeed(10)), p.walk, 1e-6f);
        assertEquals(0.2f, memo.kept[0], "still the walk speed from before the zoom");
        z.zoom(p.player, 0);
        assertEquals(0.2f, p.walk);
        assertNull(p.modifier);
        assertNull(memo.kept);
    }

    @Test
    void theOldWalkSpeedIsSavedBeforeTheNewOneSoACrashCanBeUndone() {
        P p = new P();
        WalkSpeedZoom.Memo memo = mock(WalkSpeedZoom.Memo.class);
        WalkSpeedZoom z = new WalkSpeedZoom(memo, night(), pl -> p.speed);
        z.zoom(p.player, 4);
        InOrder order = inOrder(memo, p.player);
        order.verify(memo).put(any(), any(Float.class), any(Float.class));
        order.verify(p.player).setWalkSpeed(anyFloat());
    }

    @Test
    void aCrashWhileZoomedIsUndoneOnJoiningAndAnotherPluginsWalkSpeedIsKept() {
        P p = new P();
        Memo memo = new Memo();
        WalkSpeedZoom z = new WalkSpeedZoom(memo, night(), pl -> p.speed);
        z.zoom(p.player, 4);
        p.modifier = null; // transient: gone after a restart; the walk speed was saved
        WalkSpeedZoom after = new WalkSpeedZoom(memo, night(), pl -> p.speed);
        after.restore(p.player);
        assertEquals(0.2f, p.walk, "the walk speed from before the zoom");
        assertNull(memo.kept);

        z.zoom(p.player, 4);
        p.walk = 0.5f; // another plugin's /speed while zoomed
        z.zoom(p.player, 0);
        assertEquals(0.5f, p.walk, "theirs is kept");
        assertNull(p.modifier);
        assertNull(memo.kept);
    }

    @Test
    void aLevelTheWalkSpeedWayCantGiveGoesToTheNearestOne() {
        assertEquals(1.5, ZoomMath.walkSpeedLevel(1.5, 0.1), 1e-12);
        assertEquals(5.0 / 3, ZoomMath.walkSpeedLevel(2, 0.1), 1e-12);
        assertEquals(2.5, ZoomMath.walkSpeedLevel(2.2, 0.1), 1e-12);
        assertEquals(10, ZoomMath.walkSpeedLevel(10, 0.1), 1e-12);
        for (double level : new double[] {1.2, 1.5, 2.5, 4, 10}) {
            assertEquals(ZoomMath.packetWalkSpeed(level), ZoomMath.abilitiesWalkSpeedFor(level, 0.1), 1e-6,
                    "the same walk speed as WeaponMechanics' packet at the normal speed");
        }
        double s = 0.15; // a faster player: the reachable ends move
        assertEquals(2 / 1.3, ZoomMath.walkSpeedLevel(1.6, s), 1e-12);
        assertEquals(2 / 0.7, ZoomMath.walkSpeedLevel(2.6, s), 1e-12);
        assertEquals(1.0, ZoomMath.walkSpeedLevel(4, 0.6), 1e-12, "too fast for the walk speed way above 1x");
        P p = new P();
        Memo memo = new Memo();
        new WalkSpeedZoom(memo, night(), pl -> p.speed).zoom(p.player, 2);
        assertEquals((float) (2 * ZoomMath.packetWalkSpeed(5.0 / 3)), p.walk, 1e-6f);
    }

    @Test
    void theScopesNightVisionTakesAwayOnlyWhatItAdded() {
        P p = new P();
        Effects fx = new Effects();
        fx.players.put(p.player, p);
        ZoomNightVision n = new ZoomNightVision(fx);
        n.set(p.player, true);
        assertEquals(new ZoomNightVision.Effect(0, ZoomNightVision.DURATION, true, false, false), p.effect, "hidden, 30 s");
        n.set(p.player, false);
        assertNull(p.effect);

        ZoomNightVision.Effect theirs = new ZoomNightVision.Effect(0, 9600, false, true, true);
        p.effect = theirs;
        n.set(p.player, true);
        assertEquals(theirs, p.effect, "a player who sees in the dark already gets nothing");
        n.set(p.player, false);
        assertEquals(theirs, p.effect, "and keeps theirs");

        p.effect = null;
        n.set(p.player, true);
        p.effect = theirs; // drank a potion while zoomed
        n.set(p.player, false);
        assertEquals(theirs, p.effect);

        p.effect = null;
        n.set(p.player, true);
        p.effect = new ZoomNightVision.Effect(0, 300, true, false, false);
        n.refresh(p.player);
        assertEquals(ZoomNightVision.DURATION, p.effect.duration(), "topped up while zoomed");
        p.effect = null;
        n.refresh(p.player);
        assertTrue(p.effect != null, "given again after milk");
        ZoomNightVision after = new ZoomNightVision(fx);
        after.restore(p.player);
        assertNull(p.effect, "a scope's night vision left from a crash goes on joining");
        p.effect = theirs;
        after.restore(p.player);
        assertEquals(theirs, p.effect, "the player's own stays");
    }
}
