package tw.sunlittown.turrets.menu;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.sound.MenuSounds;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.Languages;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Icons;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds menu pages from menus.yml. A page lists buttons by id with a slot and a material; a button shows
 * only if some feature has registered a {@link ButtonFactory} for its id on that page. So menus.yml can
 * already hold places for features that come later.
 */
public final class Menus {

    /** The first page (/ars), from which every other one can be reached. */
    public static final String HOME = "home";
    /** One turret's page. */
    public static final String MAIN = "main";
    public static final String CONFIRM_REMOVE = "confirm-remove";
    /** The pages about one turret that its other pages go back to. */
    static final java.util.Set<String> TURRET_PAGES = java.util.Set.of(MAIN, UpgradeButtons.UPGRADE, RuleButtons.TRUSTED);
    /** The font of the resource pack's menu backgrounds, and what a background's translation key starts with. */
    public static final Key FONT = Key.key("ironroost", "menu");
    public static final String BACKGROUND_KEY = "ironroost.menu.background.";

    private final Platform platform;
    private final TypeRegistry types;
    private final MenuSounds sounds;
    private final Map<String, Map<String, ButtonFactory>> factories = new LinkedHashMap<>();
    private final Map<String, Map<String, ListButtonFactory>> listFactories = new LinkedHashMap<>();
    private final Map<String, InventoryClick> inventoryClicks = new LinkedHashMap<>();
    /** Bay pages: the list button that is the bay, and what an item on the cursor does there. */
    private final Map<String, Bay> bays = new LinkedHashMap<>();

    private record Bay(String listId, java.util.function.Consumer<MenuClick> put) {
    }

    /** A click on the player's own inventory (below the menu) while a page is open. */
    @FunctionalInterface
    public interface InventoryClick {
        /** {@code inventorySlot} is the slot in the player's inventory (0-35, 40 = off hand). */
        void click(MenuClick click, int inventorySlot);
    }
    private YamlConfiguration layout;
    private Languages languages;

    public Menus(Platform platform, TypeRegistry types) {
        this.platform = platform;
        this.types = types;
        this.sounds = new MenuSounds(platform);
    }

    /** What clicks sound like. */
    public MenuSounds sounds() {
        return sounds;
    }

    public void configure(YamlConfiguration layout, Languages languages, List<String> problems) {
        this.layout = layout;
        this.languages = languages;
        ConfigurationSection icons = layout.getConfigurationSection(ButtonSpec.ICONS);
        for (String page : layout.getKeys(false)) {
            ConfigurationSection p = layout.getConfigurationSection(page);
            if (p == null || page.equals(ButtonSpec.ICONS)) {
                continue;
            }
            int rows = p.getInt("rows", 3);
            if (rows < 1 || rows > 6) {
                problems.add("menus.yml " + page + ".rows: " + rows + " must be between 1 and 6");
            }
            ConfigurationSection b = p.getConfigurationSection("buttons");
            if (b == null) {
                continue;
            }
            Map<Integer, String> used = new LinkedHashMap<>();
            for (String id : b.getKeys(false)) {
                ConfigurationSection button = b.getConfigurationSection(id);
                for (String key : button == null ? List.<String>of() : List.copyOf(button.getKeys(false))) {
                    if ((key.equals("icon") || key.startsWith("icon-")) && (icons == null || !icons.contains(button.getString(key, "")))) {
                        problems.add("menus.yml " + page + ".buttons." + id + "." + key + ": '" + button.get(key)
                                + "' is not in the icons: list at the top");
                    }
                }
                if (b.contains(id + ".slots")) {
                    List<Integer> slots = slots(b.get(id + ".slots"));
                    if (slots.isEmpty()) {
                        problems.add("menus.yml " + page + ".buttons." + id + ".slots: not understood; write it like \"0-44\" or [0, 1, 2]");
                    }
                    for (int slot : slots) {
                        if (slot < 0 || slot >= Math.max(1, Math.min(6, rows)) * 9) {
                            problems.add("menus.yml " + page + ".buttons." + id + ".slots: " + slot + " is outside this page");
                        } else if (used.containsKey(slot)) {
                            problems.add("menus.yml " + page + ": " + id + " and " + used.get(slot) + " are both in slot " + slot);
                        } else {
                            used.put(slot, id);
                        }
                    }
                    continue;
                }
                int slot = b.getInt(id + ".slot", -1);
                if (slot < 0 || slot >= Math.max(1, Math.min(6, rows)) * 9) {
                    problems.add("menus.yml " + page + ".buttons." + id + ".slot: " + slot + " is outside this page");
                } else if (b.getBoolean(id + ".shared")) {
                    continue; // meant to: only one of the two is ever there
                } else if (used.containsKey(slot)) {
                    problems.add("menus.yml " + page + ": " + id + " and " + used.get(slot) + " are both in slot " + slot);
                } else {
                    used.put(slot, id);
                }
            }
        }
    }

    /** The server's language, which menus are shown in. */
    public Lang lang() { return languages.lang(); }
    public Icons icons() { return platform.icons(); }

