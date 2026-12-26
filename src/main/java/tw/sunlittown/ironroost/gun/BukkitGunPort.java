package tw.sunlittown.ironroost.gun;

import io.papermc.paper.persistence.PersistentDataContainerView;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import tw.sunlittown.turrets.platform.ProjectileDisplay;
import tw.sunlittown.turrets.platform.ProjectileLook;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The guns' {@link GunPort} on a real server: gun items carry their {@link GunItemData} in the item's persistent data
 * under the {@code ironroost} namespace, and their model. Main thread only.
 */
public final class BukkitGunPort implements GunPort {

    @Override
    public Optional<GunStack> held(Player p, Hand hand) {
        return at(p, slot(p, hand));
    }

    @Override
    public int slot(Player p, Hand hand) {
        return hand == Hand.OFF ? OFF_HAND_SLOT : p.getInventory().getHeldItemSlot();
    }

    @Override
    public Optional<GunStack> at(Player p, int slot) {
        ItemStack item = item(p.getInventory(), slot);
        Optional<GunItemData.Read> read = read(item);
        if (read.isEmpty()) {
            return Optional.empty();
        }
        if (read.get().repaired()) {
            rewrite(item, read.get().stack()); // a missing id must not come out new on every look
        }
        return Optional.of(read.get().stack());
    }

    private static ItemStack item(PlayerInventory inv, int slot) {
        return slot < 0 || slot >= inv.getSize() ? null : inv.getItem(slot);
    }

    @Override
    public boolean write(Player p, int slot, GunStack stack) {
        ItemStack item = item(p.getInventory(), slot);
        if (read(item).isEmpty()) {
            return false;
        }
        rewrite(item, stack);
        return true;
    }

    @Override
    public boolean writeBack(Player p, GunStack stack) {
        PlayerInventory inv = p.getInventory();
        int held = inv.getHeldItemSlot();
        if (writeIfSame(inv, held, stack) || writeIfSame(inv, OFF_HAND_SLOT, stack)) {
            return true;
        }
        for (int slot = 0; slot < inv.getSize(); slot++) {
            if (slot != held && slot != OFF_HAND_SLOT && writeIfSame(inv, slot, stack)) {
                return true;
            }
        }
        return false;
    }

    private boolean writeIfSame(PlayerInventory inv, int slot, GunStack stack) {
        ItemStack item = item(inv, slot);
        Optional<GunItemData.Read> read = read(item);
        if (read.isEmpty() || !read.get().stack().gunId().equals(stack.gunId())) {
            return false;
        }
        if (!read.get().stack().equals(stack)) {
            rewrite(item, stack);
        }
        return true;
    }

    @Override
    public void rotateView(Player p, float yaw, float pitchUp) {
        ViewRotation.turn(p, yaw, pitchUp);
    }

    // ------------------------------------------------------------------ zoom

    private final tw.sunlittown.ironroost.gun.scope.ZoomNightVision night = new tw.sunlittown.ironroost.gun.scope.ZoomNightVision();
    private final tw.sunlittown.ironroost.gun.scope.ZoomDriver attributeZoom = new tw.sunlittown.ironroost.gun.scope.AttributeZoom(night);
    private final tw.sunlittown.ironroost.gun.scope.ZoomDriver walkSpeedZoom = new tw.sunlittown.ironroost.gun.scope.WalkSpeedZoom(night);
    private tw.sunlittown.ironroost.gun.scope.ZoomDriver packetZoom;
    private tw.sunlittown.ironroost.gun.scope.ZoomDriver zoom = attributeZoom;
    /** Set during PacketEvents' disable event, when it still counts as enabled (Paper calls the event first). */
    private boolean packetEventsLeaving;

    @Override
    public void packetEventsLeaving(boolean leaving) {
        packetEventsLeaving = leaving;
    }

