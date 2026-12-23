package tw.sunlittown.turrets.menu;

import net.kyori.adventure.text.Component;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.config.Lang;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

/**
 * What an ammo bay shows, for turrets and drones: a unit holds rounds, never items, so the whole items those rounds
 * make are shown as stacks like the content of a chest. A stack's button is made only when its page is shown, so a
 * huge capacity costs nothing.
 */
public final class BayStacks extends AbstractList<Button> {

    /** Makes the button of one stack. */
    @FunctionalInterface
    public interface Maker {
        Button make(AmmoItem item, int amount);
    }

    private record Kind(AmmoItem item, long items, int max) {
        long stacks() {
            return (items + max - 1) / max;
        }
    }

    private final List<Kind> kinds = new ArrayList<>();
    private final int size;
    private final Maker maker;

    public BayStacks(Collection<AmmoItem> shown, ToLongFunction<AmmoItem> rounds, ToIntFunction<String> maxStack, Maker maker) {
        this.maker = maker;
        long all = 0;
        for (AmmoItem a : shown) {
            long items = rounds.applyAsLong(a) / a.rounds();
            if (items > 0) {
                Kind k = new Kind(a, items, Math.max(1, maxStack.applyAsInt(a.material())));
                kinds.add(k);
                all += k.stacks();
            }
        }
        this.size = (int) Math.min(Integer.MAX_VALUE - 64, all);
    }

    @Override
    public int size() {
        return size;
    }

    @Override
    public Button get(int index) {
        Objects.checkIndex(index, size);
        long left = index;
        for (Kind k : kinds) {
            if (left < k.stacks()) {
                return maker.make(k.item(), (int) Math.min(k.max(), k.items() - left * k.max()));
            }
            left -= k.stacks();
        }
        throw new IndexOutOfBoundsException(index);
    }

    /** The stacks with one button (the infinite ammo box) before them. */
    public static List<Button> after(Button first, List<Button> stacks) {
        return new AbstractList<>() {
            @Override
            public Button get(int index) {
                return index == 0 ? first : stacks.get(index - 1);
            }

            @Override
            public int size() {
                return stacks.size() + 1;
            }
        };
    }

    /**
     * The kinds a bay shows: the ones the unit takes, then any other kind of the catalog (rounds of those still held
     * can be taken out).
     */
    public static List<AmmoItem> kinds(List<AmmoItem> accepted, Collection<AmmoItem> catalog) {
        LinkedHashSet<AmmoItem> out = new LinkedHashSet<>(accepted);
        out.addAll(catalog);
        return new ArrayList<>(out);
    }

    /** Rounds the bay shows no item for: part of an item, free rounds, kinds the catalog no longer has. */
    public static long loose(long total, Collection<AmmoItem> shown, ToLongFunction<AmmoItem> rounds) {
        long left = total;
        for (AmmoItem a : shown) {
            left -= rounds.applyAsLong(a) / a.rounds() * a.rounds();
        }
        return Math.max(0, left);
    }

    /** One line of the info button per kind the unit takes, by its name. */
    public static List<Component> kindLines(Lang lang, String key, List<AmmoItem> accepted, Function<AmmoItem, Object> name) {
        return accepted.stream().map(a -> lang.item(key, "ammo", name.apply(a), "rounds", a.rounds())).toList();
    }
}
