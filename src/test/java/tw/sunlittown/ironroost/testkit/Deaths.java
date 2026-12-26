package tw.sunlittown.ironroost.testkit;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.mockito.ArgumentCaptor;
import tw.sunlittown.ironroost.DeathMessages;
import tw.sunlittown.ironroost.IronroostCore;

import java.lang.reflect.Proxy;
import java.util.stream.Collectors;

import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Lets a player die to the hit being dealt now and reads what {@link DeathMessages} makes of it. */
public final class Deaths {

    private Deaths() {
    }

    /** {@code key|victim|killer|weapon}, or null if the game's own message stays. {@code cause} is null for no attacker. */
    public static String message(IronroostCore core, Player victim, Player cause, String messageId) {
        // a proxy, as Mockito would load the interface's constants, which need a running server
        DamageType type = (DamageType) Proxy.newProxyInstance(Deaths.class.getClassLoader(), new Class<?>[] {DamageType.class},
                (proxy, method, args) -> messageId);
        DamageSource source = mock(DamageSource.class);
        when(source.getDamageType()).thenReturn(type);
        when(source.getCausingEntity()).thenReturn(cause);
        PlayerDeathEvent event = mock(PlayerDeathEvent.class);
        when(event.getDamageSource()).thenReturn(source);
        when(event.getPlayer()).thenReturn(victim);
        named(victim);
        if (cause != null) {
            named(cause);
        }
        new DeathMessages(core).onDeath(event);
        ArgumentCaptor<Component> text = ArgumentCaptor.forClass(Component.class);
        verify(event, atMost(1)).deathMessage(text.capture());
        return text.getAllValues().isEmpty() ? null : read(text.getValue());
    }

    private static void named(Player p) {
        String name = p.getName();
        when(p.teamDisplayName()).thenReturn(Component.text(name));
    }

    private static String read(Component c) {
        TranslatableComponent t = (TranslatableComponent) c;
        return t.key() + "|" + t.arguments().stream().map(a -> name(a.asComponent())).collect(Collectors.joining("|"));
    }

    private static String name(Component c) {
        if (c instanceof TranslatableComponent t) {
            return t.key().equals("chat.square_brackets") ? "[" + name(t.arguments().getFirst().asComponent()) + "]" : t.key();
        }
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(c);
    }
}
