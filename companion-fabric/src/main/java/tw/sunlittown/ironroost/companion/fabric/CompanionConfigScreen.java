package tw.sunlittown.ironroost.companion.fabric;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Native in-game settings screen (opened with I by default) with zero external GUI library dependencies. */
public final class CompanionConfigScreen extends Screen {

    private final Screen parent;

    public CompanionConfigScreen(Screen parent) {
        super(Component.translatable("screen.ironroost_companion.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        CompanionConfig cfg = CompanionConfig.get();
        int left = this.width / 2 - 155;
        int right = this.width / 2 + 5;
        int y = 38;
        int row = 24;

        this.addRenderableWidget(Button.builder(toggleLabel("option.ironroost_companion.mod_enabled", cfg.modEnabled), btn -> {
            CompanionNetwork.setModEnabled(Minecraft.getInstance(), !cfg.modEnabled);
            btn.setMessage(toggleLabel("option.ironroost_companion.mod_enabled", cfg.modEnabled));
        }).bounds(left, y, 310, 20).build());
        y += row;

        addToggle(left, y, "option.ironroost_companion.block_drop", () -> cfg.blockDropKeyOnGuns, v -> cfg.blockDropKeyOnGuns = v);
        addToggle(right, y, "option.ironroost_companion.fps_mouse", () -> cfg.fpsMouseControls, v -> cfg.fpsMouseControls = v);
        y += row;
        addToggle(left, y, "option.ironroost_companion.hold_to_aim", () -> cfg.holdToAim, v -> cfg.holdToAim = v);
        addToggle(right, y, "option.ironroost_companion.scroll_zoom", () -> cfg.scrollZoom, v -> cfg.scrollZoom = v);
        y += row;
        addToggle(left, y, "option.ironroost_companion.smooth_zoom", () -> cfg.smoothZoom, v -> cfg.smoothZoom = v);
        addToggle(right, y, "option.ironroost_companion.smooth_recoil", () -> cfg.smoothRecoil, v -> cfg.smoothRecoil = v);
        y += row;
        addToggle(left, y, "option.ironroost_companion.weapon_hud", () -> cfg.showWeaponHud, v -> cfg.showWeaponHud = v);
        addToggle(right, y, "option.ironroost_companion.crosshair", () -> cfg.showDynamicCrosshair, v -> cfg.showDynamicCrosshair = v);
        y += row;
        addToggle(left, y, "option.ironroost_companion.scope_overlay", () -> cfg.showScopeOverlay, v -> cfg.showScopeOverlay = v);
        addToggle(right, y, "option.ironroost_companion.drone_hud", () -> cfg.showDroneHud, v -> cfg.showDroneHud = v);

        y += row;
        addCycle(left, y, () -> Component.translatable("option.ironroost_companion.panel_corner",
                Component.translatable("option.ironroost_companion.panel_corner." + cfg.panelCorner.name().toLowerCase(Locale.ROOT))),
                () -> cfg.panelCorner = cfg.panelCorner.next());
        addCycle(right, y, () -> Component.translatable("option.ironroost_companion.panel_scale", cfg.panelScale),
                () -> cfg.panelScale = cfg.nextScale());

        this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, btn -> onClose())
                .bounds(this.width / 2 - 100, this.height - 32, 200, 20)
                .build());
    }

    private void addCycle(int x, int y, Supplier<Component> label, Runnable next) {
        this.addRenderableWidget(Button.builder(label.get(), btn -> {
            next.run();
            CompanionConfig.get().save();
            btn.setMessage(label.get());
        }).bounds(x, y, 150, 20).build());
    }

    private void addToggle(int x, int y, String langKey, BooleanSupplier getter, Consumer<Boolean> setter) {
        Button button = Button.builder(toggleLabel(langKey, getter.getAsBoolean()), btn -> {
            boolean next = !getter.getAsBoolean();
            setter.accept(next);
            CompanionConfig.get().save();
            btn.setMessage(toggleLabel(langKey, next));
        }).bounds(x, y, 150, 20).build();
        this.addRenderableWidget(button);
    }

    private static Component toggleLabel(String langKey, boolean on) {
        return Component.translatable(langKey).append(": ").append(on ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        super.extractRenderState(g);
        g.centeredText(this.font, this.title, this.width / 2, 16, 0xFFFFFFFF);
    }

    @Override
    public void onClose() {
        CompanionConfig.get().save();
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(parent);
        }
    }
}
