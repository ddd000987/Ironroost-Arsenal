package tw.sunlittown.turrets.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.model.Turret;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** What one open menu page shows: a title, a size and the buttons by slot. */
public final class MenuView {

    private final String page;
    private final Component title;
    private final int rows;
    private final Turret turret;
    private final Map<Integer, Button> buttons = new LinkedHashMap<>();
    private final Map<Integer, String> states = new java.util.HashMap<>();
    private final Map<Integer, ItemStack> filler = new java.util.HashMap<>();
    private int pageIndex;
    private String context;
    private MenuStep before;
    private final java.util.Set<Integer> baySlots = new java.util.HashSet<>();

    public MenuView(String page, Component title, int rows, Turret turret) {
        this.page = page;
        this.title = title;
        this.rows = Math.max(1, Math.min(6, rows));
        this.turret = turret;
    }

    public String page() { return page; }
    public Component title() { return title; }
    public int rows() { return rows; }
    public int size() { return rows * 9; }
    /** The turret this menu is about, or null. */
    public Turret turret() { return turret; }
    /** What an otherwise empty slot shows, or null for nothing. */
    public ItemStack filler(int slot) { return isBay(slot) ? null : filler.get(slot); }
    /** Which page of a list this menu shows (0 = first). */
    public int pageIndex() { return pageIndex; }
    public void setPageIndex(int pageIndex) { this.pageIndex = Math.max(0, pageIndex); }
    /** Fills the slots from {@code from} up to {@code to} (without it) wherever no button is. */
    public void setFiller(int from, int to, ItemStack item) {
        for (int slot = from; slot < to; slot++) {
            filler.put(slot, item);
        }
    }
    /** What else the page is about besides a turret (for drone pages: the drone type), or null. */
    public String context() { return context; }
    public void setContext(String context) { this.context = context; }
    /** The page the player came from, or null when this one was opened directly. */
    public MenuStep before() { return before; }
    public void setBefore(MenuStep before) { this.before = before; }

    /** The slots of a bay page's bay: left empty (no filler) when nothing is in them. */
    public void setBaySlots(java.util.Collection<Integer> slots) {
        baySlots.clear();
        baySlots.addAll(slots);
    }

    public boolean isBay(int slot) {
        return baySlots.contains(slot);
    }

    public void put(int slot, Button button) {
        if (slot >= 0 && slot < size()) {
            buttons.put(slot, button);
        }
    }

    /** The state ({@code on}, {@code off} …) the button in this slot was drawn in, or null. */
    public String state(int slot) { return states.get(slot); }
    void setState(int slot, String state) { states.put(slot, state); }

    public Button at(int slot) {
        return buttons.get(slot);
    }

    public Map<Integer, Button> buttons() {
        return Collections.unmodifiableMap(buttons);
    }

    /** Finds the slot of the first button made for the given id, or -1. Used by tests. */
    public int slotOf(Button b) {
        for (var e : buttons.entrySet()) {
            if (e.getValue() == b) {
                return e.getKey();
            }
        }
        return -1;
    }
}
