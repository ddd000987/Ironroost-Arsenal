package tw.sunlittown.ironroost.gun.explode;

/**
 * What an explosion needs to know about one block.
 *
 * @param material   the block's material name (for example {@code STONE})
 * @param resistance its blast resistance (the vanilla-style explosion shape uses it)
 * @param empty      air (nothing to break, nothing in the way)
 * @param liquid     water, lava and the like (never broken)
 * @param solid      a full solid block (broken after, and put back before, the thin things that hang on blocks)
 * @param kept       never broken by a gun: blocks that hold items or data that can't be put back reliably (chests,
 *                   furnaces, hoppers, shulker boxes, signs …) and blocks players can't break in survival (bedrock,
 *                   barriers, command blocks, end portal frames …)
 */
public record BlockInfo(String material, float resistance, boolean empty, boolean liquid, boolean solid, boolean kept) {

    public static final BlockInfo AIR = new BlockInfo("AIR", 0, true, false, false, false);
}
