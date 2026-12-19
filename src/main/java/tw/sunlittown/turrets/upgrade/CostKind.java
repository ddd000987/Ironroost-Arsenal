package tw.sunlittown.turrets.upgrade;

import org.bukkit.configuration.ConfigurationSection;

import java.util.List;

/**
 * A kind of price, read from a key under {@code levels.<n>.cost} in a type file (for example {@code items}).
 * New kinds (such as money through Vault) register with {@link UpgradeService#costKinds()}.
 */
public interface CostKind {

    /** The key under {@code cost:} this kind reads. */
    String key();

    /** Reads this kind's part of a level's cost, or returns null (adding a problem) if it can't. */
    Cost read(ConfigurationSection cost, List<String> problems, String where);
}
