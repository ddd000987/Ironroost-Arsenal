package tw.sunlittown.ironroost.gun;

import java.util.List;

/**
 * The sounds of a gun's {@code effects:} section that G03 plays: a reload starting and finishing
 * ({@code effects.reload-start}, {@code effects.reload-finish}), the action opening and closing
 * ({@code effects.action-open}, {@code effects.action-close}) and switching ammo ({@code effects.ammo-switch}). Written
 * like the shot sounds ({@link ShotEffects}): {@code "<sound> [volume] [pitch]"}. A section left out gets a quiet
 * vanilla sound; an empty list plays nothing.
 */
public record ReloadEffects(List<ShotEffects.Sound> start, List<ShotEffects.Sound> finish, List<ShotEffects.Sound> open,
                            List<ShotEffects.Sound> close, List<ShotEffects.Sound> ammoSwitch) {

    public static final ReloadEffects NONE = new ReloadEffects(List.of(), List.of(), List.of(), List.of(), List.of());

    public ReloadEffects {
        start = List.copyOf(start);
        finish = List.copyOf(finish);
        open = List.copyOf(open);
        close = List.copyOf(close);
        ammoSwitch = List.copyOf(ammoSwitch);
    }

    public static final GunPart<ReloadEffects> PART = new GunPart<>() {
        public Class<ReloadEffects> type() {
            return ReloadEffects.class;
        }

        public ReloadEffects read(GunReader in) {
            return new ReloadEffects(
                    sounds(in, "effects.reload-start.sounds", "minecraft:block.piston.contract", 0.5f, 1.2f),
                    sounds(in, "effects.reload-finish.sounds", "minecraft:block.piston.extend", 0.5f, 1.2f),
                    sounds(in, "effects.action-open.sounds", "minecraft:block.note_block.hat", 0.5f, 0.8f),
                    sounds(in, "effects.action-close.sounds", "minecraft:block.note_block.hat", 0.5f, 1.2f),
                    sounds(in, "effects.ammo-switch.sounds", "minecraft:item.armor.equip_iron", 0.5f, 1.2f));
        }
    };

    private static List<ShotEffects.Sound> sounds(GunReader in, String path, String sound, float volume, float pitch) {
        return in.has(path) ? ShotEffects.sounds(in, path) : List.of(new ShotEffects.Sound(sound, volume, pitch));
    }
}
