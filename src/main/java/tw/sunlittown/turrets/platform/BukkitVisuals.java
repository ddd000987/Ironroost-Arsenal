package tw.sunlittown.turrets.platform;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** The real server's {@link EntityActions} and {@link Visuals}. */
final class BukkitVisuals implements EntityActions, Visuals {

    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private final JavaPlugin plugin;
    private final NamespacedKey headKey;
    private final Map<UUID, UUID> heads = new ConcurrentHashMap<>();
    private final Map<UUID, HeadStyle> headStyles = new ConcurrentHashMap<>();
    private final Set<UUID> temporary = ConcurrentHashMap.newKeySet();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    BukkitVisuals(JavaPlugin plugin) {
        this.plugin = plugin;
        this.headKey = new NamespacedKey(plugin, "turret_head");
    }

    private void warnOnce(String key, String message) {
        if (warned.add(key)) {
            plugin.getLogger().warning(message);
        }
    }

    // ------------------------------------------------------------------ EntityActions

    private static double attr(LivingEntity e, Attribute a, double fallback) {
        AttributeInstance i = e.getAttribute(a);
        return i == null ? fallback : i.getValue();
    }

    @Override
    public Armor armor(LivingEntity e) {
        return new Armor(attr(e, Attribute.ARMOR, 0), attr(e, Attribute.ARMOR_TOUGHNESS, 0));
    }

    @Override
    public boolean blockingFrom(LivingEntity e, Location from) {
        if (!(e instanceof HumanEntity h) || !h.isBlocking() || from == null) {
            return false;
        }
        Vector facing = e.getLocation().getDirection().setY(0);
        Vector toSource = from.toVector().subtract(e.getLocation().toVector()).setY(0);
        if (facing.lengthSquared() < 1e-6 || toSource.lengthSquared() < 1e-6) {
            return true;
        }
        return facing.normalize().dot(toSource.normalize()) > 0;
    }

    @Override
    public void damageArmor(LivingEntity e, int amount) {
        if (amount <= 0 || e.getEquipment() == null) {
            return;
        }
        for (EquipmentSlot slot : ARMOR) {
            ItemStack item = e.getEquipment().getItem(slot);
            // an elytra protects nothing, and the game doesn't wear it down when its wearer is hurt
            if (item != null && !item.getType().isAir() && item.getType() != Material.ELYTRA) {
                e.damageItemStack(slot, amount);
            }
        }
    }

    @Override
    public void damageShield(LivingEntity e, int amount) {
        if (amount <= 0) {
            return;
        }
        EquipmentSlot hand = e.getActiveItemHand();
        ItemStack active = e.getActiveItem();
        if (hand != null && active != null && active.getType() == Material.SHIELD) {
            e.damageItemStack(hand, amount);
        }
    }

    private static PotionEffectType effect(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        NamespacedKey key = NamespacedKey.fromString(name.trim().toLowerCase(Locale.ROOT));
        return key == null ? null : RegistryAccess.registryAccess().getRegistry(RegistryKey.MOB_EFFECT).get(key);
    }

    @Override
    public boolean potion(LivingEntity e, String effect, int ticks, int amplifier, boolean particles, boolean icon) {
        PotionEffectType type = effect(effect);
        if (type == null) {
            warnOnce("effect " + effect, "Potion effect '" + effect + "' doesn't exist, skipped");
            return false;
        }
        e.addPotionEffect(new PotionEffect(type, Math.max(1, ticks), Math.max(0, amplifier), false, particles, icon));
        return true;
    }

    @Override
    public int effectLevel(LivingEntity e, String effect) {
        PotionEffectType type = effect(effect);
        PotionEffect p = type == null ? null : e.getPotionEffect(type);
        return p == null ? -1 : p.getAmplifier();
    }

    @Override
    public void setFire(LivingEntity e, int ticks) {
        e.setFireTicks(Math.max(e.getFireTicks(), ticks));
    }

    @Override
    public void freeze(LivingEntity e, int ticks) {
        // freezing wears off by 2 a tick outside powder snow, and only hurts while at the maximum
        e.setFreezeTicks(Math.max(e.getFreezeTicks(), e.getMaxFreezeTicks() + ticks * 2));
    }

    @Override
    public void push(LivingEntity e, Location from, double strength, double vertical) {
        if (from == null) {
            return;
        }
        Vector dir = e.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (dir.lengthSquared() < 1e-6) {
            dir = new Vector(0, 0, 0);
        } else {
            dir.normalize();
        }
        double resist = 1 - Math.min(1, attr(e, Attribute.KNOCKBACK_RESISTANCE, 0));
        Vector v = dir.multiply(strength * resist).setY(vertical * resist);
        e.setVelocity(e.getVelocity().add(v));
    }

    @Override
    public void consoleCommand(String command) {
        try {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
        } catch (RuntimeException ex) {
            warnOnce("command " + command, "Hit effect command failed: " + command + " (" + ex + ")");
        }
    }

