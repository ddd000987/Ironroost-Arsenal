package tw.sunlittown.turrets.platform;

import io.papermc.paper.event.entity.EntityKnockbackEvent;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.turrets.listener.SteadyHitListener;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Hits of fast weapons: they land during the target's hurt cooldown, leave it as it was and push nobody. */
class SteadyHitTest {

    private static LivingEntity target() {
        LivingEntity e = mock(LivingEntity.class);
        when(e.getUniqueId()).thenReturn(UUID.randomUUID());
        when(e.getNoDamageTicks()).thenReturn(17);
        when(e.getLastDamage()).thenReturn(6.0);
        return e;
    }

    private static BukkitPlatform platform() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getName()).thenReturn("ironroost");
        when(plugin.namespace()).thenReturn("ironroost");
        return new BukkitPlatform(plugin);
    }

    private static boolean pushed(BukkitPlatform platform, LivingEntity e) {
        var event = new EntityKnockbackEvent(e, EntityKnockbackEvent.Cause.DAMAGE, new Vector(0, 0, 1));
        new SteadyHitListener(platform::heldSteady).onKnockback(event);
        return !event.isCancelled();
    }

    @Test
    void theHitLandsAndTheCooldownStaysAsItWas() {
        BukkitPlatform platform = platform();
        LivingEntity zombie = target();
        LivingEntity other = target();
        DamageResult r = platform.ignoringHurtCooldown(zombie, () -> {
            assertFalse(pushed(platform, zombie));
            assertTrue(pushed(platform, other), "only the target of the hit is held");
            zombie.damage(2);
            return DamageResult.dealt(2);
        });
        assertEquals(DamageResult.dealt(2), r);
        InOrder order = inOrder(zombie);
        order.verify(zombie).setNoDamageTicks(0);
        order.verify(zombie).damage(2);
        order.verify(zombie).setNoDamageTicks(17);
        order.verify(zombie).setLastDamage(6.0);
        assertTrue(pushed(platform, zombie), "later hits push again");
    }

    @Test
    void aHitThatFailsLeavesNothingBehind() {
        BukkitPlatform platform = platform();
        LivingEntity zombie = target();
        assertThrows(IllegalStateException.class, () -> platform.ignoringHurtCooldown(zombie, () -> {
            throw new IllegalStateException("another plugin");
        }));
        verify(zombie).setNoDamageTicks(17);
        assertTrue(pushed(platform, zombie));
    }
}
