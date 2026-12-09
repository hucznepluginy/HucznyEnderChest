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
public record MigrationResult(boolean success, int migratedPlayers) {

    public static MigrationResult failure() {
        return new MigrationResult(false, 0);
    }

    public static MigrationResult migrated(int players) {
        return new MigrationResult(true, players);
    }

    /** @return {@code true} when the migration ran but the source contained no data */
    public boolean sourceWasEmpty() {
        return success && migratedPlayers == 0;
    }
}
