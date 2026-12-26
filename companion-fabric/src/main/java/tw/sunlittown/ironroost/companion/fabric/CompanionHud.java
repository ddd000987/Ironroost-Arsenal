package tw.sunlittown.ironroost.companion.fabric;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import tw.sunlittown.ironroost.companion.CompanionProtocol;

import java.util.Locale;

/**
 * Tactical client-side HUD overlays for Ironroost-Arsenal:
 * <ul>
 *   <li>High-resolution sniper scope vignette &amp; mil-dot reticle (guns that zoom 2x or more).</li>
 *   <li>Spread-reactive dynamic crosshair, guided missile lock-on reticle, and hit/headshot/kill hitmarkers.</li>
 *   <li>Bottom-right weapon panel showing live magazine / reserve (including ammo bags &amp; infinite box),
 *       fire mode badge, reload progress bar, dual-wield ammo, and low-durability alerts.</li>
 *   <li>Tactical drone pilot telemetry overlay.</li>
 * </ul>
 */
public final class CompanionHud {

    private static final Identifier SCOPE_LAYER = Identifier.fromNamespaceAndPath(IronroostCompanionClient.MOD_ID, "scope_overlay");
    private static final Identifier HUD_LAYER = Identifier.fromNamespaceAndPath(IronroostCompanionClient.MOD_ID, "tactical_hud");

    private static final int PANEL_WIDTH = 126, PANEL_MARGIN = 10;
    /** Two rows of effect icons in the upper right corner. */
    private static final int EFFECTS_HEIGHT = 46;

    private CompanionHud() {
    }

    public static void init() {
        // Scope overlay renders behind HUD elements
        HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, SCOPE_LAYER, CompanionHud::renderScopeOverlay);