    public void register(String page, String buttonId, ButtonFactory factory) {
        factories.computeIfAbsent(page, k -> new LinkedHashMap<>()).put(buttonId, factory);
    }

    public void registerList(String page, String buttonId, ListButtonFactory factory) {
        listFactories.computeIfAbsent(page, k -> new LinkedHashMap<>()).put(buttonId, factory);
    }

    /** Reads "0-44", "0-8,18" or a list of numbers. */
    public static List<Integer> slots(Object raw) {
        List<Integer> out = new java.util.ArrayList<>();
        try {
            if (raw instanceof List<?> list) {
                for (Object o : list) {
                    out.addAll(slots(o));
                }
            } else if (raw instanceof Number n) {
                out.add(n.intValue());
            } else if (raw != null) {
                for (String part : raw.toString().split(",")) {
                    String p = part.trim();
                    if (p.isEmpty()) {
                        continue;
                    }
                    int dash = p.indexOf('-', 1);
                    if (dash > 0) {
                        int a = Integer.parseInt(p.substring(0, dash).trim());
                        int b = Integer.parseInt(p.substring(dash + 1).trim());
                        for (int i = Math.min(a, b); i <= Math.max(a, b) && out.size() < 54; i++) {
                            out.add(i);
                        }
                    } else {
                        out.add(Integer.parseInt(p));
                    }
                }
            }
        } catch (NumberFormatException e) {
            return List.of();
        }
        return out;
    }

    /** A button's item: its look for this state, with the resource pack's picture and a switch's line. */
    public ItemStack icon(ButtonSpec spec, String state, String material, Component name, List<Component> lore) {
        ItemStack icon = icons().icon(material, name, lore, spec.glow(state));
        if (spec.art(state) != null) {
            icon = icons().art(icon, spec.art(state));
        }
        return spec.bar(state) == ButtonSpec.NO_BAR ? icon : icons().bar(icon, spec.bar(state));
    }

    /**
     * The page's title. A page with a {@code background} starts it with a picture from the resource pack: the pack's
     * language files turn the key into a character of the {@link #FONT} font, and without the pack it is empty text.
     */
    private static Component title(Component title, String background) {
        if (background == null || !background.matches("[a-z0-9_-]+")) {
            return title;
        }
        return Component.empty().append(Component.translatable(BACKGROUND_KEY + background).fallback("")
                .font(FONT).color(NamedTextColor.WHITE)).append(title);
    }

    private void fill(MenuView view, String material, int from, int to) {
        if (material != null && !material.isBlank() && from < to) {
            view.setFiller(from, to, icons().art(icons().icon(material, Component.text(" "), List.of(), false), "blank"));
        }
    }

    /** Lets a page react to clicks on the player's own inventory (for example, putting ammo in). */
    public void registerInventoryClick(String page, InventoryClick handler) {
        inventoryClicks.put(page, handler);
    }

    /**
     * Makes a page a bay: things can be put into the slots of the list button {@code listId}, and {@code put} takes what is on the player's cursor when they click or drag there ({@code right} = one item).
     * On a bay page the player's own inventory works as usual, except shift-clicks
     * ({@link #registerInventoryClick}).
     */
    public void registerBay(String page, String listId, java.util.function.Consumer<MenuClick> put) {
        bays.put(page, new Bay(listId, put));
    }

    public boolean isBayPage(String page) {
        return bays.containsKey(page);
    }

    /** Called by the listener when the cursor's item goes into a bay. */
    public void bayPut(MenuClick click) {
        Bay bay = bays.get(click.view().page());
        if (bay != null) {
            sounds.act(click.player(), () -> bay.put().accept(click));
        }
    }

    /** Called by the listener for a click below the menu. */
    public void inventoryClick(MenuClick click, int inventorySlot) {
        InventoryClick h = inventoryClicks.get(click.view().page());
        if (h != null) {
            sounds.act(click.player(), () -> h.click(click, inventorySlot));
        }
    }

    public void unregister(String page, String buttonId) {
        Map<String, ButtonFactory> m = factories.get(page);
        if (m != null) {
            m.remove(buttonId);
        }
    }

    /** {@code <turret>} in menus.yml means the turret's own block. */
    String material(String configured, Turret turret) {
        if ("<turret>".equalsIgnoreCase(configured) && turret != null) {
            TurretType t = types.get(turret.typeId());
            return t != null ? t.block() : "BARRIER";
        }
        return configured;
    }

    public MenuView build(Player viewer, Turret turret, String page) {
        return build(viewer, turret, page, 0);
    }

    /** How a page's context (a drone type) is named in its title ({@code <drone>}); set by the drone part. */
    public java.util.function.Function<String, Object> contextName = c -> c == null ? "" : c;

    public MenuView build(Player viewer, Turret turret, String page, int pageIndex) {
        return build(viewer, turret, page, pageIndex, null);
    }

    public MenuView build(Player viewer, Turret turret, String page, int pageIndex, String context) {
        return build(viewer, turret, page, pageIndex, context, null);
    }

    /** The title's {@code <player>} on pages about a player, worked out from the page's context. */
    private final Map<String, java.util.function.Function<String, String>> titlePlayers = new LinkedHashMap<>();

