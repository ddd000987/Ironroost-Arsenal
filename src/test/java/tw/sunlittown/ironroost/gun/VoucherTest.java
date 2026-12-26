package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.money.Purse;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Arsenal vouchers: used before money, alone without an economy plugin, given back when a purchase fails. */
class VoucherTest {

    @TempDir
    Path dir;
    GunWorld w;
    Mocks.TestPlayer ann;

    @BeforeEach
    void setUp() {
        w = new GunWorld(dir, List.<String[]>of(), true);
        ann = w.join("Ann");
    }

    private void vouchersOn() throws IOException {
        Path f = dir.resolve("config.yml");
        Files.writeString(f, Files.readString(f).replace("enabled: auto", "enabled: true"));
        w.core.turrets().reload();
        assertTrue(purse().vouchersOn());
    }

    private Purse purse() {
        return w.core.turrets().purse();
    }

    private void carry(int vouchers, double money) {
        w.platform.putItem(ann.player, 5, "PAPER", vouchers == 0 ? null : "voucher", Math.max(1, vouchers));
        w.platform.wallet.set(ann.player, money);
    }

    private void left(int vouchers, double money) {
        var s = w.platform.slot(ann.player, 5);
        assertEquals(vouchers, s == null || s.ammoId() == null ? 0 : s.amount(), "vouchers left");
        assertEquals(money, w.platform.wallet.balance(ann.player), 1e-9, "money left");
    }

    private String price(double amount) {
        LocalText t = purse().price(ann.player, amount);
        return PlainTextComponentSerializer.plainText().serialize(t.in(w.core.turrets().lang()));
    }

    @Test
    void vouchersPayFirstAndMoneyPaysTheRest() throws IOException {
        vouchersOn();
        carry(20, 1000);
        assertTrue(w.guns().shop().buyGun(ann.player, "rifle").ok());
        left(8, 1000);
        assertEquals("8 arsenal vouchers + 40 coins", price(120));
        assertTrue(w.guns().shop().buyGun(ann.player, "rifle").ok());
        left(0, 960);
        assertTrue(w.guns().shop().buyGun(ann.player, "rifle").ok());
        left(0, 840);
    }

    @Test
    void aVoucherMorePaysWhatTheMoneyDoesNot() throws IOException {
        vouchersOn();
        carry(2, 5);
        assertTrue(purse().take(ann.player, 13).ok());
        left(1, 2);
        carry(2, 2);
        assertEquals("2 arsenal vouchers", price(13));
        assertTrue(purse().take(ann.player, 13).ok());
        left(0, 2);
        carry(1, 2);
        assertFalse(purse().has(ann.player, 13));
        assertFalse(purse().take(ann.player, 13).ok());
        left(1, 2);
    }

    @Test
    void withoutAnEconomyVouchersPayItAll() throws IOException {
        w.platform.wallet.active = false;
        vouchersOn();
        carry(12, 0);
        assertEquals("12 arsenal vouchers", price(120));
        assertTrue(w.guns().shop().buyGun(ann.player, "rifle").ok());
        left(0, 0);
        assertEquals("cant-afford", w.guns().shop().buyGun(ann.player, "rifle").key());
        assertNull(purse().problem());
    }

    @Test
    void moneySwitchedOffLeavesTheVouchers() throws IOException {
        vouchersOn();
        carry(1, 1000);
        Path f = dir.resolve("config.yml");
        Files.writeString(f, Files.readString(f).replaceFirst("(?m)^(money:\\R(?:  #.*\\R)*  enabled: )true", "$1false"));
        w.core.turrets().reload();
        assertFalse(purse().has(ann.player, 11));
        assertTrue(purse().take(ann.player, 7).ok());
        left(0, 1000);
    }

    @Test
    void renamedPaperAndSwitchedOffVouchersPayNothing() throws IOException {
        carry(64, 0);
        assertFalse(purse().has(ann.player, 10), "vouchers are off until the server decided");
        vouchersOn();
        carry(0, 0);
        assertFalse(purse().has(ann.player, 1), "plain paper");
    }

    @Test
    void whatWasTakenComesBackAsItWas() throws IOException {
        vouchersOn();
        carry(2, 100);
        Purse.Paid paid = purse().take(ann.player, 27);
        assertEquals(new Purse.Paid(true, 2, 7), paid);
        purse().giveBack(ann.player, paid, null);
        assertEquals(2, w.platform.receivedTotals(ann).get("ammo:voucher"));
        assertEquals(100, w.platform.wallet.balance(ann.player), 1e-9);

        carry(2, 100);
        w.platform.wallet.failTakes = true;
        assertFalse(purse().take(ann.player, 27).ok());
        left(2, 100);
    }

    @Test
    void theFirstStartDecidesOnceAndWritesItDown() throws IOException {
        for (boolean economy : new boolean[] {true, false}) {
            Path f = dir.resolve("config.yml");
            String eol = economy ? "\n" : "\r\n";
            String before = Files.readString(f).replace("\r\n", "\n")
                    .replaceFirst("(?s)(\nvouchers:.*?enabled: )(true|false|auto)", "$1auto").replace("\n", eol);
            Files.writeString(f, before);
            w.platform.wallet.active = economy;
            w.core.turrets().reload();
            purse().serverStarted();
            assertEquals(!economy, purse().vouchersOn());
            String after = Files.readString(f);
            assertEquals(before.replace("enabled: auto", "enabled: " + !economy), after, "only that word changes");
            w.platform.wallet.active = !economy;
            w.core.turrets().reload();
            assertEquals(!economy, purse().vouchersOn(), "never changed by itself again");
        }
    }
}