    /** Whether PacketEvents may be (or stay) hooked: there, enabled, and not in the middle of being switched off. */
    static boolean packetEventsUsable(org.bukkit.plugin.Plugin pe, boolean leaving) {
        return pe != null && pe.isEnabled() && !leaving;
    }

    @Override
    public tw.sunlittown.ironroost.gun.scope.ZoomMethod selectZoom(tw.sunlittown.ironroost.gun.scope.ZoomMethod wanted,
                                                                  List<String> notes) {
        boolean wantsPackets = wanted == tw.sunlittown.ironroost.gun.scope.ZoomMethod.AUTO
                || wanted == tw.sunlittown.ironroost.gun.scope.ZoomMethod.PACKETEVENTS;
        String why = null;
        if (wantsPackets) {
            why = openPacketEvents();
        } else {
            closePacketEvents();
        }
        tw.sunlittown.ironroost.gun.scope.ZoomMethod used = tw.sunlittown.ironroost.gun.scope.ZoomMethod.resolve(wanted, packetZoom != null);
        zoom = switch (used) {
            case PACKETEVENTS -> packetZoom;
            case WALKSPEED -> walkSpeedZoom;
            default -> attributeZoom;
        };
        if (wantsPackets && why != null) {
            notes.add(why);
        }
        return used;
    }

    /** Hooks PacketEvents if it is enabled; null when the hook is ready, else why not. */
    private String openPacketEvents() {
        org.bukkit.plugin.Plugin pe = org.bukkit.Bukkit.getPluginManager().getPlugin("packetevents");
        if (!packetEventsUsable(pe, packetEventsLeaving)) {
            closePacketEvents(); // while it is leaving its API still works, so its listener is taken off cleanly
            return pe != null && packetEventsLeaving ? "PacketEvents is being switched off" : "PacketEvents is not installed";
        }
        if (packetZoom != null) {
            return null;
        }
        try {
            String[] why = new String[1];
            packetZoom = PacketHook.create(why);
            return packetZoom == null ? why[0] : null;
        } catch (LinkageError | RuntimeException e) {
            packetZoom = null;
            return "PacketEvents could not be used (" + e + ")";
        }
    }

    private void closePacketEvents() {
        if (packetZoom != null) {
            packetZoom.close();
            packetZoom = null;
        }
    }

    /** In its own class so PacketEvents' classes are only loaded once the plugin was found (like the PAPI expansion). */
    private static final class PacketHook {
        static tw.sunlittown.ironroost.gun.scope.ZoomDriver create(String[] why) {
            return tw.sunlittown.ironroost.hooks.PacketEventsZoom.create(why);
        }
    }

    @Override
    public void setZoom(Player p, double level) {
        if (zoom == packetZoom && packetEventsGone()) {
            if (level < ZoomMath.MIN_LEVEL) {
                p.setWalkSpeed(p.getWalkSpeed()); // sends the real abilities again: the client's view goes back
            }
            return;
        }
        zoom.zoom(p, level);
    }

