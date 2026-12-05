package hukalan.hucznyEnderChest.util;

import hukalan.hucznyEnderChest.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.UUID;

/**
 * Resolves a player name to a UUID + canonical name.
 *
 * <p>Shared by {@code /enderchest <player>} and {@code /aec clear <player>}, which used to carry
 * two copies of the same lookup chain (online -> Bukkit profile -> plugin database).</p>
 */
public final class PlayerResolver {

    private PlayerResolver() {
    }

    /**
     * Resolved player identity.
     */
    public record ResolvedPlayer(UUID uuid, String name) {
    }

    /**
     * Resolves a name.
     *
     * <p>Performs Bukkit profile lookups and a database query, so it must be called from an
     * asynchronous thread.</p>
     *
     * @return the resolved player or {@code null} when the name is unknown
     */
    @SuppressWarnings("deprecation")
    public static ResolvedPlayer resolve(String name, DatabaseManager databaseManager) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }

        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        if (offline.hasPlayedBefore() || offline.isOnline()) {
            String resolvedName = offline.getName() != null ? offline.getName() : name;
            return new ResolvedPlayer(offline.getUniqueId(), resolvedName);
        }

        if (databaseManager != null && databaseManager.isFunctional()) {
            UUID stored = databaseManager.getPlayerUuid(name);
            if (stored != null) {
                return new ResolvedPlayer(stored, name);
            }
            if (databaseManager.hasPlayerData(offline.getUniqueId())) {
                return new ResolvedPlayer(offline.getUniqueId(), name);
            }
        }

        return null;
    }
}
