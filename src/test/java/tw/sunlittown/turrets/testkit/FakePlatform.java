package tw.sunlittown.turrets.testkit;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.platform.Damager;
import tw.sunlittown.turrets.platform.Effects;
import tw.sunlittown.turrets.platform.Icons;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.TownBridge;
import tw.sunlittown.turrets.platform.TurretItems;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.type.TurretType;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A stand-in server for tests: one or more flat worlds kept in maps, entities that are Mockito mocks,
 * and logs of everything the plugin did (damage, effects, menus, drops, saves). Scheduled tasks are kept
 * so a test can run them by hand; "async" work runs at once.
 */
public final class FakePlatform implements Platform, WorldBridge, Damager, Effects, TurretItems, Icons,
        tw.sunlittown.turrets.platform.PlayerItems, tw.sunlittown.turrets.platform.Holograms,
        tw.sunlittown.ironroost.drone.DroneItems {

    public record Hit(LivingEntity target, double amount, String type) { }
    public record Icon(String material, String name, List<String> lore, boolean glow) { }
    public record Drop(BlockPos pos, ItemStack item) { }

    /** The named logger every fake platform's logger passes its records to (a test can listen there). */
    private static final Logger SHARED_LOGGER = Logger.getLogger("FakePlatform");

    static {
        SHARED_LOGGER.setUseParentHandlers(false);
    }

    /**
     * This platform's own logger, a child of the shared one. Not the named logger itself: named loggers live for the
     * whole run, and the handler added below would then keep every fake platform ever made in memory.
     */
    public final Logger logger = Logger.getAnonymousLogger();
    public final List<String> warnings = new ArrayList<>();
    /** Whether the gun resource pack's web server may listen (off: tests never bind ports unless they ask). */
    public boolean opensPorts;

    @Override
    public boolean mayOpenPorts() { return opensPorts; }
    public final Path dataFolder;
    public final Map<BlockPos, String> blocks = new HashMap<>();
    public final Set<String> unloadedChunks = new HashSet<>();
    public final List<LivingEntity> entities = new ArrayList<>();
    /** Entities that a wall hides from every turret. */
    public final Set<LivingEntity> behindWalls = new HashSet<>();
    public final List<Hit> hits = new ArrayList<>();
    public final List<String> effects = new ArrayList<>();
    public final List<Drop> drops = new ArrayList<>();
    public final Map<ItemStack, String> itemTypes = new IdentityHashMap<>();
    public final Map<ItemStack, Integer> itemAmounts = new IdentityHashMap<>();
    public final Map<ItemStack, Icon> icons = new IdentityHashMap<>();
    /** The pack pictures of menu buttons. */
    public final Map<ItemStack, String> arts = new java.util.IdentityHashMap<>();
    /** The lines under menu switches: 1 on, 0 off. */
    public final Map<ItemStack, Double> bars = new java.util.IdentityHashMap<>();
    public final Map<Player, MenuView> openMenus = new HashMap<>();
    /** Permissions declared at run time, with their default for everyone (false = nobody, operators included). */
    public final Map<String, Boolean> declaredPermissions = new HashMap<>();
    public final Map<UUID, Player> players = new LinkedHashMap<>();
    public final List<Runnable> repeating = new ArrayList<>();
    public final List<Long> repeatPeriods = new ArrayList<>();
    public final List<String> teleports = new ArrayList<>();
    public int asyncRuns;
    /** The clock the plugin sees; tests move it by hand. */
    public long now = 1_000_000L;
    /** Players who have played before but may be offline, by lower-case name. */
    public final Map<String, KnownPlayer> known = new HashMap<>();
    /** What each player holds: key is the player's id plus ":main" or ":off". */
    public final Map<String, String> held = new HashMap<>();
    public final FakeTowns towns = new FakeTowns();
    /** The economy (Vault); set {@code wallet.active = false} for a server without one. */
    public final FakeWallet wallet = new FakeWallet();
    /** Each player's inventory: slot → what is in it. */
    public final Map<UUID, Map<Integer, Stack>> inventories = new HashMap<>();
    /** What each item this platform made is (ammo and plain items), for checking what a player received. */
    public final Map<ItemStack, Stack> madeItems = new IdentityHashMap<>();
    /** The level stored on turret items. */
    public final Map<ItemStack, Integer> itemLevels = new IdentityHashMap<>();
    public final List<String> sounds = new ArrayList<>();
    /** API events called (newest last), and listeners a test (or a test plugin) added. */
    public final List<org.bukkit.event.Event> events = new ArrayList<>();
    public final List<java.util.function.Consumer<org.bukkit.event.Event>> eventListeners = new ArrayList<>();

    @Override
    public boolean listening(org.bukkit.event.HandlerList handlers) {
        return !eventListeners.isEmpty();
    }

    @Override
    public <E extends org.bukkit.event.Event> E callEvent(E event) {
        events.add(event);
        for (var l : List.copyOf(eventListeners)) {
            l.accept(event);
        }
        return event;
    }

    /** The API events of one class called so far. */
    public <E extends org.bukkit.event.Event> List<E> events(Class<E> kind) {
        return events.stream().filter(kind::isInstance).map(kind::cast).toList();
    }
    /** The floating text above each turret. */
    public static final class FakeHologram {
        public BlockPos pos;
        public Component text;
        public Style style;
        public boolean visibleToAll;
        public final Set<UUID> shownTo = new HashSet<>();
        public String plain() { return Lang.plain(text); }
    }
    public final Map<UUID, FakeHologram> holograms = new HashMap<>();
    public int hologramsMade;
    /** Positions of the taken-away turrets whose texts were to be swept. */
    public final List<BlockPos> forgottenTexts = new ArrayList<>();
    /** The block each player is looking at (for the "looking" display mode). */
    public final Map<UUID, BlockPos> looking = new HashMap<>();

    /** A town world kept in maps: which town owns a block, each player's town, plot owners, relations. */
    public static final class FakeTowns implements TownBridge {
        public boolean active = true;
        /** True = Towny is installed but its calls fail right now. */
        public boolean failing;
        /** Blocks in towns with PvP off. */
        public final java.util.Set<BlockPos> pvpOff = new java.util.HashSet<>();
        public final Map<BlockPos, String> townAt = new HashMap<>();
        public final Map<UUID, String> townOf = new HashMap<>();
        public final Map<BlockPos, UUID> plotOwner = new HashMap<>();
        /** Pairs of town ids "a|b" (both orders added by {@link #relate}). */
        public final Map<String, Relation> relations = new HashMap<>();

        public void relate(String a, String b, Relation r) { relations.put(a + "|" + b, r); relations.put(b + "|" + a, r); }
        public boolean active() { return active; }
        public boolean failing() { return failing; }
        public boolean pvpOff(BlockPos pos) { return failing || pvpOff.contains(pos); }
        public String townAt(BlockPos pos) { return townAt.get(pos); }
        public String townOf(UUID player) { return townOf.get(player); }
        public UUID plotOwner(BlockPos pos) { return plotOwner.get(pos); }
        public Relation relation(UUID a, UUID b) {
            String ta = townOf.get(a), tb = townOf.get(b);
            if (ta == null || tb == null) return Relation.NONE;
            if (ta.equals(tb)) return Relation.SAME_TOWN;
            return relations.getOrDefault(ta + "|" + tb, Relation.NONE);
        }
    }

    /** A stand-in for WorldGuard: the blocks (any height) where pvp is denied, or everything while failing. */
    public static final class FakeRegions implements tw.sunlittown.turrets.platform.RegionBridge {
        public boolean installed;
        public boolean failing;
        public final java.util.Set<String> pvpOffColumns = new java.util.HashSet<>();
        public void denyPvp(int x, int z) { pvpOffColumns.add(x + "," + z); }
        /** Region ids by block column "x,z". */
        public final Map<String, java.util.Set<String>> regionIds = new HashMap<>();
        public void region(int x, int z, String id) { regionIds.computeIfAbsent(x + "," + z, k -> new java.util.HashSet<>()).add(id); }
        public boolean active() { return installed; }
        public boolean failing() { return failing; }
        public boolean pvpOff(org.bukkit.Location at) {
            return failing || pvpOffColumns.contains(at.getBlockX() + "," + at.getBlockZ());
        }
        public java.util.Set<String> regionIds(org.bukkit.Location at) {
            if (failing) return null;
            java.util.Set<String> ids = new java.util.HashSet<>(regionIds.getOrDefault(at.getBlockX() + "," + at.getBlockZ(), java.util.Set.of()));
            ids.add("__global__");
            return ids;
        }
    }
    public final FakeRegions regions = new FakeRegions();
    /** Worlds whose own pvp setting is off. */
    public final java.util.Set<String> noPvpWorlds = new java.util.HashSet<>();
    public tw.sunlittown.turrets.platform.RegionBridge regions() { return regions; }
    public boolean worldPvp(String world) { return !noPvpWorlds.contains(world); }

    /** Puts a special item (renamed, with lore, or from another plugin) of a material in a player's slot. */
    public void putSpecialItem(Player p, int slot, String material, int amount) {
        inv(p).put(slot, new Stack(material, null, amount, true));
    }

    /** If false, {@link #towns()} answers like a server without Towny. */
    public boolean townyInstalled = false;
    public boolean lineCheckCalled;

    public FakePlatform(Path dataFolder) {
        this.dataFolder = dataFolder;
        BurstTurret.install(dataFolder);
        TestDrones.install(dataFolder);
        logger.setParent(SHARED_LOGGER);
        logger.setUseParentHandlers(true);
        logger.addHandler(new java.util.logging.Handler() {
            public void publish(java.util.logging.LogRecord r) {
                if (r.getLevel().intValue() >= java.util.logging.Level.WARNING.intValue()) {
                    warnings.add(r.getMessage());
                }
            }
            public void flush() { }
            public void close() { }
        });
    }

    /** Runs every repeating task once (the ticker and autosave). */
    public void runRepeating() {
        for (Runnable r : new ArrayList<>(repeating)) {
            r.run();
        }
    }

    // Platform
    public Logger logger() { return logger; }
    public Path dataFolder() { return dataFolder; }
    public YamlConfiguration yaml(String text) throws InvalidConfigurationException { return YamlCopies.of(text); }
    /** The bundled files read so far (an empty one = there is no such file): each test starts with the same ones. */
    private static final Map<String, Optional<byte[]>> RESOURCES = new java.util.concurrent.ConcurrentHashMap<>();
    public InputStream resource(String path) {
        return RESOURCES.computeIfAbsent(path, p -> {
            try (InputStream in = FakePlatform.class.getClassLoader().getResourceAsStream(p)) {
                return in == null ? Optional.empty() : Optional.of(in.readAllBytes());
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }).map(java.io.ByteArrayInputStream::new).orElse(null);
    }

    public Runnable repeat(Runnable task, long periodTicks) {
        if (periodTicks == refusedRepeatPeriod) {
            if (onRefusedRepeat != null) {
                onRefusedRepeat.run();
            }
            throw new IllegalStateException("scheduler refused the task");
        }
        repeating.add(task);
        repeatPeriods.add(periodTicks);
        return () -> {
            int i = repeating.indexOf(task);
            if (i >= 0) {
                repeating.remove(i);
                repeatPeriods.remove(i);
            }
        };
    }

    /** When true, "async" work waits in {@link #heldAsync} until a test runs it (a slow database, a stop under way). */
    public boolean holdAsync;
    public final List<Runnable> heldAsync = new ArrayList<>();

    public void async(Runnable task) {
        asyncRuns++;
        if (holdAsync) {
            heldAsync.add(task);
        } else {
            task.run();
        }
    }
    /** When true, work sent to the main thread waits in {@link #heldSync} until {@link #runHeldSync}. */
    public boolean holdSync;
    public final List<Runnable> heldSync = new ArrayList<>();

    @Override
    public void sync(Runnable task) {
        if (holdSync) {
            heldSync.add(task);
        } else {
            task.run();
        }
    }

    /** The next server tick: stops holding and runs what was held, in order. */
    public void runHeldSync() {
        holdSync = false;
        List<Runnable> run = new ArrayList<>(heldSync);
        heldSync.clear();
        run.forEach(Runnable::run);
    }

    /** When true, the caller counts as another thread (a scoreboard plugin asking from its own). */
    public boolean offMain;
    /** A repeating task with this period can't be scheduled (to make a start fail half way). */
    public long refusedRepeatPeriod = -1;
    /** Runs just before that refusal, to look at what is open at that moment. */
    public Runnable onRefusedRepeat;
    /** When true, the drone bodies can't be looked through, so the drone part fails to start. */
    public boolean failDroneStart;

    public boolean isMainThread() { return !offMain; }
    public Player player(UUID id) { return players.get(id); }
    public LivingEntity living(UUID id) {
        Player p = players.get(id);
        return p != null ? p : entities.stream().filter(e -> id.equals(e.getUniqueId())).findFirst().orElse(null);
    }
    public Player player(String name) {
        return players.values().stream().filter(p -> p.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
    }
    public Collection<? extends Player> onlinePlayers() { return players.values(); }
    public boolean isPlaceableBlock(String m) { return !m.equals("AIR") && !m.equals("NOT_A_BLOCK") && m.matches("[A-Z_]+"); }
    public WorldBridge worlds() { return this; }
    public Damager damager() { return this; }
    public Effects effects() { return this; }
    public TurretItems items() { return this; }
    public Icons icons() { return this; }
    public tw.sunlittown.turrets.platform.PlayerItems inventories() { return this; }
    public tw.sunlittown.turrets.platform.Holograms holograms() { return this; }
    public long nowMillis() { return now; }
    public tw.sunlittown.turrets.platform.Wallet wallet() { return wallet; }
    public KnownPlayer knownPlayer(String name) {
        for (Player p : players.values()) if (p.getName().equalsIgnoreCase(name)) return new KnownPlayer(p.getUniqueId(), p.getName());
        return known.get(name.toLowerCase(java.util.Locale.ROOT));
    }
    @Override
    public KnownPlayer knownPlayer(UUID id) {
        return known.values().stream().filter(k -> k.id().equals(id)).findFirst().orElse(null);
    }
    public String heldItem(Player p, boolean offHand) { return held.get(p.getUniqueId() + (offHand ? ":off" : ":main")); }
    public TownBridge towns() { return townyInstalled ? towns : TownBridge.NONE; }
    public void hold(Player p, String item, boolean offHand) { held.put(p.getUniqueId() + (offHand ? ":off" : ":main"), item); }
    public void openMenu(Player p, MenuView view) { openMenus.put(p, view); }
    public void closeMenu(Player p) { openMenus.remove(p); }
    public MenuView shownMenu(Player p) { return openMenus.get(p); }
    /** The last window that asked a player to type something, and where the answer goes. */
    public tw.sunlittown.turrets.platform.TextPrompt asked;
    public java.util.function.Consumer<String> answer;
    public void askText(Player p, tw.sunlittown.turrets.platform.TextPrompt prompt, java.util.function.Consumer<String> to) {
        openMenus.remove(p);
        asked = prompt;
        answer = to;
    }
    public void teleport(Player p, BlockPos pos) { teleports.add(p.getName() + "->" + pos); }

    // WorldBridge
    public boolean isLoaded(BlockPos pos) { return !unloadedChunks.contains(pos.world() + ":" + pos.chunkX() + ":" + pos.chunkZ()); }
    public void load(BlockPos pos) { unloadedChunks.remove(pos.world() + ":" + pos.chunkX() + ":" + pos.chunkZ()); }
    /** How often the plugin asked whether a turret's block is still there. */
    public int blockChecks;
    public boolean isBlock(BlockPos pos, String material) { blockChecks++; return material.equals(blocks.get(pos)); }
    public void setAir(BlockPos pos) { blocks.remove(pos); }
    public boolean isOpen(BlockPos pos) { return !blocks.containsKey(pos); }
    public Location muzzle(BlockPos pos, double height) { return new Location(Mocks.WORLD, pos.x() + 0.5, pos.y() + height, pos.z() + 0.5); }

    /** How high the flat ground is, for what is in the air. */
    public double ground = 64;

    public boolean clearBelow(org.bukkit.entity.Entity e, double depth) {
        return e.getLocation().getY() - depth >= ground;
    }

    /** How often the plugin asked for nearby entities (each target search asks once). */
    public int nearbyCalls;

    public Collection<LivingEntity> nearby(Location c, double r) {
        nearbyCalls++;
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : entities) {
            Location l = e.getLocation();
            if (Math.abs(l.getX() - c.getX()) <= r + 1 && Math.abs(l.getY() - c.getY()) <= r + 3 && Math.abs(l.getZ() - c.getZ()) <= r + 1) {
                out.add(e);
            }
        }
        return out;
    }

    public int sightChecks;

    public boolean clearLine(Location from, LivingEntity target) {
        lineCheckCalled = true;
        sightChecks++;
        return !behindWalls.contains(target);
    }

    public void drop(BlockPos pos, ItemStack item) { drops.add(new Drop(pos, item)); }

    // Damager and Effects
    public tw.sunlittown.ironroost.combat.DamageResult damage(LivingEntity target, double amount, TurretType type,
                                                              Location from, String damageType) {
        tw.sunlittown.ironroost.combat.DamageOutcome outcome = damageOutcome.apply(target);
        if (outcome != tw.sunlittown.ironroost.combat.DamageOutcome.DEALT
                && outcome != tw.sunlittown.ironroost.combat.DamageOutcome.KILLED) {
            refusedHits.add(new Hit(target, amount, type.id()));
            return new tw.sunlittown.ironroost.combat.DamageResult(outcome, 0);
        }
        hits.add(new Hit(target, amount, type.id()));
        damageTypes.add(damageType);
        if (onDamage != null) {
            onDamage.run();
        }
        return new tw.sunlittown.ironroost.combat.DamageResult(outcome, amount);
    }

    /**
     * What the server makes of each hit (another plugin may cancel it). DEALT by default; a test sets CANCELLED or
     * UNKNOWN to act as a protection plugin that cancels the damage event, or a server that sends none.
     */
    public java.util.function.Function<LivingEntity, tw.sunlittown.ironroost.combat.DamageOutcome> damageOutcome =
            e -> tw.sunlittown.ironroost.combat.DamageOutcome.DEALT;
    /** Hits the server didn't deal (cancelled or unknown), in order. */
    public final List<Hit> refusedHits = new ArrayList<>();

    /** Lands and GriefPrevention stand-ins (installed when added here). */
    public final List<tw.sunlittown.ironroost.hooks.ProtectionHook> extraHooks = new ArrayList<>();
    public List<tw.sunlittown.ironroost.hooks.ProtectionHook> protectionHooks() { return extraHooks; }

    // ------------------------------------------------------------------ drones

    /** A drone hit dealt in a player's name. */
    public record DroneHit(LivingEntity target, double amount, Player attacker, String damageType) { }
    public final List<DroneHit> droneHits = new ArrayList<>();

    /** Hits dealt whatever the target's hurt cooldown. */
    public int steadyHits;

    @Override
    public tw.sunlittown.ironroost.combat.DamageResult ignoringHurtCooldown(
            LivingEntity target, java.util.function.Supplier<tw.sunlittown.ironroost.combat.DamageResult> hit) {
        steadyHits++;
        return hit.get();
    }

    public tw.sunlittown.ironroost.combat.DamageResult damageBy(LivingEntity target, double amount, Player attacker,
                                                                Location from, String damageType) {
        tw.sunlittown.ironroost.combat.DamageOutcome outcome = damageOutcome.apply(target);
        if (outcome != tw.sunlittown.ironroost.combat.DamageOutcome.DEALT
                && outcome != tw.sunlittown.ironroost.combat.DamageOutcome.KILLED) {
            refusedHits.add(new Hit(target, amount, "drone"));
            return new tw.sunlittown.ironroost.combat.DamageResult(outcome, 0);
        }
        droneHits.add(new DroneHit(target, amount, attacker, damageType));
        droneDamageSources.add(tw.sunlittown.ironroost.drone.DroneDamage.current());
        if (onDamage != null) {
            onDamage.run();
        }
        return new tw.sunlittown.ironroost.combat.DamageResult(outcome, amount);
    }

    /** What {@code DroneDamage.current()} said while each drone hit was dealt. */
    public final List<tw.sunlittown.ironroost.drone.DroneDamage.Source> droneDamageSources = new ArrayList<>();

    /** Drone bodies kept in a list: they move where the plugin moves them; a test can make them vanish. */
    public static final class FakeBodies implements tw.sunlittown.ironroost.drone.DroneBodies {
        java.util.function.BooleanSupplier failStart = () -> false;
        public final List<FakeBody> spawned = new ArrayList<>();
        public boolean failSpawn;
        /** Lines between two points that a block stands on (checked by the pursuit's path check). */
        public java.util.function.BiPredicate<Location, Location> blocked = (a, b) -> false;

        /** True: drones turn to their target before they fire, as on a server. Most tests don't wait for that. */
        public boolean turnFirst;

        public Body spawn(Tag tag, Location at, Look look) {
            if (failSpawn) return null;
            FakeBody b = new FakeBody(tag, at.clone(), look);
            b.turnsFirst = turnFirst;
            spawned.add(b);
            return b;
        }
        /** Where a drone that breaks down lands; null: only the void below. */
        public java.util.function.UnaryOperator<Location> ground = l -> new Location(l.getWorld(), l.getX(), 64, l.getZ(), l.getYaw(), 0);
        /** What was put on the ground broken. */
        public final java.util.Set<FakeBody> broken = new java.util.HashSet<>();
        public Location floor(Location from) { return ground.apply(from); }
        public Body lay(Tag tag, Location at, Look look, boolean hurt) {
            Body b = spawn(tag, at, look);
            if (hurt && b != null) broken.add((FakeBody) b);
            return b;
        }
        public boolean clearPath(Location from, Location to) { return !blocked.test(from, to); }
        public Tag tagOf(org.bukkit.entity.Entity entity) {
            for (FakeBody b : spawned) if (entity != null && b.id.equals(entity.getUniqueId())) return b.tag;
            return null;
        }
        public int removeStray(java.util.function.BiPredicate<UUID, Long> alive) {
            if (failStart.getAsBoolean()) {
                throw new IllegalStateException("drone bodies broke");
            }
            int n = 0;
            for (FakeBody b : spawned) {
                if (b.valid && !alive.test(b.tag.unitId(), b.tag.generation())) { b.valid = false; n++; }
            }
            return n;
        }
        /** Bodies still in the world. */
        public List<FakeBody> alive() { return spawned.stream().filter(b -> b.valid).toList(); }
    }

    public static final class FakeBody implements tw.sunlittown.ironroost.drone.DroneBodies.Body {
        public final UUID id = UUID.randomUUID();
        public final tw.sunlittown.ironroost.drone.DroneBodies.Tag tag;
        public final tw.sunlittown.ironroost.drone.DroneBodies.Look look;
        public Location location;
        public boolean valid = true;
        public Location lookingAt;
        public int moves;
        public int shots;
        boolean turnsFirst;

        FakeBody(tw.sunlittown.ironroost.drone.DroneBodies.Tag tag, Location at, tw.sunlittown.ironroost.drone.DroneBodies.Look look) {
            this.tag = tag;
            this.location = at;
            this.look = look;
        }
        public Location location() { return location.clone(); }
        /** What mobs go for, if a test wants that. */
        public org.bukkit.entity.LivingEntity entity;
        public org.bukkit.entity.LivingEntity entity() { return entity; }
        public Location eye() { return location.clone(); }
        public Location breech() { return look.customModelData().equals("ironroost:drone/machine_gun") ? location.clone() : null; }
        public boolean valid() { return valid; }
        public void move(Location to) { location = to.clone(); moves++; }
        public void lookAt(Location target) { lookingAt = target; }
        public double off(Location target) {
            return turnsFirst ? tw.sunlittown.ironroost.drone.DroneBodies.Body.super.off(target) : 0;
        }
        public void fired() { shots++; }
        public void remove() { valid = false; }
        public UUID entityId() { return id; }
    }

    /** Players at the controls of their drone: a test presses the keys. */
    public static final class FakeSeats implements tw.sunlittown.ironroost.drone.DroneSeats {
        public Keys keys = Keys.NONE;
        /** How far the healing beams in a pilot's view reached, one for each tick. */
        public final List<Double> beams = new ArrayList<>();
        /** The fires a pilot saw in their view. */
        public final List<Location> flashes = new ArrayList<>();
        public Location eyes;
        public boolean refuses, taken = true;
        public int boarded, left;
        public org.bukkit.entity.Entity figure;
        private UUID pilot;
        /** The player who is being put back into their body. */
        public UUID returning;
        /** Who was put back into their body when they joined, and whose body no longer matters. */
        public final List<Player> broughtHome = new ArrayList<>(), forgotten = new ArrayList<>();

        public Seat board(Player p, Location at, tw.sunlittown.ironroost.drone.DroneBodies.Body drone) {
            if (refuses) return null;
            boarded++;
            eyes = at;
            pilot = p.getUniqueId();
            Location home = p.getLocation();
            return new Seat() {
                public boolean taken() { return taken; }
                public void move(Location to) { eyes = to; }
                public Keys keys() { return keys; }
                public boolean healBeam(float pitch, double far) { beams.add(far); return true; }
                public void flash(UUID unit, Location seen, double size) { flashes.add(seen); }
                public Location home() { return home.clone(); }
                public void leave() { left++; }
            };
        }
        public boolean moving(UUID player) { return false; }
        public boolean returning(UUID player) { return player.equals(returning); }
        public UUID standsFor(org.bukkit.entity.Entity e) { return e != null && e == figure ? pilot : null; }
        public void bringHome(Player p) { broughtHome.add(p); }
        public void forgetHome(Player p) { forgotten.add(p); }
    }

    public final FakeSeats seats = new FakeSeats();
    public tw.sunlittown.ironroost.drone.DroneSeats droneSeats() { return seats; }

    public final FakeBodies bodies = new FakeBodies();
    { bodies.failStart = () -> failDroneStart; }
    /** Gun items and players' hands for the guns. */
    public final tw.sunlittown.ironroost.testkit.FakeGunPort guns = new tw.sunlittown.ironroost.testkit.FakeGunPort();
    public tw.sunlittown.ironroost.gun.GunPort guns() { return guns; }
    public tw.sunlittown.ironroost.drone.DroneBodies droneBodies() { return bodies; }
    public tw.sunlittown.ironroost.drone.DroneItems droneItems() { return this; }

    /** Controllers this platform made, and what each player holds in each hand ("id:main", "id:off"). */
    public final java.util.Set<ItemStack> controllers = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    public final Map<String, ItemStack> handItems = new HashMap<>();

    public ItemStack controller(String material, Component name, List<Component> lore, double reach) {
        ItemStack item = mock(ItemStack.class);
        controllers.add(item);
        return item;
    }
    /** The frames a controller put around its holder's screen, in order. */
    public final List<Frame> frames = new ArrayList<>();
    public void frame(ItemStack controller, Frame frame) { if (isController(controller)) frames.add(frame); }
    public boolean isController(ItemStack item) { return item != null && controllers.contains(item); }
    public ItemStack held(Player player, boolean offHand) { return handItems.get(player.getUniqueId() + (offHand ? ":off" : ":main")); }
    /** Drone items and what is marked on them. */
    public final Map<ItemStack, Mark> droneMarks = new IdentityHashMap<>();
    public ItemStack drone(ItemStack look, Mark mark) {
        ItemStack item = made(new Stack("PLAYER_HEAD", null, 1, true));
        when(item.clone()).thenReturn(item);
        droneMarks.put(item, mark);
        return item;
    }
    public Mark drone(ItemStack item) { return item == null ? null : droneMarks.get(item); }
    public void clearHand(Player player, boolean offHand) { handItems.remove(player.getUniqueId() + (offHand ? ":off" : ":main")); }
    /** The world every player here is in. */
    public org.bukkit.World world(String name) { return "world".equals(name) ? Mocks.WORLD : null; }

    /** Puts a new controller in a player's hand. */
    public ItemStack giveController(Player p, boolean offHand) {
        ItemStack c = controller("GOLDEN_SPEAR", Component.empty(), List.of(), 48);
        handItems.put(p.getUniqueId() + (offHand ? ":off" : ":main"), c);
        return c;
    }

    public void shoot(TurretType.Effects e, String where, Location muzzle) { effects.add("shoot " + where); }
    public void beam(TurretType.Effects e, String where, Location from, LivingEntity target, boolean hit) {
        effects.add((hit ? "hit " : "miss ") + where);
    }

    /** The damage type of each hit, in the same order as {@link #hits}. */
    public final List<String> damageTypes = new ArrayList<>();

    public double heal(LivingEntity target, double amount) { return actions.heal(target, amount); }

    public final FakeActions actions = new FakeActions();
    public final FakeVisuals visuals = new FakeVisuals();
    public tw.sunlittown.turrets.platform.EntityActions actions() { return actions; }
    public tw.sunlittown.turrets.platform.Visuals visuals() { return visuals; }

    /** Called while damage is dealt, so a test can look at what is true at that moment. */
    public Runnable onDamage;
    public void sound(BlockPos pos, String sound, float volume, float pitch) { sounds.add(sound + "@" + pos); }
    public void shoot(TurretType type, Location muzzle) { effects.add("shoot " + type.id()); }
    public void shoot(TurretType type, Location muzzle, int firingFor) { firingFors.add(firingFor); shoot(type, muzzle); }
    public void stopped(TurretType type, Location muzzle) { effects.add("stopped " + type.id()); }
    /** How long a gun that tells had been firing at each of its shots. */
    public final List<Integer> firingFors = new ArrayList<>();
    public void beam(TurretType type, Location from, LivingEntity target, boolean hit) { effects.add((hit ? "hit " : "miss ") + type.id()); }

    // Items
    public ItemStack create(TurretType type, int amount) {
        ItemStack item = mock(ItemStack.class);
        when(item.getAmount()).thenReturn(amount);
        itemTypes.put(item, type.id());
        itemAmounts.put(item, amount);
        return item;
    }

    public String typeOf(ItemStack item) { return item == null ? null : itemTypes.get(item); }

    public ItemStack icon(String material, Component name, List<Component> lore, boolean glow) {
        ItemStack item = mock(ItemStack.class);
        icons.put(item, new Icon(material, Lang.plain(name), lore.stream().map(Lang::plain).toList(), glow));
        return item;
    }

    @Override
    public ItemStack art(ItemStack item, String art) {
        arts.put(item, art);
        return item;
    }

    @Override
    public ItemStack bar(ItemStack item, double part) {
        bars.put(item, part);
        return item;
    }

    /** How many items each stack icon shows. */
    public final Map<ItemStack, Integer> iconAmounts = new IdentityHashMap<>();

    @Override
    public ItemStack stack(String material, String itemModel, int amount, Component name, List<Component> lore, boolean glow) {
        ItemStack item = icon(material, name, lore, glow);
        iconAmounts.put(item, amount);
        return item;
    }

    public Icon iconOf(ItemStack item) { return icons.get(item); }

    public ItemStack head(UUID player, String playerName, Component name, List<Component> lore) {
        return icon("PLAYER_HEAD:" + playerName, name, lore, false);
    }

    public void putBlock(BlockPos pos, String material) { blocks.put(pos, material); }

    /** The name and lore written on each turret or ammo item, as plain text. */
    public final Map<ItemStack, List<String>> itemTexts = new IdentityHashMap<>();

    /** When true, turret items can't be made (to test that a purchase is paid back). */
    public boolean failTurretItems;

    public ItemStack create(TurretType type, int amount, int level, Component name, List<Component> lore) {
        if (failTurretItems) {
            return null;
        }
        ItemStack item = create(type, amount);
        if (level > 1) {
            itemLevels.put(item, level);
        }
        List<String> text = new java.util.ArrayList<>();
        text.add(Lang.plain(name));
        lore.forEach(l -> text.add(Lang.plain(l)));
        itemTexts.put(item, text);
        return item;
    }

    public int levelOf(ItemStack item) { return item == null ? 1 : itemLevels.getOrDefault(item, 1); }

    public final java.util.Set<ItemStack> usedItems = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    public ItemStack markUsed(ItemStack item) { if (item != null) usedItems.add(item); return item; }
    public boolean isUsed(ItemStack item) { return item != null && usedItems.contains(item); }

    /** What each player holds on their cursor in an open menu. */
    public final Map<UUID, Stack> cursors = new HashMap<>();
    /** Work waiting for the next server tick, run by {@link #runNextTick}. */
    public final List<Runnable> nextTicks = new ArrayList<>();

    @Override
    public void nextTick(Runnable task) {
        nextTicks.add(task);
    }

    public void runNextTick() {
        List<Runnable> run = new ArrayList<>(nextTicks);
        nextTicks.clear();
        run.forEach(Runnable::run);
    }

    /** Puts items on a player's cursor. ammoId null means a plain item. */
    public void putCursor(Player p, String material, String ammoId, int amount) {
        cursors.put(p.getUniqueId(), new Stack(material, ammoId, amount, ammoId != null));
    }

    /** How many items are on a player's cursor. */
    public int onCursor(Player p) {
        Stack s = cursors.get(p.getUniqueId());
        return s == null ? 0 : s.amount();
    }

    // Player inventories
    private Map<Integer, Stack> inv(Player p) { return inventories.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()); }

    /** Puts items in a player's inventory slot. ammoId null means a plain item. */
    public void putItem(Player p, int slot, String material, String ammoId, int amount) {
        inv(p).put(slot, new Stack(material, ammoId, amount, ammoId != null));
    }

    /** How many items a player has in total of a material (and ammo id, if given). */
    public int carried(Player p, String material, String ammoId) {
        int n = 0;
        for (Stack s : inv(p).values()) {
            if (s.material().equals(material) && java.util.Objects.equals(ammoId, s.ammoId())) n += s.amount();
        }
        return n;
    }

    public Stack slot(Player p, int slot) { return slot == CURSOR ? cursors.get(p.getUniqueId()) : inv(p).get(slot); }

    public int takeSlot(Player p, int slot, int max) {
        Stack s = slot(p, slot);
        if (s == null || max <= 0) return 0;
        if (slot == CURSOR) {
            int n = Math.min(max, s.amount());
            if (n == s.amount()) cursors.remove(p.getUniqueId());
            else cursors.put(p.getUniqueId(), new Stack(s.material(), s.ammoId(), s.amount() - n, s.tagged(), s.badMark()));
            return n;
        }
        int n = Math.min(max, s.amount());
        if (n == s.amount()) inv(p).remove(slot);
        else inv(p).put(slot, new Stack(s.material(), s.ammoId(), s.amount() - n, s.tagged(), s.badMark()));
        return n;
    }

    /** Puts exactly this in a slot (for items with a broken mark, renamed items …). */
    public void putStack(Player p, int slot, Stack s) {
        inv(p).put(slot, s);
    }

    /** Room in slots 0-35 for items like {@code sample} (an item this platform made). */
    public int room(Player p, ItemStack sample) {
        Stack like = madeItems.get(sample);
        if (like == null) return 0;
        int max = maxStack(like.material());
        int room = 0;
        for (int slot = 0; slot <= 35; slot++) {
            Stack in = inv(p).get(slot);
            if (in == null) room += max;
            else if (in.material().equals(like.material()) && java.util.Objects.equals(in.ammoId(), like.ammoId())
                    && in.tagged() == like.tagged() && !in.badMark()) room += Math.max(0, max - in.amount());
        }
        return room;
    }

    public int emptySlots(Player p) {
        int n = 0;
        for (int slot = 0; slot <= 35; slot++) {
            if (inv(p).get(slot) == null) n++;
        }
        return n;
    }

    public int count(Player p, ItemMatch match) {
        int n = 0;
        for (Stack s : inv(p).values()) if (match.matches(s)) n += s.amount();
        return n;
    }

    public int take(Player p, ItemMatch match, int max) {
        int taken = 0;
        for (Integer slot : new java.util.TreeSet<>(inv(p).keySet())) {
            if (taken >= max) break;
            if (match.matches(inv(p).get(slot))) taken += takeSlot(p, slot, max - taken);
        }
        return taken;
    }

    private ItemStack made(Stack s) {
        ItemStack item = mock(ItemStack.class);
        when(item.getAmount()).thenReturn(s.amount());
        madeItems.put(item, s);
        return item;
    }

    public ItemStack plain(String material, int amount) { return made(new Stack(material, null, amount, false)); }
    public ItemStack ammo(tw.sunlittown.ironroost.ammo.AmmoItem a, int amount, Component name, List<Component> lore) {
        ItemStack item = made(new Stack(a.material(), a.id(), amount, true));
        List<String> text = new java.util.ArrayList<>();
        text.add(name == null ? "" : Lang.plain(name));
        lore.forEach(l -> text.add(Lang.plain(l)));
        itemTexts.put(item, text);
        return item;
    }
    /** Test helper: an ammo item without texts. */
    public ItemStack ammo(tw.sunlittown.ironroost.ammo.AmmoItem a, int amount) { return ammo(a, amount, null, List.of()); }
    // Ammo bags: their items by player and slot (with a Stack in the inventory too), and what each item holds
    private final Map<UUID, Map<Integer, ItemStack>> bagSlots = new HashMap<>();
    public final Map<ItemStack, Bag> bags = new IdentityHashMap<>();
    /** The stand-ins in each bag's bundle. */
    public final Map<ItemStack, Integer> barLengths = new IdentityHashMap<>();
    public final java.util.Set<ItemStack> standIns = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    /** What a creative client put into a bundle. */
    public final Map<ItemStack, List<ItemStack>> inBundles = new IdentityHashMap<>();

    public Bag bag(ItemStack item) { return item == null ? null : bags.get(item); }

    public ItemStack bag(ItemStack old, tw.sunlittown.ironroost.ammo.AmmoItem kind, Map<String, Integer> holds,
                         ItemStack shown, Component name, List<Component> lore) {
        ItemStack item = ammo(kind, 1, name, lore);
        bags.put(item, new Bag(kind.id(), holds));
        standIns.add(shown);
        barLengths.put(item, shown == null ? 0 : shown.getAmount());
        return item;
    }

    public List<ItemStack> inBundle(ItemStack bundle) { return inBundles.getOrDefault(bundle, List.of()); }

    public boolean isStandIn(ItemStack item) { return item != null && standIns.contains(item); }

    public Stack describe(ItemStack item) { return item == null ? null : madeItems.get(item); }

    public ItemStack item(Player p, int slot) {
        ItemStack item = bagSlots.getOrDefault(p.getUniqueId(), Map.of()).get(slot);
        return item != null && madeItems.get(item) == inv(p).get(slot) ? item : null;
    }

    public void setItem(Player p, int slot, ItemStack item) {
        if (item == null) {
            bagSlots.getOrDefault(p.getUniqueId(), new HashMap<>()).remove(slot);
            inv(p).remove(slot);
            return;
        }
        bagSlots.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(slot, item);
        inv(p).put(slot, madeItems.get(item));
    }

    public int maxStack(String material) { return material.endsWith("BUNDLE") ? 1 : material.endsWith("_SWORD") ? 1 : material.equals("ENDER_PEARL") ? 16 : 64; }
    public boolean isItem(String material) { return material != null && material.matches("[A-Z_]+") && !material.equals("AIR") && !material.equals("NOT_AN_ITEM"); }
    public Component materialName(String material) { return Component.text(material.toLowerCase(java.util.Locale.ROOT)); }

    /** Totals of what a player received (by "MATERIAL" or "ammo:id"). */
    public Map<String, Integer> receivedTotals(Mocks.TestPlayer p) {
        Map<String, Integer> out = new java.util.TreeMap<>();
        for (ItemStack it : p.received) {
            Stack s = madeItems.get(it);
            if (s != null) out.merge(s.ammoId() != null ? "ammo:" + s.ammoId() : s.material(), s.amount(), Integer::sum);
        }
        return out;
    }

    /** Totals of what was dropped on the ground (by "MATERIAL" or "ammo:id"). */
    public Map<String, Integer> droppedTotals() {
        Map<String, Integer> out = new java.util.TreeMap<>();
        for (Drop d : drops) {
            Stack s = madeItems.get(d.item());
            if (s != null) out.merge(s.ammoId() != null ? "ammo:" + s.ammoId() : s.material(), s.amount(), Integer::sum);
        }
        return out;
    }

    // Holograms
    public boolean update(UUID turret, BlockPos pos, Component text, Style style, boolean visibleToAll) {
        FakeHologram h = holograms.get(turret);
        boolean made = h == null;
        if (made) {
            h = new FakeHologram();
            h.pos = pos;
            h.style = style;
            h.visibleToAll = visibleToAll;
            holograms.put(turret, h);
            hologramsMade++;
        }
        h.text = text;
        return made;
    }

    public void remove(UUID turret) { holograms.remove(turret); }
    public void forget(UUID turret, BlockPos pos) { forgottenTexts.add(pos); remove(turret); }
    public void removeAll() { holograms.clear(); }

    public void show(UUID turret, Player player, boolean visible) {
        FakeHologram h = holograms.get(turret);
        if (h == null) return;
        if (visible) h.shownTo.add(player.getUniqueId()); else h.shownTo.remove(player.getUniqueId());
    }

    public BlockPos lookingAt(Player player, double maxDistance) { return looking.get(player.getUniqueId()); }

    @Override
    public void declarePermission(String node, String description) {
        declaredPermissions.putIfAbsent(node, false);
    }
}