    @Override
    public void nightVision(Player p, boolean on) {
        if (zoom == packetZoom && packetEventsGone()) {
            if (!on && !p.hasPotionEffect(org.bukkit.potion.PotionEffectType.NIGHT_VISION)) {
                // the made-up effect can only be taken away by the server telling the client an effect ended
                p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.NIGHT_VISION, 1, 0,
                        true, false, false));
                p.removePotionEffect(org.bukkit.potion.PotionEffectType.NIGHT_VISION);
            }
            return;
        }
        zoom.nightVision(p, on);
    }

    /** PacketEvents was hooked but has been switched off since: its API can't send anything now. */
    private boolean packetEventsGone() {
        org.bukkit.plugin.Plugin pe = org.bukkit.Bukkit.getPluginManager().getPlugin("packetevents");
        return pe == null || !pe.isEnabled();
    }

    @Override
    public void keepZoom(Player p) {
        night.refresh(p);
    }

    @Override
    public void restoreView(Player p) {
        attributeZoom.restore(p);
        walkSpeedZoom.restore(p);
    }

    @Override
    public ItemStack create(GunStack stack, GunLook look) {
        ItemStack item = ItemStack.of(baseItem(look));
        item.editMeta(meta -> {
            decorate(meta, look);
            if (look.stackSize() > 1 && item.getType().getMaxDurability() > 0) {
                meta.setMaxStackSize(1); // the game refuses an item that both wears out and stacks
            }
            GunItemData.write(new Store(meta.getPersistentDataContainer()), stack);
            showAmmoBar(meta, stack);
        });
        SpearHold.disarm(item);
        return item;
    }

    private static Material baseItem(GunLook look) {
        Material m = Material.matchMaterial(look.material() == null ? "" : look.material().toUpperCase(Locale.ROOT));
        return m == null || !m.isItem() || m.isAir() ? Material.FEATHER : m;
    }

    // ------------------------------------------------------------------ ammo bar and shop icons

    private java.util.function.ToIntFunction<String> ammoBarSize = id -> 0;
    private java.util.function.Function<GunStack, List<net.kyori.adventure.text.Component>> loreUpdater;

    @Override
    public void ammoBarSizes(java.util.function.ToIntFunction<String> magazineSize) {
        this.ammoBarSize = magazineSize == null ? id -> 0 : magazineSize;
    }

    @Override
    public void loreOnWrite(java.util.function.Function<GunStack, List<net.kyori.adventure.text.Component>> lore) {
        this.loreUpdater = lore;
    }

    private void updateLore(ItemMeta meta, GunStack stack) {
        if (loreUpdater == null) {
            return;
        }
        List<net.kyori.adventure.text.Component> lore = loreUpdater.apply(stack);
        if (lore != null) {
            meta.lore(lore.isEmpty() ? null : lore);
        }
    }

    /**
     * Shows a gun's remaining magazine rounds on the item's durability bar ({@link AmmoBar}): full magazine is damage
     * 1 of {@link AmmoBar#MAX_DAMAGE} (so the full green bar is visible), empty is {@code MAX_DAMAGE - 1} (so it never
     * breaks). Items without a magazine or stacks of grenades clear the bar.
     */
    private void showAmmoBar(ItemMeta meta, GunStack stack) {
        int mag = Math.max(0, ammoBarSize.applyAsInt(stack.typeId()));
        AmmoBar.apply(meta, stack.magazine(), mag);
    }

    @Override
    public boolean showAmmoBar(Player p, int slot, java.util.UUID gunId, int rounds, int magazine) {
        ItemStack item = item(p.getInventory(), slot);
        Optional<GunItemData.Read> read = read(item);
        if (read.isEmpty() || !read.get().stack().gunId().equals(gunId)) {
            return false;
        }
        if (AmmoBar.matches(item.getItemMeta(), rounds, magazine)) {
            return false; // unchanged: the item isn't touched (no update sent to the client)
        }
        item.editMeta(meta -> AmmoBar.apply(meta, rounds, magazine));
        return true;
    }

    @Override
    public ItemStack icon(GunLook look, net.kyori.adventure.text.Component name,
                          List<net.kyori.adventure.text.Component> lore, boolean glow) {
        ItemStack item = ItemStack.of(baseItem(look));
        item.editMeta(meta -> {
            decorate(meta, new GunLook(name, lore, look.material(), look.model(), look.modelMode(), 1));
            if (glow) {
                meta.setEnchantmentGlintOverride(true);
            }
        });
        return item; // no gun data: a menu icon is never a gun
    }

    @Override
    public int amountAt(Player p, int slot) {
        ItemStack item = item(p.getInventory(), slot);
        return item == null || item.isEmpty() || read(item).isEmpty() ? 0 : item.getAmount();
    }

    /** Puts a gun's look on an item's meta: name, description, one per stack, and its model. */
    static void decorate(ItemMeta meta, GunLook look) {
        meta.displayName(look.name());
        meta.lore(look.lore().isEmpty() ? null : look.lore());
        meta.setMaxStackSize(look.stackSize());
        // a tool used as the base item (so players without the pack can tell the guns apart) would show its attack
        // damage and speed, which mean nothing for a gun
        meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
        if (look.model() == null || look.model().isEmpty()) {
            return;
        }
        if (look.modelMode() == ModelMode.ITEM_MODEL) {
            meta.setItemModel(new NamespacedKey(ModelMode.NAMESPACE, ModelMode.itemModelPath(look.model())));
        } else {
            CustomModelDataComponent cmd = meta.getCustomModelDataComponent();
            cmd.setStrings(List.of(ModelMode.customModelData(look.model())));
            meta.setCustomModelDataComponent(cmd);
        }
    }

    @Override
    public boolean modelStrings(Player p, int slot, java.util.UUID gunId, List<String> strings) {
        ItemStack item = item(p.getInventory(), slot);
        Optional<GunItemData.Read> read = read(item);
        if (read.isEmpty() || !read.get().stack().gunId().equals(gunId)) {
            return false;
        }
        return modelStrings(item, strings);
    }

    @Override
    public List<String> modelStrings(Player p, int slot, java.util.UUID gunId) {
        ItemStack item = item(p.getInventory(), slot);
        Optional<GunItemData.Read> read = read(item);
        if (read.isEmpty() || !read.get().stack().gunId().equals(gunId)) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        return meta.hasCustomModelDataComponent() ? List.copyOf(meta.getCustomModelDataComponent().getStrings()) : List.of();
    }

    @Override
    public boolean modelStrings(ItemStack item, List<String> strings) {
        if (item == null || item.isEmpty() || read(item).isEmpty()) {
            return false;
        }
        ItemMeta now = item.getItemMeta();
        List<String> had = now.hasCustomModelDataComponent() ? now.getCustomModelDataComponent().getStrings() : List.of();
        if (had.equals(strings)) {
            return false; // unchanged: the item isn't touched (no update sent to the client)
        }
        item.editMeta(meta -> {
            CustomModelDataComponent cmd = meta.getCustomModelDataComponent();
            cmd.setStrings(strings);
            meta.setCustomModelDataComponent(cmd);
        });
        return true;
    }

    @Override
    public void aimPose(Player p, boolean on) {
        AimPose.show(p, on, true);
    }

    @Override
    public void keepAimPose(Player p, boolean others) {
        AimPose.show(p, true, others);
    }

    @Override
    public boolean isAimPose(ItemStack item) {
        return AimPose.is(item);
    }

    @Override
    public boolean stillArm(Player p, int slot, java.util.UUID gunId) {
        ItemStack item = item(p.getInventory(), slot);
        Optional<GunItemData.Read> read = read(item);
        return read.isPresent() && read.get().stack().gunId().equals(gunId) && AimPose.stillArm(item);
    }

    @Override
    public Optional<GunItemData.Read> read(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(GunItemData.read(new Store(item.getPersistentDataContainer())));
    }

    @Override
    public void rewrite(ItemStack item, GunStack stack) {
        item.editMeta(meta -> {
            GunItemData.write(new Store(meta.getPersistentDataContainer()), stack);
            showAmmoBar(meta, stack);
            updateLore(meta, stack);
        });
    }

    @Override
    public void give(Player p, ItemStack item) {
        for (ItemStack left : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
    }

    @Override
    public Motion motion(Player p) {
        Location at = p.getLocation();
        boolean swimming = false;
        if (!p.isInsideVehicle()) {
            Block eye = p.getEyeLocation().getBlock();
            swimming = p.isSwimming() || eye.isLiquid() || eye.getBlockData() instanceof Waterlogged w && w.isWaterlogged();
        }
        Block feet = at.getBlock();
        Block below = feet.getRelative(BlockFace.DOWN);
        boolean airborne = !feet.isLiquid() && !below.isLiquid() && !feet.isCollidable() && !below.isCollidable();
        return new Motion(at.getX(), at.getY(), at.getZ(), swimming, airborne);
    }

    // ------------------------------------------------------------------ shooting

    private final BulletTracer tracer = new BulletTracer();
    private final java.util.Map<Long, ProjectileDisplay> bullets = new java.util.HashMap<>();

    @Override
    public tw.sunlittown.ironroost.gun.projectile.BulletWorld bulletWorld() {
        return tracer;
    }

    @Override
    public java.util.Set<GunSituation> targetSituations(org.bukkit.entity.LivingEntity target) {
        java.util.Set<GunSituation> s = java.util.EnumSet.noneOf(GunSituation.class);
        if (target instanceof Player p) {
            if (p.isSneaking()) s.add(GunSituation.SNEAKING);
            if (p.isSprinting()) s.add(GunSituation.SPRINTING);
        }
        if (target.isSwimming()) {
            s.add(GunSituation.SWIMMING);
        } else if (!target.isOnGround() && !target.isInsideVehicle() && !target.isInWater()) {
            s.add(GunSituation.IN_MIDAIR);
        } else {
            org.bukkit.util.Vector v = target.getVelocity();
            if (v.getX() * v.getX() + v.getZ() * v.getZ() > 1e-4 && !s.contains(GunSituation.SPRINTING)) {
                s.add(GunSituation.WALKING);
            }
        }
        return s;
    }

    @Override
    public void clearHurtCooldown(org.bukkit.entity.LivingEntity target) {
        if (target.isValid()) {
            target.setNoDamageTicks(0);
        }
    }

    @Override
    public void wearArmor(org.bukkit.entity.LivingEntity target, String slot, int amount, double roll) {
        org.bukkit.inventory.EntityEquipment eq = target.getEquipment();
        if (eq == null || amount <= 0) {
            return;
        }
        org.bukkit.inventory.EquipmentSlot es = org.bukkit.inventory.EquipmentSlot.valueOf(slot);
        ItemStack armor = eq.getItem(es);
        // an elytra protects nothing, and the game doesn't wear it down when its wearer is hurt
        if (armor == null || armor.getType() == org.bukkit.Material.ELYTRA || armor.getType().isAir()) {
            return;
        }
        ItemMeta meta = armor.getItemMeta();
        if (!(meta instanceof org.bukkit.inventory.meta.Damageable d) || meta.isUnbreakable()) {
            return;
        }
        int max = d.hasMaxDamage() ? d.getMaxDamage() : armor.getType().getMaxDurability();
        if (max <= 0) {
            return;
        }
        int unbreaking = meta.getEnchantLevel(org.bukkit.enchantments.Enchantment.UNBREAKING);
        if (!tw.sunlittown.ironroost.gun.damage.GunDamage.wears(unbreaking, roll)) {
            return;
        }
        int now = d.getDamage() + amount;
        if (now >= max) {
            eq.setItem(es, null);
            target.getWorld().playSound(target.getLocation(), org.bukkit.Sound.ENTITY_ITEM_BREAK, 1f, 1f);
            return;
        }
        d.setDamage(now);
        armor.setItemMeta(meta);
        eq.setItem(es, armor);
    }

    @Override
    public void showBullet(long id, org.bukkit.World world, org.bukkit.util.Vector at, org.bukkit.util.Vector motion,
                           String item, ProjectileLook look) {
        Material m = Material.matchMaterial(item == null ? "" : item);
        if (world == null || m == null || !m.isItem()) {
            return;
        }
        bullets.put(id, ProjectileDisplay.show(at.toLocation(world), motion, new ItemStack(m), look, look == null ? 1 : look.scale()));
    }

    @Override
    public void moveBullet(long id, org.bukkit.util.Vector to) {
        ProjectileDisplay d = bullets.get(id);
        if (d != null) {
            d.move(to.toLocation(d.entity().getWorld()));
        }
    }

    @Override
    public void burnBullet(long id) {
        ProjectileDisplay d = bullets.get(id);
        if (d != null) {
            d.burn();
        }
    }

    @Override
    public void hideBullet(long id) {
        ProjectileDisplay d = bullets.remove(id);
        if (d != null) {
            d.remove();
        }
    }

    @Override
    public void showBulletItem(long id, org.bukkit.World world, org.bukkit.util.Vector at, ItemStack item,
                               org.joml.Quaternionf turn, double radius) {
        if (world == null || item == null || item.isEmpty()) {
            return;
        }
        ItemStack one = item.clone();
        one.setAmount(1);
        bullets.put(id, ProjectileDisplay.thrown(at.toLocation(world), one, turn, (float) radius));
    }

    @Override
    public void turnBullet(long id, org.joml.Quaternionf turn) {
        ProjectileDisplay d = bullets.get(id);
        if (d != null) {
            d.turn(turn);
        }
    }

    // ------------------------------------------------------------------ explosions and throwing

    private final BukkitExplosions explosions = new BukkitExplosions();

    // ------------------------------------------------------------------ the other weapons

    @Override
    public void alsoHit(java.util.function.Predicate<org.bukkit.entity.Entity> alsoHit) {
        tracer.alsoHit(alsoHit);
        explosions.alsoHit(alsoHit);
    }

    @Override
    public void passThrough(java.util.function.BiPredicate<org.bukkit.entity.Entity, java.util.UUID> passes) {
        tracer.passThrough(passes);
    }

    /** The key of an effect name, or null if the name can't be a key (blank, or characters a key can't have). */
    private static NamespacedKey effectKey(String effect) {
        if (effect == null || effect.isBlank()) {
            return null;
        }
        try {
            return NamespacedKey.fromString(effect.trim().toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static org.bukkit.potion.PotionEffectType effectType(String effect) {
        NamespacedKey key = effectKey(effect);
        return key == null ? null : io.papermc.paper.registry.RegistryAccess.registryAccess()
                .getRegistry(io.papermc.paper.registry.RegistryKey.MOB_EFFECT).get(key);
    }

    @Override
    public boolean knownEffect(String effect) {
        if (effectKey(effect) == null) {
            return false; // a name that can't be a key is surely misspelt
        }
        try {
            return effectType(effect) != null;
        } catch (RuntimeException e) {
            return true; // the registry can't be read: don't warn about what can't be checked
        }
    }

    @Override
    public boolean addEffect(org.bukkit.entity.LivingEntity e, String effect, int ticks, int amplifier) {
        if (e == null || !e.isValid() || ticks <= 0) {
            return false;
        }
        org.bukkit.potion.PotionEffectType type = effectType(effect);
        if (type == null) {
            return false;
        }
        org.bukkit.potion.PotionEffect now = e.getPotionEffect(type);
        if (now != null && (now.getAmplifier() > amplifier
                || now.getAmplifier() == amplifier && (now.isInfinite() || now.getDuration() >= ticks))) {
            return true; // something stronger or longer is there already: keep it
        }
        return e.addPotionEffect(new org.bukkit.potion.PotionEffect(type, ticks, Math.max(0, amplifier)));
    }

    @Override
    public List<org.bukkit.Location> silenceShriekers(org.bukkit.Location around, double radius,
                                                      java.util.function.Predicate<org.bukkit.Location> allowed) {
        return BukkitExplosions.silenceShriekers(around, radius, allowed);
    }

    @Override
    public boolean isShrieker(org.bukkit.Location at) {
        return at.isChunkLoaded() && at.getBlock().getType() == org.bukkit.Material.SCULK_SHRIEKER;
    }

    @Override
    public Runnable holdStill(org.bukkit.entity.Mob mob) {
        return StandStill.hold(mob);
    }

    @Override
    public boolean fullHealth(Player p) {
        org.bukkit.attribute.AttributeInstance max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        return p.getHealth() >= (max == null ? 20 : max.getValue());
    }

    @Override
    public double heal(Player p, double amount) {
        if (p == null || p.isDead() || !(amount > 0)) { // NaN too
            return 0;
        }
        org.bukkit.attribute.AttributeInstance max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        double top = max == null ? 20 : max.getValue();
        double before = p.getHealth();
        double after = Math.min(top, before + amount);
        if (after <= before) {
            return 0;
        }
        p.setHealth(after);
        return after - before;
    }

    @Override
    public tw.sunlittown.ironroost.gun.explode.ExplosionWorld explosionWorld() {
        return explosions;
    }

    @Override
    public List<tw.sunlittown.ironroost.gun.explode.BlockSpot> explodeEvent(Player cause, org.bukkit.World world,
            org.bukkit.util.Vector origin, List<tw.sunlittown.ironroost.gun.explode.BlockSpot> blocks) {
        return BukkitExplosions.explodeEvent(cause, world, origin, blocks);
    }

    @Override
    public Object breakBlock(org.bukkit.World world, tw.sunlittown.ironroost.gun.explode.BlockSpot at, boolean regenerate,
                             boolean drop) {
        return BukkitExplosions.breakBlock(world, at, regenerate, drop);
    }

    @Override
    public boolean restoreBlock(Object broken) {
        return BukkitExplosions.restore(broken);
    }

    @Override
    public boolean blockLoaded(Object broken) {
        return BukkitExplosions.loaded(broken);
    }

    @Override
    public void push(org.bukkit.entity.LivingEntity e, org.bukkit.util.Vector velocity) {
        if (e.isValid()) {
            e.setVelocity(e.getVelocity().add(velocity));
        }
    }

    @Override
    public void setFire(org.bukkit.entity.LivingEntity e, int ticks) {
        if (e.isValid()) {
            e.setFireTicks(Math.max(e.getFireTicks(), ticks));
        }
    }

    @Override
    public boolean takeOne(Player p, int slot, java.util.UUID gunId) {
        PlayerInventory inv = p.getInventory();
        ItemStack item = item(inv, slot);
        Optional<GunItemData.Read> read = read(item);
        if (read.isEmpty() || !read.get().stack().gunId().equals(gunId) || item.getAmount() < 1) {
            return false;
        }
        if (p.getGameMode() == org.bukkit.GameMode.CREATIVE) {
            return true; // creative players keep their items, as with vanilla throwables
        }
        if (item.getAmount() == 1) {
            inv.setItem(slot, null);
        } else {
            item.setAmount(item.getAmount() - 1);
        }
        return true;
    }

    /** {@link GunItemData}'s values in an item's persistent data (read-only when given a view). */
    static final class Store implements GunItemData.Store {
        private final PersistentDataContainerView view;

        Store(PersistentDataContainerView view) {
            this.view = view;
        }

        private static NamespacedKey key(String k) {
            return new NamespacedKey(ModelMode.NAMESPACE, k);
        }

        public String getString(String k) {
            return view.has(key(k), PersistentDataType.STRING) ? view.get(key(k), PersistentDataType.STRING) : null;
        }

        public Integer getInt(String k) {
            return view.has(key(k), PersistentDataType.INTEGER) ? view.get(key(k), PersistentDataType.INTEGER) : null;
        }

        public void setString(String k, String value) {
            ((PersistentDataContainer) view).set(key(k), PersistentDataType.STRING, value);
        }

        public void setInt(String k, int value) {
            ((PersistentDataContainer) view).set(key(k), PersistentDataType.INTEGER, value);
        }
    }
}
