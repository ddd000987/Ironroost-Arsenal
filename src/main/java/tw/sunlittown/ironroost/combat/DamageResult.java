package tw.sunlittown.ironroost.combat;

/** The outcome of one hit and how much damage the server finally dealt (0 unless it {@link DamageOutcome#landed()}). */
public record DamageResult(DamageOutcome outcome, double finalDamage) {

    public static final DamageResult NONE = new DamageResult(DamageOutcome.NONE, 0);
    public static final DamageResult CANCELLED = new DamageResult(DamageOutcome.CANCELLED, 0);
    public static final DamageResult UNKNOWN = new DamageResult(DamageOutcome.UNKNOWN, 0);

    public DamageResult {
        if (!outcome.landed()) {
            finalDamage = 0;
        }
    }

    public static DamageResult dealt(double amount) {
        return new DamageResult(DamageOutcome.DEALT, amount);
    }

    public static DamageResult killed(double amount) {
        return new DamageResult(DamageOutcome.KILLED, amount);
    }

    public boolean landed() {
        return outcome.landed();
    }

    public boolean effective() {
        return outcome.effective();
    }
}
