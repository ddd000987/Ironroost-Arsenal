package tw.sunlittown.ironroost.target;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.target.HealTargets.Option;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Whom healing units heal: the file's defaults, the owner's choices, and what the server locks. */
class HealTargetsTest {

    private final YamlConfiguration file = new YamlConfiguration();
    private final Map<String, String> choices = new HashMap<>();

    @Test
    void aUnitNobodyChangedFollowsTheFile() {
        assertEquals(Friends.Who.DEFAULT, HealTargets.read(null).who(choices));
        file.set("heal.trusted", false);
        file.set("owner-first", true);
        HealTargets t = HealTargets.read(file);
        assertFalse(t.who(choices).trusted());
        assertTrue(t.on(Option.OWNER_FIRST, choices));
    }

    @Test
    void theOwnersChoiceWinsUnlessTheServerLocksIt() {
        HealTargets.read(file).flip(Option.OWNER, choices);
        assertFalse(HealTargets.read(file).who(choices).owner());
        file.set("player-can-change.owner", false);
        HealTargets locked = HealTargets.read(file);
        assertFalse(locked.mayChange(Option.OWNER));
        assertTrue(locked.who(choices).owner(), "the file's value, whatever was saved before");
    }

    @Test
    void theTownSwitchKeepsToWhatTheFileAllows() {
        file.set("heal.allies", false);
        HealTargets t = HealTargets.read(file);
        assertTrue(t.who(choices).sameTown());
        assertFalse(t.who(choices).allies());
        t.flip(Option.TOWN, choices);
        assertFalse(t.who(choices).sameTown() || t.who(choices).sameNation());
        file.set("heal.same-town", false);
        file.set("heal.same-nation", false);
        choices.clear();
        HealTargets off = HealTargets.read(file);
        assertFalse(off.on(Option.TOWN, choices));
        off.flip(Option.TOWN, choices);
        assertTrue(off.who(choices).sameTown() && off.who(choices).allies(), "all three when the file has none on");
    }

    @Test
    void everythingOffIsNobody() {
        HealTargets t = HealTargets.read(file);
        for (Option o : new Option[] {Option.OWNER, Option.TRUSTED, Option.PETS}) {
            t.flip(o, choices);
        }
        assertTrue(t.nobody(choices, false), "the town switch counts for nothing without a town plugin");
        assertFalse(t.nobody(choices, true));
    }
}