    @Override
    public double maxHealth(LivingEntity e) {
        return attr(e, Attribute.MAX_HEALTH, 20);
    }

    @Override
    public boolean isTamedBy(LivingEntity e, UUID owner) {
        return e instanceof Tameable t && t.isTamed() && owner.equals(t.getOwnerUniqueId());
    }

    @Override
    public double meleeDamage(Player p) {
        return attr(p, Attribute.ATTACK_DAMAGE, 1);
    }

    // ------------------------------------------------------------------ Visuals

    /** Particle names already looked up (R5): a gun's trail asks for the same name for every point of every shot. */
    private final java.util.Map<String, java.util.Optional<Particle>> particles = new java.util.concurrent.ConcurrentHashMap<>();

    private Particle particle(String name) {
        if (name == null || name.isBlank() || name.equalsIgnoreCase("none")) {
            return null;
        }
        if (particles.size() > 512) {
            particles.clear();
        }
        return particles.computeIfAbsent(name, n -> java.util.Optional.ofNullable(lookUpParticle(n))).orElse(null);
    }

    private Particle lookUpParticle(String name) {
        try {
            Particle p = Particle.valueOf(name.trim().toUpperCase(Locale.ROOT));
            if (p.getDataType() != Void.class) {
                warnOnce("particle " + name, "Particle " + name + " needs extra data and can't be used here, skipped");
                return null;
            }
            return p;
        } catch (IllegalArgumentException ex) {
            warnOnce("particle " + name, "Particle '" + name + "' doesn't exist, skipped");
            return null;
        }
    }

    private ItemStack item(String material, String itemModel) {
        Material m = material == null ? null : Material.matchMaterial(material.trim());
        if (m == null || !m.isItem() || m.isAir()) {
            if (material != null && !material.equalsIgnoreCase("NONE")) {
                warnOnce("item " + material, "Item '" + material + "' doesn't exist, using STONE");
            }
            m = Material.STONE;
        }
        ItemStack item = new ItemStack(m);
        if (itemModel != null && !itemModel.isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(itemModel.trim().toLowerCase(Locale.ROOT));
            ItemMeta meta = item.getItemMeta();
            if (key != null && meta != null) {
                meta.setItemModel(key);
                item.setItemMeta(meta);
            }
        }
        return item;
    }

