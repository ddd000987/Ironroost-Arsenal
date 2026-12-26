package tw.sunlittown.turrets.testkit;

import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.World;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Small helpers that make Mockito stand-ins for players, mobs and blocks. */
public final class Mocks {

    private Mocks() {
    }

    /** The one world every test location is in. Stub-only: all tests share it, so it must not record each call. */
    public static final World WORLD = mock(World.class, org.mockito.Mockito.withSettings().stubOnly());

    static {
        when(WORLD.getName()).thenReturn("world");
    }

    /** A player stand-in that remembers the messages it got and the items given to it. */
    public static final class TestPlayer {
        public final Player player;
        public final UUID id;
        public final List<String> messages = new ArrayList<>();
        /** Action bar texts the player was shown. */
        public final List<String> bars = new ArrayList<>();
        public final List<ItemStack> received = new ArrayList<>();
        public final Set<String> permissions = new HashSet<>();
        public final Set<String> denied = new HashSet<>();
        public Location location = new Location(WORLD, 0, 64, 0);
        public GameMode gameMode = GameMode.SURVIVAL;
        public boolean sneaking;
        /** Whether the player is sprinting (state models). */
        public boolean sprinting;
        public boolean inventoryFull;
        public Block lookingAt;
        public double health = 20;
        /** The player's game language. */
        public java.util.Locale locale = java.util.Locale.US;

        TestPlayer(String name) {
            this(name, UUID.randomUUID());
        }

        public TestPlayer(String name, UUID id) {
            this.id = id;
            player = mock(Player.class);
            when(player.getName()).thenReturn(name);
            when(player.getUniqueId()).thenReturn(id);
            when(player.isValid()).thenReturn(true);
            when(player.getType()).thenReturn(EntityType.PLAYER);
            when(player.getHeight()).thenReturn(1.8);
            when(player.getLocation()).thenAnswer(i -> location.clone());
            when(player.getGameMode()).thenAnswer(i -> gameMode);
            when(player.isSneaking()).thenAnswer(i -> sneaking);
            when(player.isSprinting()).thenAnswer(i -> sprinting);
            when(player.getHealth()).thenAnswer(i -> health);
            when(player.locale()).thenAnswer(i -> locale);
            when(player.hasPermission(anyString())).thenAnswer(i -> {
                String p = i.getArgument(0);
                return !denied.contains(p) && (permissions.contains(p) || permissions.contains("*"));
            });
            when(player.isPermissionSet(anyString())).thenAnswer(i -> {
                String p = i.getArgument(0);
                return denied.contains(p) || permissions.contains(p);
            });
            doAnswer(i -> {
                messages.add(Lang.plain(i.getArgument(0)));
                return null;
            }).when(player).sendMessage(any(Component.class));
            doAnswer(i -> {
                bars.add(Lang.plain(i.getArgument(0)));
                return null;
            }).when(player).sendActionBar(any(Component.class));
            PlayerInventory inv = mock(PlayerInventory.class);
            when(inv.addItem(any(ItemStack[].class))).thenAnswer(i -> {
                HashMap<Integer, ItemStack> left = new HashMap<>();
                Object[] items = i.getArguments();
                for (int k = 0; k < items.length; k++) {
                    ItemStack it = (ItemStack) items[k];
                    if (inventoryFull) {
                        left.put(k, it);
                    } else {
                        received.add(it);
                    }
                }
                return left;
            });
            when(player.getInventory()).thenReturn(inv);
            when(player.getWorld()).thenReturn(WORLD);
            when(player.getTargetBlockExact(org.mockito.ArgumentMatchers.anyInt())).thenAnswer(i -> lookingAt);
        }

        public String lastMessage() {
            return messages.isEmpty() ? null : messages.getLast();
        }

        public TestPlayer with(String... perms) {
            permissions.addAll(List.of(perms));
            return this;
        }

        /** Sets the player's game language, for example "zh_TW". */
        public TestPlayer speaking(String locale) {
            this.locale = java.util.Locale.forLanguageTag(locale.replace('_', '-'));
            return this;
        }