        // Replace vanilla crosshair when holding an Ironroost gun (dynamic crosshair + hitmarker)
        HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, original -> new HudElement() {
            @Override
            public void extractRenderState(GuiGraphicsExtractor g) {
                Minecraft mc = Minecraft.getInstance();
                if (!CompanionConfig.get().modEnabled || mc.player == null || mc.gui.hud.isHidden() || !mc.options.getCameraType().isFirstPerson()) {
                    original.extractRenderState(g); // vanilla shows no crosshair then either
                    return;
                }
                if (!renderCustomCrosshair(g)) {
                    original.extractRenderState(g);
                }
                renderGunStatus(g);
                if (CompanionConfig.get().showDynamicCrosshair) {
                    renderHitmarker(g);
                }
            }
        });

        // Weapon panel & drone pilot HUD render after hotbar
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, HUD_LAYER, CompanionHud::renderTacticalHud);
    }

    private static String text(String key, Object... args) {
        return Component.translatable("hud.ironroost_companion." + key, args).getString();
    }

    // ------------------------------------------------------------------ Scope overlay

    /**
     * True while the player aims a gun with a real scope: one that reaches 2x or more. Its lower steps count too, so a
     * sniper rifle shows its scope from the first press.
     */
    private static boolean throughScope() {
        CompanionProtocol.HudState hud = CompanionState.get().hudState();
        if (!hud.holdingGun() || hud.zoomStep() <= 0) {
            return false;
        }
        CompanionProtocol.GunMeta meta = CompanionState.get().gunMeta(hud.mainTypeId());
        if (meta != null) {
            for (float level : meta.zoomLevels()) {
                if (level >= 2.0f) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True while the scope covers the view; the gun itself isn't drawn then. */
    public static boolean scopeShown() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.options.getCameraType().isFirstPerson() && CompanionConfig.get().showScopeOverlay
                && throughScope();
    }

    private static void renderScopeOverlay(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || !scopeShown()) {
            return;
        }
        float zoom = CompanionState.get().currentZoom();
        int w = g.guiWidth();
        int h = g.guiHeight();
        int cx = w / 2;
        int cy = h / 2;
        int radius = (int) (Math.min(w, h) * 0.44f);
        int black = 0xFF000000;

        // Outer vignette bars framing the circular optic
        int leftEdge = Math.max(0, cx - radius);
        int rightEdge = Math.min(w, cx + radius);
        int topEdge = Math.max(0, cy - radius);
        int bottomEdge = Math.min(h, cy + radius);
        g.fill(0, 0, leftEdge, h, black);
        g.fill(rightEdge, 0, w, h, black);
        g.fill(leftEdge, 0, rightEdge, topEdge, black);
        g.fill(leftEdge, bottomEdge, rightEdge, h, black);

        // Approximate circular corner mask with horizontal scan slices inside the bounding square
        int step = 2;
        for (int dy = -radius; dy < radius; dy += step) {
            int y1 = cy + dy;
            int y2 = Math.min(cy + radius, y1 + step);
            double norm = (dy + step * 0.5) / radius;
            int chord = (int) (radius * Math.sqrt(Math.max(0.0, 1.0 - norm * norm)));
            if (cx - chord > leftEdge) {
                g.fill(leftEdge, y1, cx - chord, y2, black);
            }
            if (cx + chord < rightEdge) {
                g.fill(cx + chord, y1, rightEdge, y2, black);
            }
        }

        // Crisp optic hairlines & mil-dot ticks
        int lineColor = 0xFF101010;
        g.fill(cx - radius, cy, cx + radius, cy + 1, lineColor);
        g.fill(cx, cy - radius, cx + 1, cy + radius, lineColor);

        // Thicker outer posts
        int innerGap = radius / 3;
        g.fill(cx - radius, cy - 1, cx - innerGap, cy + 2, black);
        g.fill(cx + innerGap, cy - 1, cx + radius, cy + 2, black);
        g.fill(cx - 1, cy + innerGap, cx + 2, cy + radius, black);

        // Mil-dot range ticks
        int tickStep = Math.max(10, radius / 7);
        for (int i = 1; i <= 4; i++) {
            int off = i * tickStep;
            int half = (i % 2 == 0) ? 4 : 2;
            g.fill(cx - off, cy - half, cx - off + 1, cy + half + 1, lineColor);
            g.fill(cx + off, cy - half, cx + off + 1, cy + half + 1, lineColor);
            g.fill(cx - half, cy + off, cx + half + 1, cy + off + 1, lineColor);
        }

        // Illuminated center dot
        int dotColor = 0xFFFF3333;
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, dotColor);

        // Zoom magnification badge, in the upper corner: the weapon panel is in the lower one
        String badge = String.format(Locale.ROOT, "%.1fx", zoom);
        g.text(mc.font, badge, cx + radius - mc.font.width(badge) - 4, cy - radius + 6,
                0xFFDDEEFF, true);
    }

    // ------------------------------------------------------------------ Dynamic Crosshair & Lock-On

    /** Returns true if our custom crosshair replaced vanilla's crosshair for this frame. */
    private static boolean renderCustomCrosshair(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !CompanionConfig.get().showDynamicCrosshair) {
            return false;
        }
        GunItemInspector.HeldGun gun = GunItemInspector.mainHand(player);
        if (gun == null) {
            return false;
        }
        CompanionState state = CompanionState.get();
        // When sniper scope overlay is active, hide the standard crosshair completely
        if (scopeShown()) {
            return true;
        }

        int cx = g.guiWidth() / 2;
        int cy = g.guiHeight() / 2;

        // Compute dynamic spread gap from gun metadata + live movement state + shot bloom
        float spread = 2.5f;
        CompanionProtocol.GunMeta meta = state.gunMeta(gun.typeId());
        if (meta != null) {
            spread = meta.spreadBase();
            if (player.isShiftKeyDown()) spread *= meta.spreadSneaking();
            if (state.currentZoom() > 1.05f) spread *= meta.spreadZooming();
            if (!player.onGround() && !player.isInWater()) spread *= meta.spreadMidair();
            if (player.isSprinting()) spread *= meta.spreadSprinting();
        }
        float bloom = state.shotBloom() * 4.5f;
        int gap = Math.clamp((int) (3 + spread * 2.1f + bloom), 3, 28);
        int len = 5;

        int color = 0xE6FFFFFF;
        if (state.hudState().holdingGun() && state.hudState().reloading()) {
            color = 0xB0FFCC44;
        }

        // Center dot + 4 dynamic arms with 1px dark outline for readability in bright snow/sky
        drawCrosshairBar(g, cx - gap - len, cy, cx - gap, cy + 1, color);
        drawCrosshairBar(g, cx + gap + 1, cy, cx + gap + len + 1, cy + 1, color);
        drawCrosshairBar(g, cx, cy - gap - len, cx + 1, cy - gap, color);
        drawCrosshairBar(g, cx, cy + gap + 1, cx + 1, cy + gap + len + 1, color);
        g.fill(cx, cy, cx + 1, cy + 1, color);
        return true;
    }

    /** The reload bar and the missile lock around the middle of the view, whichever crosshair is shown there. */
    private static void renderGunStatus(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        CompanionProtocol.HudState hud = CompanionState.get().hudState();
        if (!hud.holdingGun()) {
            return;
        }
        int cx = g.guiWidth() / 2;
        int cy = g.guiHeight() / 2;

        // Reload progress bar under the crosshair
        if (hud.holdingGun() && hud.reloading() && hud.reloadProgress() > 0f) {
            int bw = 34;
            int bx = cx - bw / 2;
            int by = cy + 20;
            g.fill(bx - 1, by - 1, bx + bw + 1, by + 3, 0xA0000000);
            int filled = (int) (bw * Math.clamp(hud.reloadProgress(), 0f, 1f));
            g.fill(bx, by, bx + filled, by + 2, 0xFFFFD24A);
        }

        // Guided missile lock-on bracket
        if (hud.holdingGun() && hud.lockProgress() >= 0f) {
            float prog = Math.clamp(hud.lockProgress(), 0f, 1f);
            boolean locked = prog >= 0.999f;
            int box = (int) Mth.lerp(prog, 28f, 14f);
            int lc = locked ? 0xFFFF3030 : 0xFFFFCC33;
            int arm = 6;
            // 4 corner brackets
            g.fill(cx - box, cy - box, cx - box + arm, cy - box + 1, lc);
            g.fill(cx - box, cy - box, cx - box + 1, cy - box + arm, lc);
            g.fill(cx + box - arm, cy - box, cx + box, cy - box + 1, lc);
            g.fill(cx + box - 1, cy - box, cx + box, cy - box + arm, lc);
            g.fill(cx - box, cy + box - 1, cx - box + arm, cy + box, lc);
            g.fill(cx - box, cy + box - arm, cx - box + 1, cy + box, lc);
            g.fill(cx + box - arm, cy + box - 1, cx + box, cy + box, lc);
            g.fill(cx + box - 1, cy + box - arm, cx + box, cy + box, lc);
            String label = locked ? text("locked") : (int) (prog * 100) + "%";
            g.centeredText(mc.font, label, cx, cy + box + 4, lc);
        }
    }

    private static void drawCrosshairBar(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        g.fill(x1 - 1, y1 - 1, x2 + 1, y2 + 1, 0x66000000);
        g.fill(x1, y1, x2, y2, color);
    }

    // ------------------------------------------------------------------ Hitmarker

    private static void renderHitmarker(GuiGraphicsExtractor g) {
        float alpha = CompanionState.get().hitmarkerAlpha();
        if (alpha <= 0.01f) {
            return;
        }
        int cx = g.guiWidth() / 2;
        int cy = g.guiHeight() / 2;
        int kind = CompanionState.get().hitmarkerKind();
        int rgb = switch (kind) {
            case CompanionProtocol.HIT_KILL -> 0xFF2A2A;
            case CompanionProtocol.HIT_HEADSHOT -> 0xFF6622;
            default -> 0xFFFFFF;
        };
        int color = ((int) (alpha * 255) << 24) | rgb;
        int size = kind == CompanionProtocol.HIT_KILL ? 8 : 6;
        int start = 3;
        for (int i = start; i <= size; i++) {
            g.fill(cx - i, cy - i, cx - i + 1, cy - i + 1, color);
            g.fill(cx + i, cy - i, cx + i + 1, cy - i + 1, color);
            g.fill(cx - i, cy + i, cx - i + 1, cy + i + 1, color);
            g.fill(cx + i, cy + i, cx + i + 1, cy + i + 1, color);
        }
        if (kind == CompanionProtocol.HIT_HEADSHOT || kind == CompanionProtocol.HIT_KILL) {
            // Double outer ticks to emphasize headshot/kill
            int outer = size + 2;
            g.fill(cx - outer, cy - outer, cx - outer + 2, cy - outer + 2, color);
            g.fill(cx + outer - 1, cy - outer, cx + outer + 1, cy - outer + 2, color);
            g.fill(cx - outer, cy + outer - 1, cx - outer + 2, cy + outer + 1, color);
            g.fill(cx + outer - 1, cy + outer - 1, cx + outer + 1, cy + outer + 1, color);
        }
    }

    // ------------------------------------------------------------------ Tactical Weapon & Drone HUD

    private static void renderTacticalHud(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!CompanionConfig.get().modEnabled || player == null || mc.gui.hud.isHidden()) {
            return;
        }
        CompanionState state = CompanionState.get();
        if (CompanionConfig.get().showDroneHud && state.droneHud().piloting()) {
            renderDronePilotHud(g, mc.font, state.droneHud());
        }
        if (CompanionConfig.get().showWeaponHud) {
            renderWeaponPanel(g, mc.font, player, state);
        }
    }

    private static void renderWeaponPanel(GuiGraphicsExtractor g, Font font, LocalPlayer player, CompanionState state) {
        GunItemInspector.HeldGun held = GunItemInspector.mainHand(player);
        CompanionProtocol.HudState hud = state.hudState();
        if (held == null && !hud.holdingGun()) {
            return;
        }
        boolean synced = state.connected() && hud.holdingGun();
        int mag = synced ? hud.mainMag() : (held != null ? held.magazine() : 0);
        int maxMag = synced ? hud.mainMaxMag() : 0;
        int reserve = synced ? hud.mainReserve() : -2;
        int modeAt = hud.mainModeOrdinal();
        String modeId = !synced ? (held != null ? held.mode() : "")
                : modeAt >= 0 && modeAt < CompanionProtocol.FIRE_MODES.size() ? CompanionProtocol.FIRE_MODES.get(modeAt) : "";
        String mode = modeId.isEmpty() ? "" : text("mode." + modeId);
        boolean hasMag = synced ? (maxMag > 0) : (held != null && held.reloadable());
        if (!hasMag && !synced) {
            return;
        }
        String ammoKind = !synced ? "" : hud.ammoKey().isEmpty() ? hud.ammoName()
                : Component.translatableWithFallback(hud.ammoKey(), hud.ammoName()).getString();
        String wear = synced && hud.mainMaxDurability() > 0 && hud.mainDurability() * 5 <= hud.mainMaxDurability()
                ? text("wear", hud.mainDurability()) : "";
        boolean kindRow = hasMag && !(ammoKind.isEmpty() && wear.isEmpty());

        int height = (kindRow ? 49 : 38) + (synced && hud.dualWield() ? 14 : 0);
        float scale = CompanionConfig.get().panelScale / 100f;
        int[] at = panelPosition(g, player, (int) Math.ceil(PANEL_WIDTH * scale), (int) Math.ceil(height * scale));
        g.pose().pushMatrix();
        g.pose().translate(at[0], at[1]);
        g.pose().scale(scale, scale);

        // Sleek translucent tactical panel
        g.fill(0, 0, PANEL_WIDTH, height, 0x88101418);
        g.fill(0, 0, 2, height, (synced && hud.reloading()) ? 0xFFFFCC33 : 0xFF4CC9F0);

        int modeWidth = mode.isEmpty() ? 0 : font.width(mode) + 9;
        g.text(font, fit(font, player.getMainHandItem().getHoverName().getString(), PANEL_WIDTH - 10 - modeWidth), 7, 5,
                0xFFE6EDF3, true);
        if (!mode.isEmpty()) {
            g.fill(PANEL_WIDTH - modeWidth, 4, PANEL_WIDTH - 4, 14, 0xAA24303C);
            g.text(font, mode, PANEL_WIDTH - modeWidth + 3, 5, 0xFF90E0EF, false);
        }

        if (hasMag) {
            int magColor = mag == 0 ? 0xFFFF5555 : (maxMag > 0 && mag * 4 <= maxMag ? 0xFFFFBB33 : 0xFFFFFFFF);
            String ammoText = reserve == -1 ? (mag + " / ∞")
                    : (reserve >= 0 ? (mag + " / " + reserve) : String.valueOf(mag));
            g.text(font, ammoText, 7, 18, magColor, true);
            int y = 29;
            if (kindRow) {
                int wearWidth = wear.isEmpty() ? 0 : font.width(wear) + 6;
                g.text(font, fit(font, ammoKind, PANEL_WIDTH - 13 - wearWidth), 7, y, 0xFFB8C4CE, false);
                if (!wear.isEmpty()) {
                    g.text(font, wear, PANEL_WIDTH - wearWidth, y, 0xFFFF6B6B, false);
                }
                y += 11;
            }

            // Magazine fill bar
            if (maxMag > 0) {
                int barW = PANEL_WIDTH - 14;
                g.fill(7, y + 2, 7 + barW, y + 4, 0x66FFFFFF);
                float frac = synced && hud.reloading() ? hud.reloadProgress() : Math.clamp((float) mag / maxMag, 0f, 1f);
                int barCol = (synced && hud.reloading()) ? 0xFFFFCC33 : magColor;
                g.fill(7, y + 2, 7 + (int) (barW * frac), y + 4, barCol);
            }

            // Dual-wield off-hand counter
            if (synced && hud.dualWield()) {
                String offAmmo = text("off_hand", hud.offMag(), hud.offReserve() == -1 ? "∞" : hud.offReserve());
                g.text(font, offAmmo, 7, y + 9, 0xFFCCCCCC, true);
            }
        }
        g.pose().popMatrix();
    }

    private static String fit(Font font, String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, width - font.width("..")) + "..";
    }

    /** Where the panel's upper left corner goes: the chosen corner, but clear of the effect icons. */
    private static int[] panelPosition(GuiGraphicsExtractor g, LocalPlayer player, int width, int height) {
        CompanionConfig.Corner corner = CompanionConfig.get().panelCorner;
        int x = corner.right ? g.guiWidth() - width - PANEL_MARGIN : PANEL_MARGIN;
        int y = corner.bottom ? g.guiHeight() - height - PANEL_MARGIN : PANEL_MARGIN;
        if (corner == CompanionConfig.Corner.TOP_RIGHT && !player.getActiveEffects().isEmpty()) {
            y += EFFECTS_HEIGHT;
        }
        return new int[] {x, y};
    }

    private static void renderDronePilotHud(GuiGraphicsExtractor g, Font font, CompanionProtocol.DroneHud drone) {
        int w = g.guiWidth();
        int h = g.guiHeight();
        int border = drone.alert() ? 0xCCFF3B30 : 0x9938BDF8;

        // Tactical corner brackets framing the drone camera feed
        int pad = 14;
        int len = 22;
        g.fill(pad, pad, pad + len, pad + 2, border);
        g.fill(pad, pad, pad + 2, pad + len, border);
        g.fill(w - pad - len, pad, w - pad, pad + 2, border);
        g.fill(w - pad - 2, pad, w - pad, pad + len, border);
        g.fill(pad, h - pad - 2, pad + len, h - pad, border);
        g.fill(pad, h - pad - len, pad + 2, h - pad, border);
        g.fill(w - pad - len, h - pad - 2, w - pad, h - pad, border);
        g.fill(w - pad - 2, h - pad - len, w - pad, h - pad, border);

        // Top-left telemetry card
        int bx = pad + 8;
        int by = pad + 8;
        int bw = 136;
        int bh = drone.lockedTarget().isEmpty() ? 42 : 54;
        g.fill(bx, by, bx + bw, by + bh, 0x880B1218);
        g.fill(bx, by, bx + 2, by + bh, border);

        String hp = text("drone.health", Math.round(drone.health()), Math.round(drone.maxHealth()));
        g.text(font, hp, bx + 7, by + 5, drone.alert() ? 0xFFFF6B6B : 0xFFE2E8F0, true);
        String ammo = drone.ammo() < 0 ? text("drone.ammo_infinite") : text("drone.ammo", drone.ammo(), drone.capacity());
        g.text(font, ammo, bx + 7, by + 17, 0xFFBAE6FD, true);
        String dist = text("drone.distance", Math.round(drone.distance()), Math.round(drone.maxDistance()));
        g.text(font, dist, bx + 7, by + 29, drone.alert() ? 0xFFFF9F43 : 0xFF94A3B8, true);
        if (!drone.lockedTarget().isEmpty()) {
            g.text(font, text("drone.target", drone.lockedTarget()), bx + 7, by + 41, 0xFFFF5555, true);
        }
    }
}
