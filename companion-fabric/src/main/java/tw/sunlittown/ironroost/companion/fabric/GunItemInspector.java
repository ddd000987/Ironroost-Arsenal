package tw.sunlittown.ironroost.companion.fabric;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import tw.sunlittown.ironroost.companion.CompanionProtocol;

import java.util.Set;

/**
 * Reads Ironroost-Arsenal's gun persistent data directly from client-synced {@link DataComponents#CUSTOM_DATA}
 * ({@code PublicBukkitValues}). Works on both companion-enabled and unmodified Ironroost-Arsenal servers.
 */
public final class GunItemInspector {

    private static final String BUKKIT_VALUES = "PublicBukkitValues";
    private static final String KEY_TYPE = "ironroost:gun_type";
    private static final String KEY_MAGAZINE = "ironroost:gun_magazine";
    private static final String KEY_MODE = "ironroost:gun_mode";
    private static final String KEY_DURABILITY = "ironroost:gun_durability";

    /** Bundled consumed/non-reloadable weapon IDs (fallback guard when server has no companion handshake). */
    private static final Set<String> NON_RELOADABLE_FALLBACK = Set.of(
            "grenade", "cluster-grenade", "flashbang", "emp-grenade", "airstrike", "stim"
    );

    /** Matches {@code AmmoBar.MAX_DAMAGE} on the server plugin. */
    private static final int AMMO_BAR_MAX_DAMAGE = 1000;

    public record HeldGun(
            String typeId,
            int magazine,
            String mode,
            int durability,
            boolean reloadable,
            boolean dualWieldable,
            boolean hasScope,
            boolean consumed,
            boolean guided
    ) {
    }

    private GunItemInspector() {
    }

    public static HeldGun inspect(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null) {
            return null;
        }
        CompoundTag root = custom.copyTag();
        CompoundTag pdc = root.getCompoundOrEmpty(BUKKIT_VALUES);
        String typeId = pdc.getStringOr(KEY_TYPE, "");
        if (typeId.isEmpty()) {
            return null;
        }
        int magazine = pdc.getIntOr(KEY_MAGAZINE, 0);
        String mode = pdc.getStringOr(KEY_MODE, "semi");
        int durability = pdc.getIntOr(KEY_DURABILITY, 0);

        CompanionProtocol.GunMeta meta = CompanionState.get().gunMeta(typeId);
        if (meta != null) {
            return new HeldGun(typeId, magazine, mode, durability,
                    meta.reloadable(), meta.dualWield(), meta.hasScope(), meta.consumed(), meta.guided());
        }

        // Pure client fallback (unmodified server): use ammo-bar marker + bundled throwable list
        boolean consumed = NON_RELOADABLE_FALLBACK.contains(typeId) || stack.getMaxStackSize() > 1;
        boolean reloadable = !consumed && (stack.getMaxDamage() == AMMO_BAR_MAX_DAMAGE || magazine > 0 || !NON_RELOADABLE_FALLBACK.contains(typeId));
        boolean dual = "pistol".equals(typeId) || "revolver".equals(typeId);
        boolean guided = "guided-launcher".equals(typeId);
        boolean hasScope = !consumed && !dual && !"shotgun".equals(typeId) && !"rivet-gun".equals(typeId);
        return new HeldGun(typeId, magazine, mode, durability, reloadable, dual, hasScope, consumed, guided);
    }

    public static HeldGun mainHand(Player player) {
        return player == null ? null : inspect(player.getMainHandItem());
    }

    public static HeldGun offHand(Player player) {
        return player == null ? null : inspect(player.getOffhandItem());
    }

    public static boolean isDualWielding(Player player) {
        HeldGun main = mainHand(player);
        HeldGun off = offHand(player);
        return main != null && off != null && main.dualWieldable() && off.dualWieldable();
    }

    /** True when either hand holds a gun whose reload uses a magazine (guards R reload & Q drop blocking). */
    public static boolean holdingReloadableGun(Player player) {
        HeldGun main = mainHand(player);
        if (main == null) {
            return false;
        }
        if (main.reloadable()) {
            return true;
        }
        HeldGun off = offHand(player);
        return off != null && main.dualWieldable() && off.dualWieldable() && off.reloadable();
    }
}
