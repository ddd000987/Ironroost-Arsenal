package tw.sunlittown.turrets.menu;

import org.bukkit.configuration.ConfigurationSection;

/**
 * Where a button sits and what it looks like, from menus.yml. A button names its item itself ({@code material}) or one
 * of the shared icons ({@code icon}), which the resource pack has a picture for.
 */
public record ButtonSpec(String page, String id, int slot, ConfigurationSection section) {

    /** The section of menus.yml with the shared icons: a name and its item. */
    public static final String ICONS = "icons";
    /** What {@link #bar} says for a button without a line. */
    public static final double NO_BAR = -1;

    /** The item for a state ("on", "off"…), falling back to the plain one. */
    public String material(String state) {
        String icon = iconName(state);
        if (icon != null) {
            return section.getRoot() == null ? "STONE" : section.getRoot().getString(ICONS + "." + icon, "STONE");
        }
        String own = state == null ? null : section.getString("material-" + state);
        return own != null ? own : section.getString("material", "STONE");
    }

    /** The picture the resource pack may show for a state, or null for a button that names its item itself. */
    public String art(String state) {
        String icon = iconName(state);
        return icon != null && bar(state) == 1 ? icon + "_on" : icon;
    }

    private String iconName(String state) {
        if (state != null) {
            if (section.contains("material-" + state)) {
                return null;
            }
            String own = section.getString("icon-" + state);
            if (own != null) {
                return own;
            }
        }
        return section.contains("material") ? null : section.getString("icon");
    }

    /** For a switch ({@code switch: true}), how full the line under its icon is: on 1, off 0, some 0.5. */
    public double bar(String state) {
        if (state == null || !section.getBoolean("switch")) {
            return NO_BAR;
        }
        return switch (state) {
            case "on", "server-on" -> 1;
            case "off", "server-off" -> 0;
            case "mixed" -> 0.5;
            default -> NO_BAR;
        };
    }

    public boolean glow(String state) {
        if (state != null && section.contains("glow-" + state)) {
            return section.getBoolean("glow-" + state);
        }
        return section.getBoolean("glow", false);
    }

    /** The lang key for this button: menu.&lt;page&gt;.&lt;id&gt;. */
    public String langKey() {
        return "menu." + page + "." + id;
    }
}