    public void registerTitlePlayer(String page, java.util.function.Function<String, String> playerOf) {
        titlePlayers.put(page, playerOf);
    }

    /** More placeholders of a page's title, worked out when it opens. */
    private final Map<String, java.util.function.Function<MenuSession, Object[]>> titleValues = new LinkedHashMap<>();

    public void registerTitleValues(String page, java.util.function.Function<MenuSession, Object[]> values) {
        titleValues.put(page, values);
    }

    private MenuView build(Player viewer, Turret turret, String page, int pageIndex, String context, MenuStep before) {
        MenuSession session = new MenuSession(this, viewer, turret, page, pageIndex, context, before);
        ConfigurationSection p = layout.getConfigurationSection(page);
        if (p == null) {
            p = layout.createSection(page);
        }
        TurretType type = turret == null ? null : types.get(turret.typeId());
        Lang lang = session.lang();
        List<Object> titled = new java.util.ArrayList<>(List.of("type", type == null ? lang.get("unknown-type", "type", turret == null ? "" : turret.typeId()) : lang.typeName(type),
                "owner", turret == null ? viewer.getName() : turret.ownerName(), "drone", contextName.apply(context),
                "player", titlePlayers.containsKey(page) ? titlePlayers.get(page).apply(context) : ""));
        titled.addAll(List.of(titleValues.getOrDefault(page, x -> new Object[0]).apply(session)));
        MenuView view = new MenuView(page, title(lang.get("menu." + page + ".title", titled.toArray()), p.getString("background")),
                p.getInt("rows", 3), turret);
        view.setPageIndex(pageIndex);
        view.setContext(context);
        view.setBefore(before);
        fill(view, p.getString("filler"), 0, view.size());
        fill(view, p.getString("header"), 0, 9);
        fill(view, p.getString("footer"), Math.max(9, view.size() - 9), view.size());
        ConfigurationSection b = p.getConfigurationSection("buttons");
        Map<String, ButtonFactory> pageFactories = factories.getOrDefault(page, Map.of());
        Map<String, ListButtonFactory> pageLists = listFactories.getOrDefault(page, Map.of());
        if (b != null) {
            // lists first, so page buttons know how many pages there are
            for (String id : b.getKeys(false)) {
                ListButtonFactory lf = pageLists.get(id);
                ConfigurationSection s = b.getConfigurationSection(id);
                if (lf == null || s == null || !s.contains("slots") || s.getBoolean("hidden", false)) {
                    continue;
                }
                List<Integer> slots = slots(s.get("slots"));
                if (slots.isEmpty()) {
                    continue;
                }
                Bay bay = bays.get(page);
                if (bay != null && bay.listId().equals(id)) {
                    view.setBaySlots(slots);
                }
                List<Button> all = lf.create(session, new ButtonSpec(page, id, slots.getFirst(), s));
                int per = slots.size();
                int pages = Math.max(1, (all.size() + per - 1) / per);
                session.setPages(pages);
                view.setPageIndex(session.pageIndex());
                int from = Math.min(session.pageIndex(), pages - 1) * per;
                for (int i = 0; i < per && from + i < all.size(); i++) {
                    if (view.at(slots.get(i)) == null) {
                        view.put(slots.get(i), all.get(from + i));
                    }
                }
            }
            for (String id : b.getKeys(false)) {
                ButtonFactory f = pageFactories.get(id);
                ConfigurationSection s = b.getConfigurationSection(id);
                if (f == null || s == null || s.getBoolean("hidden", false)) {
                    continue;
                }
                session.takeState();
                Button button = f.create(session, new ButtonSpec(page, id, s.getInt("slot", -1), s));
                if (button != null && view.at(s.getInt("slot", -1)) == null) {
                    view.put(s.getInt("slot", -1), button);
                    view.setState(s.getInt("slot", -1), session.takeState());
                }
            }
        }
        return view;
    }

    public void platformClose(Player viewer) {
        sounds.closes();
        platform.closeMenu(viewer);
    }

    public void open(Player viewer, Turret turret, String page) {
        open(viewer, turret, page, 0);
    }

    public void open(Player viewer, Turret turret, String page, int pageIndex) {
        open(viewer, turret, page, pageIndex, null);
    }

    public void open(Player viewer, Turret turret, String page, int pageIndex, String context) {
        open(viewer, turret, page, pageIndex, context, null);
    }

    void open(Player viewer, Turret turret, String page, int pageIndex, String context, MenuStep before) {
        MenuView view = build(viewer, turret, page, pageIndex, context, before);
        if (platform.shownMenu(viewer) == null) {
            sounds.opened(viewer);
        }
        platform.openMenu(viewer, view);
    }

    /** Draws an open menu again, keeping its way back. */
    public void redraw(Player viewer, MenuView view) {
        open(viewer, view.turret(), view.page(), view.pageIndex(), view.context(), view.before());
    }

    /** For tests and features: the factories of a page. */
    public Map<String, ButtonFactory> factories(String page) {
        return factories.getOrDefault(page, Map.of());
    }
}
