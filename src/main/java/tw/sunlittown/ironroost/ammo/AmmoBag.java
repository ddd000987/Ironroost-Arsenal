package tw.sunlittown.ironroost.ammo;

/**
 * A kind of ammo bag from {@code ammo-bags.types} of {@code ammo.yml}: an item that holds ammo of several kinds.
 *
 * @param item     its item ({@code id} is its code, always custom)
 * @param capacity how much room it has ({@link AmmoBags#space} says how much an item of ammo takes up)
 */
public record AmmoBag(AmmoItem item, int capacity) {

    public String id() {
        return item.id();
    }
}
