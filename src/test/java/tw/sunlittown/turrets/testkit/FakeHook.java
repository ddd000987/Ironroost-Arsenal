package tw.sunlittown.turrets.testkit;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.hooks.ProtectionHook;
import tw.sunlittown.ironroost.target.Relation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A stand-in protection plugin (Lands, GriefPrevention…) kept in sets; add it to {@code FakePlatform.extraHooks}. */
public final class FakeHook implements ProtectionHook {

    public final String name;
    public boolean installed = true;
    /** True = calls to the plugin fail right now. */
    public boolean failing;
    /** Block columns "x,z" where PvP is off. */
    public final Set<String> noPvp = new HashSet<>();
    /** Animals that may not be hurt. */
    public final Set<UUID> protectedAnimals = new HashSet<>();
    /** "owner|other" → relation. */
    public final Map<String, Relation> relations = new HashMap<>();
    public int pvpCalls;
    /** Block columns "x,z" where nobody may build (G05: gun explosions break nothing there). */
    public final Set<String> noBuild = new HashSet<>();
    public int buildCalls;

    public FakeHook(String name) {
        this.name = name;
    }

    public FakeHook denyPvp(int x, int z) {
        noPvp.add(x + "," + z);
        return this;
    }

    public void relate(UUID owner, UUID other, Relation r) {
        relations.put(owner + "|" + other, r);
    }

    public String name() { return name; }
    public boolean installed() { return installed; }
    public boolean failing() { return failing; }

    public Answer pvp(UUID owner, Location at) {
        pvpCalls++;
        if (failing) return Answer.UNKNOWN;
        return noPvp.contains(at.getBlockX() + "," + at.getBlockZ()) ? Answer.DENY : Answer.ALLOW;
    }

    public Answer build(UUID player, Location at) {
        buildCalls++;
        if (failing) return Answer.UNKNOWN;
        return noBuild.contains(at.getBlockX() + "," + at.getBlockZ()) ? Answer.DENY : Answer.ALLOW;
    }

    public Answer harmAnimal(UUID owner, LivingEntity animal) {
        if (failing) return Answer.UNKNOWN;
        return protectedAnimals.contains(animal.getUniqueId()) ? Answer.DENY : Answer.ALLOW;
    }

    public Relation relation(UUID owner, UUID other) {
        return relations.getOrDefault(owner + "|" + other, Relation.NONE);
    }
}
