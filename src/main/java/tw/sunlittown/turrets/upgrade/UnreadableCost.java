package tw.sunlittown.turrets.upgrade;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.config.Lang;

import java.util.List;

/**
 * Stands in for a price that couldn't be read in full (a kind nobody knows, a number that isn't one, an item that
 * isn't an item): such a price can't be paid at all until the file is fixed, instead of becoming free or cheaper
 * than written. The problem is reported at start and reload.
 */
public final class UnreadableCost implements Cost {

    public static final UnreadableCost INSTANCE = new UnreadableCost();

    private UnreadableCost() {
    }

    @Override
    public boolean canPay(Player p) {
        return false;
    }

    @Override
    public boolean pay(Player p) {
        return false;
    }

    @Override
    public void refund(Player p) {
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public int order() {
        return -1;
    }

    @Override
    public List<Component> describe(Player p, Lang lang) {
        return List.of(Lang.noItalic(lang.get("upgrade.cost-unreadable")));
    }
}
