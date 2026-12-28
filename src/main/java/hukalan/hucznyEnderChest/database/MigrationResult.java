package hukalan.hucznyEnderChest.database;

/**
 * Outcome of {@link DatabaseManager#migrate}: whether the migration completed and how many players
 * were actually copied.
 *
 * <p>A migration replaces data: the destination rows of every player found in the source are
 * deleted and then written again, so only players missing from the source keep their old rows and an
 * empty source leaves the destination untouched. {@code success == true} with
 * {@code migratedPlayers == 0} therefore means "the source had nothing to copy" and is reported to
 * the sender instead of a plain success message.</p>
 */
public final class MigrationResult {

    private final boolean success;
    private final int migratedPlayers;

    public MigrationResult(boolean success, int migratedPlayers) {
        this.success = success;
        this.migratedPlayers = migratedPlayers;
    }

    public static MigrationResult failure() {
        return new MigrationResult(false, 0);
    }

    public static MigrationResult migrated(int players) {
        return new MigrationResult(true, players);
    }

    public boolean success() {
        return success;
    }

    public int migratedPlayers() {
        return migratedPlayers;
    }

    /** @return {@code true} when the migration ran but the source contained no data */
    public boolean sourceWasEmpty() {
        return success && migratedPlayers == 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MigrationResult)) return false;
        MigrationResult other = (MigrationResult) o;
        return success == other.success && migratedPlayers == other.migratedPlayers;
    }

    @Override
    public int hashCode() {
        return 31 * Boolean.valueOf(success).hashCode() + migratedPlayers;
    }

    @Override
    public String toString() {
        return "MigrationResult[success=" + success + ", migratedPlayers=" + migratedPlayers + "]";
    }
}
