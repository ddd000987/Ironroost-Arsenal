package tw.sunlittown.turrets.menu;

import org.bukkit.configuration.ConfigurationSection;

/** Where a button sits and what it looks like, from menus.yml. */
public record ButtonSpec(String page, String id, int slot, ConfigurationSection section) {

    /** The icon material for a state ("on", "off"…), falling back to plain {@code material}. */
    public String material(String state) {
        if (state != null) {
            String m = section.getString("material-" + state);
            if (m != null) {
                return m;
            }
        }
        return section.getString("material", "STONE");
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