        public TestPlayer at(double x, double y, double z) {
            location = new Location(WORLD, x, y, z);
            return this;
        }
    }

    /** Default permissions every normal player has (as plugin.yml gives them). */
    public static final String[] DEFAULT_PERMS = {
            "ironroost.arsenal.turret.use", "ironroost.arsenal.turret.place", "ironroost.arsenal.turret.place.all",
            "ironroost.arsenal.turret.command.help", "ironroost.arsenal.turret.command.types", "ironroost.arsenal.turret.command.list",
            "ironroost.arsenal.turret.command.info", "ironroost.arsenal.command.trust",
            "ironroost.arsenal.turret.shop.all", "ironroost.arsenal.turret.upgrade", "ironroost.arsenal.turret.repair",
            "ironroost.arsenal.drone.use", "ironroost.arsenal.drone.pilot", "ironroost.arsenal.drone.type.all", "ironroost.arsenal.drone.target.players", "ironroost.arsenal.drone.shop.all",
            "ironroost.arsenal.drone.upgrade", "ironroost.arsenal.drone.repair",
            "ironroost.arsenal.gun.use", "ironroost.arsenal.gun.type.all", "ironroost.arsenal.gun.command.list",
            "ironroost.arsenal.gun.shop.all", "ironroost.arsenal.gun.repair",
            "ironroost.arsenal.shop.use", "ironroost.arsenal.shop.tab.guns", "ironroost.arsenal.shop.tab.turrets",
            "ironroost.arsenal.shop.tab.drones", "ironroost.arsenal.shop.tab.ammo", "ironroost.arsenal.shop.store.all",
            "ironroost.arsenal.ammo.shop.all"};

    public static TestPlayer player(FakePlatform platform, String name) {
        TestPlayer t = new TestPlayer(name);
        t.with(DEFAULT_PERMS);
        platform.players.put(t.id, t.player);
        return t;
    }

    public static TestPlayer admin(FakePlatform platform, String name) {
        TestPlayer t = player(platform, name);
        t.with("ironroost.arsenal.admin", "ironroost.arsenal.turret.command.give", "ironroost.arsenal.turret.command.tp",
                "ironroost.arsenal.turret.command.remove", "ironroost.arsenal.command.reload", "ironroost.arsenal.turret.command.list.others",
                "ironroost.arsenal.turret.command.giveammo", "ironroost.arsenal.turret.command.setlevel", "ironroost.arsenal.turret.command.setammo", "ironroost.arsenal.turret.command.sethealth", "ironroost.arsenal.turret.command.pardon",
                "ironroost.arsenal.turret.ammo.infinite.toggle", "ironroost.arsenal.drone.command.unlock", "ironroost.arsenal.drone.command.controller",
                "ironroost.arsenal.drone.command.setlevel", "ironroost.arsenal.drone.command.group", "ironroost.arsenal.drone.command.list.others",
                "ironroost.arsenal.drone.command.prune", "ironroost.arsenal.drone.bypass.limit", "ironroost.arsenal.gun.command.give");
        return t;
    }

    /** A mob of the given interface (e.g. Zombie.class) standing at a point. */
    public static <T extends LivingEntity> T mob(Class<T> kind, EntityType type, double x, double y, double z, double health) {
        T e = mock(kind);
        UUID id = UUID.randomUUID();
        when(e.getUniqueId()).thenReturn(id);
        when(e.getType()).thenReturn(type);
        when(e.isValid()).thenReturn(true);
        when(e.getHeight()).thenReturn(1.8);
        when(e.getLocation()).thenAnswer(i -> new Location(WORLD, x, y, z));
        when(e.getHealth()).thenReturn(health);
        return e;
    }

    public static Block block(BlockPos pos, org.bukkit.Material material) {
        Block b = mock(Block.class);
        World w = mock(World.class);
        when(w.getName()).thenReturn(pos.world());
        when(b.getWorld()).thenReturn(w);
        when(b.getX()).thenReturn(pos.x());
        when(b.getY()).thenReturn(pos.y());
        when(b.getZ()).thenReturn(pos.z());
        when(b.getType()).thenReturn(material);
        return b;
    }

    public static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }
}
