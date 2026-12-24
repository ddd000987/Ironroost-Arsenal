package tw.sunlittown.ironroost;

import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IronroostPluginTest {

    private static Plugin plugin(String name, boolean enabled) {
        Plugin p = mock(Plugin.class);
        when(p.getName()).thenReturn(name);
        when(p.isEnabled()).thenReturn(enabled);
        return p;
    }

    @Test
    void aReplacedPluginThatIsNotEnabledYetIsStillFound() {
        // the server enables plugins one by one; SunlitTurrets loads after Ironroost-Arsenal, so it isn't enabled yet
        Plugin[] loaded = {plugin("Vault", true), plugin("Ironroost-Arsenal", false), plugin("SunlitTurrets", false),
                plugin("BattleDrones", true)};
        assertEquals(List.of("BattleDrones", "SunlitTurrets"),
                IronroostCore.replacedPluginsAmong(IronroostPlugin.installedPluginNames(loaded)));
    }
}
