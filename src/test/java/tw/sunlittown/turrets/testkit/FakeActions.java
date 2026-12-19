package tw.sunlittown.turrets.testkit;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.platform.EntityActions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Armour, shields, effects and pushes kept in maps, with logs of what the plugin did. */
public final class FakeActions implements EntityActions {

    public record Potion(LivingEntity target, String effect, int ticks, int amplifier) { }
    public record Push(LivingEntity target, double strength, double vertical) { }

    public final Map<LivingEntity, Armor> armor = new HashMap<>();
    public final Set<LivingEntity> blocking = new HashSet<>();
    public final Map<LivingEntity, Integer> armorWear = new HashMap<>();
    public final Map<LivingEntity, Integer> shieldWear = new HashMap<>();
    public final List<Potion> potions = new ArrayList<>();
    public final Map<LivingEntity, Map<String, Integer>> effectLevels = new HashMap<>();
    public final Map<LivingEntity, Integer> fire = new HashMap<>();
    public final Map<LivingEntity, Integer> frozen = new HashMap<>();
    public final List<Push> pushes = new ArrayList<>();
    public final List<String> commands = new ArrayList<>();
    public final Map<LivingEntity, Double> maxHealth = new HashMap<>();
    /** Health after healing (starts at the entity's own health). */
    public final Map<LivingEntity, Double> healed = new HashMap<>();
    public final Map<LivingEntity, UUID> tamedBy = new HashMap<>();
    public final Map<UUID, Double> melee = new HashMap<>();

    public Armor armor(LivingEntity e) { return armor.getOrDefault(e, Armor.NONE); }
    public boolean blockingFrom(LivingEntity e, Location from) { return blocking.contains(e); }
    public void damageArmor(LivingEntity e, int amount) { armorWear.merge(e, amount, Integer::sum); }
    public void damageShield(LivingEntity e, int amount) { shieldWear.merge(e, amount, Integer::sum); }

    public boolean potion(LivingEntity e, String effect, int ticks, int amplifier, boolean particles, boolean icon) {
        if (effect.equalsIgnoreCase("NOT_AN_EFFECT")) {
            return false;
        }
        potions.add(new Potion(e, effect.toUpperCase(java.util.Locale.ROOT), ticks, amplifier));
        effectLevels.computeIfAbsent(e, k -> new HashMap<>()).put(effect.toUpperCase(java.util.Locale.ROOT), amplifier);
        return true;
    }

    public int effectLevel(LivingEntity e, String effect) {
        return effectLevels.getOrDefault(e, Map.of()).getOrDefault(effect.toUpperCase(java.util.Locale.ROOT), -1);
    }

    public void setFire(LivingEntity e, int ticks) { fire.merge(e, ticks, Math::max); }
    public void freeze(LivingEntity e, int ticks) { frozen.merge(e, ticks, Math::max); }
    public void push(LivingEntity e, Location from, double strength, double vertical) { pushes.add(new Push(e, strength, vertical)); }
    public void consoleCommand(String command) { commands.add(command); }
    public double maxHealth(LivingEntity e) { return maxHealth.getOrDefault(e, 20.0); }
    public boolean isTamedBy(LivingEntity e, UUID owner) { return owner.equals(tamedBy.get(e)); }
    public double meleeDamage(Player p) { return melee.getOrDefault(p.getUniqueId(), 1.0); }

    double heal(LivingEntity e, double amount) {
        double now = healed.getOrDefault(e, e.getHealth());
        double after = Math.min(maxHealth(e), now + Math.max(0, amount));
        healed.put(e, after);
        return after - now;
    }
}
