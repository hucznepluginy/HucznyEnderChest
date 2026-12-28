package hukalan.hucznyEnderChest.util;

import hukalan.hucznyEnderChest.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.Objects;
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
    public static final class ResolvedPlayer {

        private final UUID uuid;
        private final String name;

        public ResolvedPlayer(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }

        public UUID uuid() {
            return uuid;
        }

        public String name() {
            return name;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ResolvedPlayer)) return false;
            ResolvedPlayer other = (ResolvedPlayer) o;
            return Objects.equals(uuid, other.uuid) && Objects.equals(name, other.name);
        }

        @Override
        public int hashCode() {
            return Objects.hash(uuid, name);
        }

        @Override
        public String toString() {
            return "ResolvedPlayer[uuid=" + uuid + ", name=" + name + "]";
        }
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