    @Override
    public void lob(Location from, Location to, int flightTicks, double arcHeight, ShellStyle style, Runnable onLand) {
        World w = from.getWorld();
        if (w == null || to.getWorld() == null || !w.equals(to.getWorld())) {
            onLand.run();
            return;
        }
        Particle trail = particle(style.trailParticle());
        ItemDisplay shell;
        if (style.item() != null && !style.item().equalsIgnoreCase("NONE")) {
            ItemStack stack = item(style.item(), style.itemModel());
            shell = w.spawn(from, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setItemStack(stack);
                d.setTeleportDuration(1);
                d.setBillboard(Display.Billboard.CENTER);
                d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                        new Vector3f(style.scale()), new Quaternionf()));
            });
            temporary.add(shell.getUniqueId());
        } else {
            shell = null;
        }
        Vector a = from.toVector();
        Vector delta = to.toVector().subtract(a);
        int total = Math.max(1, flightTicks);
        final int[] tick = {0};
        final BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            tick[0]++;
            double s = Math.min(1, tick[0] / (double) total);
            Vector p = a.clone().add(delta.clone().multiply(s)).add(new Vector(0, 4 * arcHeight * s * (1 - s), 0));
            Location at = p.toLocation(w);
            if (shell != null && shell.isValid()) {
                shell.teleport(at);
            }
            if (trail != null) {
                w.spawnParticle(trail, at, 1, 0, 0, 0, 0);
            }
            if (s >= 1) {
                task[0].cancel();
                if (shell != null) {
                    temporary.remove(shell.getUniqueId());
                    shell.remove();
                }
                onLand.run();
            }
        }, 1, 1);
    }

    @Override
    public void blast(Location at, double radius, BlastStyle style) {
        World w = at.getWorld();
        if (w == null) {
            return;
        }
        Particle p = particle(style.particle());
        if (p != null && style.particleCount() > 0) {
            double spread = Math.max(0, radius / 3);
            w.spawnParticle(p, at, style.particleCount(), spread, spread / 2, spread, 0);
        }
        play(w, at, style.sound(), style.volume(), style.pitch());
    }

    @Override
    public void breakBlocks(Location at, float power, boolean breakBlocks, boolean fire) {
        World w = at.getWorld();
        if (w != null && (breakBlocks || fire)) {
            w.createExplosion(at, power, fire, breakBlocks);
        }
    }

    @Override
    public void lightning(Location at) {
        World w = at.getWorld();
        if (w != null) {
            w.strikeLightningEffect(at); // only the look and sound: no damage, no fire
        }
    }

    @Override
    public void particle(Location at, String particle, int count, double spread) {
        Particle p = particle(particle);
        if (p != null && at.getWorld() != null && count > 0) {
            at.getWorld().spawnParticle(p, at, count, spread, spread, spread, 0);
        }
    }

    @Override
    public void sound(Location at, String sound, float volume, float pitch) {
        if (at.getWorld() != null) {
            play(at.getWorld(), at, sound, volume, pitch);
        }
    }

    /**
     * Plays a sound named in a config file; blank means none. The server reads the name as a key and throws on anything
     * else (capitals, spaces), which would stop whatever was going on (a turret or drone being destroyed), so such a
     * name is warned about once and not played. Every config-named sound goes through here.
     */
    void play(World w, Location at, String sound, float volume, float pitch) {
        if (sound == null || sound.isBlank()) {
            return;
        }
        if (NamespacedKey.fromString(sound) == null) {
            warnOnce("sound " + sound, "Sound '" + sound + "' isn't a sound name (write it like "
                    + "minecraft:entity.generic.explode), not played");
            return;
        }
        w.playSound(at, sound, volume, pitch);
    }

    @Override
    public void number(Location at, Component text, NumberStyle style, Collection<? extends Player> viewers) {
        World w = at.getWorld();
        if (w == null || (viewers != null && viewers.isEmpty())) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location where = at.clone().add((r.nextDouble() - 0.5) * style.spread(), 0, (r.nextDouble() - 0.5) * style.spread());
        TextDisplay d = w.spawn(where, TextDisplay.class, n -> {
            n.setPersistent(false);
            n.setVisibleByDefault(viewers == null);
            n.text(text);
            n.setBillboard(Display.Billboard.CENTER);
            n.setShadowed(style.shadow());
            n.setSeeThrough(style.seeThrough());
            n.setViewRange(style.viewRange());
            n.setBackgroundColor(org.bukkit.Color.fromARGB(0));
            n.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                    new Vector3f(style.scale()), new Quaternionf()));
        });
        if (viewers != null) {
            for (Player p : viewers) {
                p.showEntity(plugin, d);
            }
        }
        temporary.add(d.getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (d.isValid()) {
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(style.lifetimeTicks());
                d.setTransformation(new Transformation(new Vector3f(0, (float) style.rise(), 0), new Quaternionf(),
                        new Vector3f(style.scale()), new Quaternionf()));
            }
        }, 1);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            temporary.remove(d.getUniqueId());
            d.remove();
        }, style.lifetimeTicks() + 1L);
    }

    private ItemDisplay headEntity(UUID turret) {
        UUID id = heads.get(turret);
        Entity e = id == null ? null : Bukkit.getEntity(id);
        return e instanceof ItemDisplay d && d.isValid() ? d : null;
    }

    @Override
    public void head(UUID turret, BlockPos pos, HeadStyle style) {
        if (headEntity(turret) != null && style.equals(headStyles.get(turret))) {
            return;
        }
        removeHead(turret);
        World w = Bukkit.getWorld(pos.world());
        if (w == null) {
            return;
        }
        Location at = new Location(w, pos.x() + 0.5, pos.y() + style.height(), pos.z() + 0.5);
        ItemStack stack = item(style.item(), style.itemModel());
        ItemDisplay made = w.spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setItemStack(stack);
            d.setBillboard(Display.Billboard.FIXED);
            d.getPersistentDataContainer().set(headKey, PersistentDataType.STRING, turret.toString());
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                    new Vector3f(style.scale()), new Quaternionf()));
        });
        heads.put(turret, made.getUniqueId());
        headStyles.put(turret, style);
    }

    @Override
    public void aim(UUID turret, float yaw, float pitch, int turnTicks) {
        ItemDisplay d = headEntity(turret);
        HeadStyle style = headStyles.get(turret);
        if (d == null || style == null) {
            return;
        }
        Quaternionf rot = new Quaternionf().rotateY((float) Math.toRadians(-yaw)).rotateX((float) Math.toRadians(pitch));
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(Math.max(0, turnTicks));
        d.setTransformation(new Transformation(new Vector3f(), rot, new Vector3f(style.scale()), new Quaternionf()));
    }

    @Override
    public void removeHead(UUID turret) {
        ItemDisplay d = headEntity(turret);
        heads.remove(turret);
        headStyles.remove(turret);
        if (d != null) {
            d.remove();
        }
    }

    @Override
    public void removeAllHeads() {
        for (UUID turret : Set.copyOf(heads.keySet())) {
            removeHead(turret);
        }
        for (UUID id : Set.copyOf(temporary)) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) {
                e.remove();
            }
            temporary.remove(id);
        }
    }

    /** Heals up to the entity's maximum health. Returns how much it went up. */
    double heal(LivingEntity e, double amount) {
        if (amount <= 0 || e.isDead()) {
            return 0;
        }
        double max = maxHealth(e);
        double before = e.getHealth();
        double after = Math.min(max, before + amount);
        if (after > before) {
            e.setHealth(after);
        }
        return after - before;
    }
}
