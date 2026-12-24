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
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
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
import java.util.List;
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
    /** Holds the head and base entities (and the floating texts). */
    private final TurretEntities entities;
    private final Map<UUID, HeadStyle> headStyles = new ConcurrentHashMap<>();
    private final Map<UUID, Float> baseYaws = new ConcurrentHashMap<>();
    /** Where the moving barrels of heads that have some were last put. */
    private final Map<UUID, Barrels> barrels = new ConcurrentHashMap<>();
    /** The last pose sent of each part of a head that turns and tilts. */
    private final Map<UUID, Map<TurretEntities.Part, Transformation>> poses = new ConcurrentHashMap<>();
    private final Set<UUID> temporary = ConcurrentHashMap.newKeySet();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private tw.sunlittown.ironroost.gun.pack.PackSoundRouter unitSoundRouter;

    /** Empty cases and the bullets of guns that hit at once, and the task that moves them while there are any. */
    private final ShotDisplays shots;
    private BukkitTask shotTask;

    void unitSoundRouter(tw.sunlittown.ironroost.gun.pack.PackSoundRouter router) {
        this.unitSoundRouter = router;
    }

    BukkitVisuals(JavaPlugin plugin) {
        this(plugin, new TurretEntities(plugin));
    }

    BukkitVisuals(JavaPlugin plugin, TurretEntities entities) {
        this.plugin = plugin;
        this.entities = entities;
        this.shots = new ShotDisplays(mark -> {
            ItemStack stack = item(BASE_ITEM, "", mark);
            stack.editMeta(meta -> meta.setItemModel(NamespacedKey.fromString(NO_LOOK)));
            return stack;
        }, p -> unitSoundRouter != null && unitSoundRouter.hasPack(p), (p, d) -> p.showEntity(plugin, d),
                Bukkit::getCurrentTick, new java.util.SplittableRandom());
    }

    // ------------------------------------------------------------------ cases and bullets

    @Override
    public void shotStyle(ShotStyle style) {
        shots.style(style);
    }

    @Override
    public void casing(UUID unit, Casing kind, Location at) {
        shots.casing(unit, kind, at);
        moveShots();
    }

    @Override
    public void bullet(UUID unit, Location from, LivingEntity target, boolean hit) {
        Location to = tw.sunlittown.turrets.combat.TargetSelector.aimPoint(target).clone();
        shots.bullet(unit, from, hit ? to : to.add(0.6, 0.3, -0.6)); // a miss goes beside it, as its line does
        moveShots();
    }

    /** One task moves all of them, and only while there are any. */
    private void moveShots() {
        if (shotTask != null || !shots.busy()) {
            return;
        }
        shotTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            shots.tick();
            if (!shots.busy()) {
                shotTask.cancel();
                shotTask = null;
            }
        }, 1, 1);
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
            if (item != null && item.getType() != Material.ELYTRA && !item.isEmpty()) {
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
        return item(material, itemModel, "");
    }

    private ItemStack item(String material, String itemModel, String customModelData) {
        Material m = material == null ? null : Material.matchMaterial(material.trim());
        boolean fallback = false;
        if (m == null || !m.isItem() || m.isAir()) {
            if (material != null && !material.equalsIgnoreCase("NONE")) {
                warnOnce("item " + material, "Item '" + material + "' doesn't exist, using STONE");
            }
            m = Material.STONE;
            fallback = true;
        }
        ItemStack item = new ItemStack(m);
        String cmd = fallback ? "" : customModelData;
        if ((itemModel != null && !itemModel.isBlank()) || (cmd != null && !cmd.isBlank())) {
            ItemMeta meta = item.getItemMeta();
            if (applyItemLook(meta, itemModel, cmd)) {
                item.setItemMeta(meta);
            }
        }
        return item;
    }

    /** Applies an explicit {@code item_model} override or else a {@code custom_model_data} string to item meta. */
    static boolean applyItemLook(ItemMeta meta, String itemModel, String customModelData) {
        if (meta == null) {
            return false;
        }
        if (itemModel != null && !itemModel.isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(itemModel.trim().toLowerCase(Locale.ROOT));
            if (key != null) {
                meta.setItemModel(key);
                return true;
            }
            return false;
        }
        if (customModelData != null && !customModelData.isBlank()) {
            CustomModelDataComponent cmd = meta.getCustomModelDataComponent();
            cmd.setStrings(List.of(customModelData.trim()));
            meta.setCustomModelDataComponent(cmd);
            return true;
        }
        return false;
    }

    @Override
    public Shown show(Location at, Vector motion, ShellStyle style) {
        if (at.getWorld() == null || style.item() == null || style.item().equalsIgnoreCase("NONE")) {
            return Shown.NOTHING;
        }
        ProjectileDisplay shown = ProjectileDisplay.show(at, motion, item(style.item(), style.itemModel()), style.look(), style.scale());
        UUID id = shown.entity().getUniqueId();
        temporary.add(id);
        return new Shown() {
            @Override
            public void move(Location to) {
                shown.move(to);
            }

            @Override
            public void remove() {
                temporary.remove(id);
                shown.remove();
            }
        };
    }

    @Override
    public void lob(Location from, Location to, int flightTicks, double arcHeight, ShellStyle style, Runnable onLand) {
        World w = from.getWorld();
        if (w == null || to.getWorld() == null || !w.equals(to.getWorld())) {
            onLand.run();
            return;
        }
        Particle trail = particle(style.trailParticle());
        Shown shell = show(from, to.toVector().subtract(from.toVector()), style);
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
            shell.move(at);
            if (trail != null) {
                w.spawnParticle(trail, at, 1, 0, 0, 0, 0);
            }
            if (s >= 1) {
                task[0].cancel();
                shell.remove();
                onLand.run();
            }
        }, 1, 1);
    }

    @Override
    public void blast(Location at, double radius, BlastStyle style) {
        blast(null, at, radius, style);
    }

    @Override
    public void blast(String weaponId, Location at, double radius, BlastStyle style) {
        World w = at.getWorld();
        if (w == null) {
            return;
        }
        Particle p = particle(style.particle());
        if (p != null && style.particleCount() > 0) {
            double spread = Math.max(0, radius / 3);
            w.spawnParticle(p, at, style.particleCount(), spread, spread / 2, spread, 0);
        }
        tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue packed =
                tw.sunlittown.ironroost.gun.pack.UnitSounds.blastCue(weaponId, style);
        tw.sunlittown.ironroost.gun.pack.PackSoundRouter router = unitSoundRouter;
        if (packed != null && router != null && style.sound() != null && NamespacedKey.fromString(style.sound()) != null) {
            router.play(at,
                    new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue(style.sound(), style.volume(), style.pitch()),
                    packed);
            return;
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

    private static final TurretEntities.Part[] HEAD_PARTS = {TurretEntities.Part.HEAD, TurretEntities.Part.BASE,
            TurretEntities.Part.SHELL, TurretEntities.Part.CLICK, TurretEntities.Part.LEFT, TurretEntities.Part.RIGHT,
            TurretEntities.Part.ROTOR};
    /** The empty look of nothing at all, which the resource pack fills in for the moving barrels. */
    static final String NO_LOOK = "minecraft:air";
    static final String BASE_ITEM = "BLUE_ICE";
    /**
     * Players without the pack would see the plain item of the base and the shell, so they are shown this small and this
     * far down (both as shares of the head's scale), inside the turret's own block. Their models undo both
     * (build-support/gun-assets/turrets.py).
     */
    static final float BASE_SCALE = 0.25f;
    static final float BASE_DROP = 1.2f;
    /** Turns smaller than this many degrees aren't sent for the base. */
    static final float BASE_MIN_TURN = 0.5f;

    private ItemDisplay headEntity(UUID turret) {
        return entities.usable(turret, TurretEntities.Part.HEAD, ItemDisplay.class);
    }

    /** The box that takes clicks on the upper half of a large turret: its side and height, on top of the block. */
    static final float CLICK_SIDE = 1f;
    static final float CLICK_HEIGHT = 1.1f;

    private ItemDisplay baseEntity(UUID turret) {
        return entities.usable(turret, TurretEntities.Part.BASE, ItemDisplay.class);
    }

    @Override
    public boolean head(UUID turret, BlockPos pos, HeadStyle style, float facing) {
        if (headEntity(turret) != null && style.equals(headStyles.get(turret))
                && (!hasBase(style) || baseEntity(turret) != null)
                && style.moving().stream().allMatch(m -> entities.usable(turret, part(m), ItemDisplay.class) != null)
                && (!style.large() || (entities.usable(turret, TurretEntities.Part.SHELL, ItemDisplay.class) != null
                        && entities.usable(turret, TurretEntities.Part.CLICK, Interaction.class) != null))) {
            return false;
        }
        removeHead(turret);
        World w = Bukkit.getWorld(pos.world());
        if (w == null) {
            return false;
        }
        Location at = new Location(w, pos.x() + 0.5, pos.y() + style.height(), pos.z() + 0.5);
        showHead(turret, pos, at, style, item(style.item(), style.itemModel(), style.customModelData()),
                hasBase(style) ? item(BASE_ITEM, "", style.customModelData() + "_base") : null,
                style.large() ? item(BASE_ITEM, "", style.customModelData() + "_shell") : null, facing);
        for (String moving : style.moving()) {
            ItemStack stack = item(BASE_ITEM, "", style.customModelData() + "_" + moving);
            stack.editMeta(meta -> meta.setItemModel(NamespacedKey.fromString(NO_LOOK)));
            showBarrel(turret, pos, at, style, stack, part(moving), facing);
        }
        return true;
    }

    @Override
    public boolean watched(UUID turret) {
        ItemDisplay head = headEntity(turret);
        return head == null || !head.getTrackedBy().isEmpty();
    }

    void showHead(UUID turret, BlockPos pos, Location at, HeadStyle style, ItemStack stack, ItemStack baseStack,
                  ItemStack shellStack, float facing) {
        World w = at.getWorld();
        removeHead(turret);
        ItemDisplay made = w.spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setItemStack(stack);
            d.setBillboard(Display.Billboard.FIXED);
            entities.mark(d, turret, TurretEntities.Part.HEAD);
            d.setTransformation(headTransformation(facing, 0f, style.scale(), 0f));
        });
        entities.track(turret, pos, TurretEntities.Part.HEAD, made);
        headStyles.put(turret, style);
        if (baseStack != null) {
            standing(turret, pos, at, style, baseStack, TurretEntities.Part.BASE, facing);
            baseYaws.put(turret, facing);
        }
        if (shellStack != null) {
            standing(turret, pos, at, style, shellStack, TurretEntities.Part.SHELL, facing);
            Location top = new Location(w, pos.x() + 0.5, pos.y() + 1.0, pos.z() + 0.5);
            Interaction click = w.spawn(top, Interaction.class, i -> {
                i.setPersistent(false);
                i.setInteractionWidth(CLICK_SIDE);
                i.setInteractionHeight(CLICK_HEIGHT);
                i.setResponsive(true);
                entities.mark(i, turret, TurretEntities.Part.CLICK);
            });
            entities.track(turret, pos, TurretEntities.Part.CLICK, click);
        }
    }

    static TurretEntities.Part part(String moving) {
        return TurretEntities.Part.valueOf(moving.toUpperCase(Locale.ROOT));
    }

    /** A barrel that moves on its own: it turns and tilts with the head. */
    void showBarrel(UUID turret, BlockPos pos, Location at, HeadStyle style, ItemStack stack, TurretEntities.Part part,
                    float facing) {
        ItemDisplay made = at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setItemStack(stack);
            d.setBillboard(Display.Billboard.FIXED);
            entities.mark(d, turret, part);
            d.setTransformation(headTransformation(facing, 0f, style.scale(), 0f));
        });
        entities.track(turret, pos, part, made);
    }

    /** A part that doesn't tilt. It is lit like the head: its entity is above the block, only its model is lower. */
    private void standing(UUID turret, BlockPos pos, Location at, HeadStyle style, ItemStack stack, TurretEntities.Part part,
                          float facing) {
        ItemDisplay made = at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setItemStack(stack);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setBillboard(Display.Billboard.FIXED);
            entities.mark(d, turret, part);
            d.setTransformation(baseTransformation(facing, style.scale()));
        });
        entities.track(turret, pos, part, made);
    }

    @Override
    public UUID turretOf(Entity entity) {
        return entities.turretOf(entity);
    }

    /** True for a bundled head whose base's plain item ends up inside the turret's block, where nobody sees it. */
    static boolean hasBase(HeadStyle style) {
        double at = style.height() - BASE_DROP * style.scale();
        return (style.itemModel() == null || style.itemModel().isBlank())
                && HeadStyle.BUNDLED.contains(style.customModelData()) && at >= 0.1 && at <= 0.9;
    }

    static Transformation baseTransformation(float yaw, float scale) {
        return new Transformation(new Vector3f(0f, -BASE_DROP * scale, 0f),
                new Quaternionf().rotateY((float) Math.toRadians(-yaw)), new Vector3f(BASE_SCALE * scale), new Quaternionf());
    }

    private void turnBase(UUID turret, float yaw, float scale, int turnTicks) {
        Float before = baseYaws.get(turret);
        if (before != null && Math.abs(yaw - before) < BASE_MIN_TURN) {
            return; // recoil and shots at a target that stands still don't move it
        }
        ItemDisplay base = baseEntity(turret);
        if (base == null) {
            return;
        }
        baseYaws.put(turret, yaw);
        base.setInterpolationDelay(0);
        base.setInterpolationDuration(turnTicks);
        base.setTransformation(baseTransformation(yaw, scale));
    }

    static Transformation headTransformation(float yaw, float pitch, float scale, float recoil) {
        return headTransformation(yaw, pitch, scale, recoil, 0f);
    }

    /** {@code turned}: degrees around the barrel's own middle, for a rotor. */
    static Transformation headTransformation(float yaw, float pitch, float scale, float recoil, float turned) {
        Quaternionf rot = new Quaternionf().rotateY((float) Math.toRadians(-yaw)).rotateX((float) Math.toRadians(pitch));
        float clampedRecoil = Math.max(0f, Math.min(recoil, 0.25f));
        Vector3f translation = clampedRecoil > 0f
                ? rot.transform(new Vector3f(0f, 0f, -clampedRecoil))
                : new Vector3f();
        return new Transformation(translation, rot, new Vector3f(scale),
                turned == 0f ? new Quaternionf() : new Quaternionf().rotateZ((float) Math.toRadians(turned)));
    }

    @Override
    public void aim(UUID turret, float yaw, float pitch, int turnTicks) {
        aim(turret, yaw, pitch, turnTicks, 0f);
    }

    @Override
    public void aim(UUID turret, float yaw, float pitch, int turnTicks, float recoil) {
        aim(turret, yaw, pitch, turnTicks, recoil, barrels.getOrDefault(turret, Barrels.REST));
    }

    @Override
    public void aim(UUID turret, float yaw, float pitch, int turnTicks, float recoil, Barrels at) {
        ItemDisplay d = headEntity(turret);
        HeadStyle style = headStyles.get(turret);
        if (d == null || style == null) {
            return;
        }
        pose(turret, TurretEntities.Part.HEAD, d, headTransformation(yaw, pitch, style.scale(), recoil), turnTicks);
        turnBase(turret, yaw, style.scale(), Math.max(0, turnTicks));
        if (style.moving().isEmpty()) {
            return;
        }
        barrels.put(turret, at);
        for (String moving : style.moving()) {
            TurretEntities.Part part = part(moving);
            ItemDisplay barrel = entities.usable(turret, part, ItemDisplay.class);
            if (barrel == null) {
                continue;
            }
            float back = part == TurretEntities.Part.LEFT ? at.left() : part == TurretEntities.Part.RIGHT ? at.right() : 0f;
            pose(turret, part, barrel, headTransformation(yaw, pitch, style.scale(), recoil + back * style.scale(),
                    part == TurretEntities.Part.ROTOR ? at.turned() : 0f), turnTicks);
        }
    }

    /**
     * Moves a part to its new pose. One that keeps its pose is left alone: told to start again without a new pose, the
     * game plays the part's last move once more, and a gun that stands still would twitch with every shot.
     */
    private void pose(UUID turret, TurretEntities.Part part, ItemDisplay d, Transformation to, int ticks) {
        if (to.equals(poses.computeIfAbsent(turret, id -> new ConcurrentHashMap<>()).put(part, to))) {
            return;
        }
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(Math.max(0, ticks));
        d.setTransformation(to);
    }

    @Override
    public void removeHead(UUID turret) {
        entities.remove(turret, HEAD_PARTS);
        headStyles.remove(turret);
        baseYaws.remove(turret);
        barrels.remove(turret);
        poses.remove(turret);
    }

    @Override
    public void forgetTurret(UUID turret, BlockPos pos) {
        removeHead(turret);
        entities.forget(turret, pos);
    }

    @Override
    public void tidy(UUID turret, BlockPos pos) {
        entities.reconcile(turret, pos);
    }

    @Override
    public void removeAllHeads() {
        entities.removeAll(HEAD_PARTS);
        headStyles.clear();
        baseYaws.clear();
        barrels.clear();
        poses.clear();
        shots.clear();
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
