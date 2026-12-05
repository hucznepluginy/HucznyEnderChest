package hukalan.hucznyEnderChest.database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import hukalan.hucznyEnderChest.util.ItemStackSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.logging.Level;

public class DatabaseManager {

    private static final int MAX_BATCH_PARAMS = 200;

    private final Plugin plugin;
    private DatabaseType currentType;
    private volatile HikariDataSource dataSource;
    private volatile boolean functional = false;
    private BukkitTask reconnectTask;

    private String dbFileName;
    private String mysqlHost;
    private int mysqlPort;
    private String mysqlDb;
    private String mysqlUser;
    private String mysqlPassword;

    public DatabaseManager(Plugin plugin) {
        this.plugin = plugin;
    }

    public void init() {
        File dbFile = new File(plugin.getDataFolder(), "database.yml");
        if (!dbFile.exists()) {
            plugin.saveResource("database.yml", false);
        }
        FileConfiguration dbConfig = YamlConfiguration.loadConfiguration(dbFile);

        InputStream defStream = plugin.getResource("database.yml");
        if (defStream != null) {
            YamlConfiguration defCfg = YamlConfiguration.loadConfiguration(new InputStreamReader(defStream, StandardCharsets.UTF_8));
            dbConfig.setDefaults(defCfg);
        }

        String typeStr = dbConfig.getString("type", "H2");
        DatabaseType type = DatabaseType.fromString(typeStr);

        if (type == null || type == DatabaseType.VANILLA) {
            plugin.getLogger().warning(type == DatabaseType.VANILLA
                    ? "VANILLA can only be used as a migration source, defaulting to H2"
                    : "Unknown database type '" + typeStr + "', defaulting to H2");
            this.currentType = DatabaseType.H2;
        } else {
            this.currentType = type;
        }

        this.dbFileName = dbConfig.getString("file", "storage.db");
        this.mysqlHost = dbConfig.getString("connection.address", "localhost");
        this.mysqlPort = dbConfig.getInt("connection.port", 3306);
        this.mysqlDb = dbConfig.getString("connection.database", "hucznyenderchest");
        this.mysqlUser = dbConfig.getString("connection.user", "root");
        this.mysqlPassword = dbConfig.getString("connection.password", "password");

        connectInitial();
    }

    private void connectInitial() {
        try {
            connect();
            functional = true;
            plugin.getLogger().info("Successfully connected to the database " + currentType.name());
        } catch (Exception e) {
            functional = false;
            plugin.getLogger().severe("Failed to connect to database " + currentType.name());
            plugin.getLogger().severe("  Reason: " + e.getMessage());

            if (currentType == DatabaseType.MYSQL) {
                plugin.getLogger().warning("Will retry MySQL connection in 1 minute...");
                startReconnectTask();
            }
        }
    }

    private synchronized void connect() throws SQLException, ClassNotFoundException {
        closeDataSource();

        HikariDataSource pool = createDataSource(currentType, getDatabaseFile(), mysqlHost, mysqlPort, mysqlDb, mysqlUser, mysqlPassword);
        try (Connection conn = pool.getConnection()) {
            if (currentType == DatabaseType.SQLITE) {
                try (Statement s = conn.createStatement()) {
                    s.execute("PRAGMA journal_mode=WAL;");
                }
            }
            initTables(conn);
        } catch (SQLException e) {
            pool.close();
            throw e;
        }
        this.dataSource = pool;
    }

    private synchronized void closeDataSource() {
        if (dataSource != null && !dataSource.isClosed()) {
            try {
                dataSource.close();
            } catch (Exception ignored) {}
        }
        dataSource = null;
    }

    private void startReconnectTask() {
        if (reconnectTask != null && !reconnectTask.isCancelled()) {
            reconnectTask.cancel();
        }

        reconnectTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            if (functional && dataSource != null && !dataSource.isClosed()) {
                return;
            }
            try {
                plugin.getLogger().info("Retrying connection to MySQL database...");
                connect();
                functional = true;
                plugin.getLogger().info("Successfully connected to MySQL database!");
                if (reconnectTask != null) {
                    reconnectTask.cancel();
                }
            } catch (Exception e) {
                functional = false;
                plugin.getLogger().warning("MySQL reconnect attempt failed: " + e.getMessage());
            }
        }, 1200L, 1200L);
    }

    private File getDatabaseFile() {
        File dataFolder = plugin.getDataFolder();
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }
        return new File(dataFolder, dbFileName);
    }

    /**
     * Builds the H2 base path without mangling directories that happen to contain ".db".
     */
    private static String h2BasePath(File file) {
        String path = file.getAbsolutePath();
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".mv.db") || lower.endsWith(".h2.db")) {
            return path.substring(0, path.length() - 6);
        }
        if (lower.endsWith(".db")) {
            return path.substring(0, path.length() - 3);
        }
        return path;
    }

    public boolean isFunctional() {
        HikariDataSource pool = this.dataSource;
        // Deliberately no file system checks here: this method is called from GUI hot paths and
        // events, and a database that was deleted under a running server is already unusable
        // (queries will fail and surface as "database-not-loaded").
        return functional && pool != null && !pool.isClosed();
    }

    private Connection getConnection() throws SQLException {
        HikariDataSource pool = this.dataSource;
        if (!isFunctional() || pool == null) {
            throw new SQLException("Database is not functional or disconnected");
        }
        return pool.getConnection();
    }

    private static void initTables(Connection conn) throws SQLException {
        try (Statement s = conn.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS enderchests (`UUID` VARCHAR(36) NOT NULL, `CHEST_ID` INT NOT NULL DEFAULT 1, `ROWS` INT, `CONTENTS` LONGTEXT, PRIMARY KEY (`UUID`, `CHEST_ID`));");
            s.execute("CREATE TABLE IF NOT EXISTS players (`UUID` VARCHAR(36) NOT NULL PRIMARY KEY, `NAME` VARCHAR(32) NOT NULL);");
        }

        // Secondary index for the "all chests of one player" query (loadAllChests / clear)
        try (Statement s = conn.createStatement()) {
            s.execute("CREATE INDEX IF NOT EXISTS idx_enderchests_uuid ON enderchests (`UUID`);");
        } catch (SQLException ignored) {
            // Older MySQL/MariaDB versions do not support IF NOT EXISTS for indexes
            try (Statement s = conn.createStatement()) {
                s.execute("CREATE INDEX idx_enderchests_uuid ON enderchests (`UUID`);");
            } catch (SQLException alsoIgnored) {
                // index already exists - nothing to do
            }
        }

        // v1.1 databases stored a single chest per player, without the CHEST_ID column
        if (!hasColumn(conn, "enderchests", "CHEST_ID")) {
            try (Statement alter = conn.createStatement()) {
                alter.execute("ALTER TABLE enderchests ADD COLUMN `CHEST_ID` INT NOT NULL DEFAULT 1");
            } catch (SQLException ignored) {
                // racing plugin instances might have added it already
            }
        }
    }

    private static boolean hasColumn(Connection conn, String table, String column) {
        try {
            DatabaseMetaData meta = conn.getMetaData();
            for (String candidate : new String[]{table, table.toUpperCase(Locale.ROOT), table.toLowerCase(Locale.ROOT)}) {
                try (ResultSet rs = meta.getColumns(conn.getCatalog(), null, candidate, null)) {
                    while (rs.next()) {
                        if (column.equalsIgnoreCase(rs.getString("COLUMN_NAME"))) {
                            return true;
                        }
                    }
                }
            }
        } catch (SQLException ignored) {
            // fall through: treat as missing, the ALTER below is wrapped in a try/catch
        }
        return false;
    }

    private static HikariDataSource createDataSource(DatabaseType type, File file, String host, int port, String db, String user, String pass)
            throws ClassNotFoundException {
        HikariConfig config = new HikariConfig();
        config.setPoolName("HucznyEnderChest-" + type.name());

        switch (type) {
            case H2 -> {
                Class.forName("org.h2.Driver");
                String basePath = h2BasePath(file);
                config.setDriverClassName("org.h2.Driver");
                config.setJdbcUrl("jdbc:h2:" + basePath + ";MODE=MySQL;NON_KEYWORDS=KEY,VALUE;AUTO_SERVER=TRUE");
                config.setMaximumPoolSize(5);
                config.setMinimumIdle(1);
                config.setConnectionTimeout(10000L);
            }
            case SQLITE -> {
                Class.forName("org.sqlite.JDBC");
                config.setDriverClassName("org.sqlite.JDBC");
                config.setJdbcUrl("jdbc:sqlite:" + file.getAbsolutePath());
                // SQLite allows one writer at a time; pool size 1 avoids SQLITE_BUSY
                config.setMaximumPoolSize(1);
                config.setConnectionInitSql("PRAGMA busy_timeout=5000;");
                config.setConnectionTimeout(10000L);
            }
            case MYSQL -> {
                Class.forName("com.mysql.cj.jdbc.Driver");
                config.setDriverClassName("com.mysql.cj.jdbc.Driver");
                config.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + db + "?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8");
                config.setUsername(user);
                config.setPassword(pass);
                config.setMaximumPoolSize(10);
                config.setMinimumIdle(2);
                config.setConnectionTimeout(10000L);
                config.setMaxLifetime(1800000L);
                config.setKeepaliveTime(300000L);
                config.addDataSourceProperty("cachePrepStmts", "true");
                config.addDataSourceProperty("prepStmtCacheSize", "250");
                config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
            }
            default -> throw new IllegalArgumentException("Unknown database type: " + type);
        }

        return new HikariDataSource(config);
    }

    private static Connection createDirectConnection(DatabaseType type, File file, String host, int port, String db, String user, String pass)
            throws SQLException, ClassNotFoundException {
        return switch (type) {
            case H2 -> {
                Class.forName("org.h2.Driver");
                String basePath = h2BasePath(file);
                yield DriverManager.getConnection("jdbc:h2:" + basePath + ";MODE=MySQL;NON_KEYWORDS=KEY,VALUE;AUTO_SERVER=TRUE");
            }
            case SQLITE -> {
                Class.forName("org.sqlite.JDBC");
                yield DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
            }
            case MYSQL -> {
                Class.forName("com.mysql.cj.jdbc.Driver");
                yield DriverManager.getConnection("jdbc:mysql://" + host + ":" + port + "/" + db + "?autoReconnect=true&useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8", user, pass);
            }
            case VANILLA -> throw new IllegalArgumentException("VANILLA does not use JDBC connections");
        };
    }

    public ItemStack[] loadChest(UUID uuid, int chestId, int defaultSize) throws Exception {
        String sql = "SELECT CONTENTS FROM enderchests WHERE `UUID`=? AND `CHEST_ID`=?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, chestId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String contents = rs.getString("CONTENTS");
                    return ItemStackSerializer.deserialize(contents, defaultSize);
                }
            }
        }
        ItemStack[] empty = new ItemStack[defaultSize];
        for (int i = 0; i < defaultSize; i++) empty[i] = new ItemStack(Material.AIR);
        return empty;
    }

    public Map<Integer, ItemStack[]> loadAllChests(UUID uuid) throws Exception {
        Map<Integer, ItemStack[]> result = new HashMap<>();
        String sql = "SELECT `CHEST_ID`, `CONTENTS` FROM enderchests WHERE `UUID`=?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int chestId = rs.getInt("CHEST_ID");
                    String contents = rs.getString("CONTENTS");
                    result.put(chestId, ItemStackSerializer.deserialize(contents, 54));
                }
            }
        }
        return result;
    }

    public void saveChest(UUID uuid, String name, int chestId, int rows, ItemStack[] items) throws Exception {
        String serialized = ItemStackSerializer.serialize(items);
        // Never overwrite a stored chest with a failed (empty) serialization - that would wipe items
        if (serialized == null || serialized.isEmpty()) {
            throw new SQLException("Refusing to save an empty payload for " + uuid + " (chest " + chestId + ")");
        }
        String chestSql;
        String playerSql;

        if (currentType == DatabaseType.H2) {
            chestSql = "MERGE INTO enderchests (`UUID`, `CHEST_ID`, `ROWS`, `CONTENTS`) KEY (`UUID`, `CHEST_ID`) VALUES (?, ?, ?, ?)";
            playerSql = "MERGE INTO players (`UUID`, `NAME`) KEY (`UUID`) VALUES (?, ?)";
        } else if (currentType == DatabaseType.SQLITE) {
            chestSql = "INSERT INTO enderchests (`UUID`, `CHEST_ID`, `ROWS`, `CONTENTS`) VALUES (?, ?, ?, ?) ON CONFLICT(`UUID`, `CHEST_ID`) DO UPDATE SET `ROWS`=excluded.`ROWS`, `CONTENTS`=excluded.`CONTENTS`";
            playerSql = "INSERT INTO players (`UUID`, `NAME`) VALUES (?, ?) ON CONFLICT(`UUID`) DO UPDATE SET `NAME`=excluded.`NAME`";
        } else {
            chestSql = "INSERT INTO enderchests (`UUID`, `CHEST_ID`, `ROWS`, `CONTENTS`) VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE `ROWS`=VALUES(`ROWS`), `CONTENTS`=VALUES(`CONTENTS`)";
            playerSql = "INSERT INTO players (`UUID`, `NAME`) VALUES (?, ?) ON DUPLICATE KEY UPDATE `NAME`=VALUES(`NAME`)";
        }

        try (Connection conn = getConnection()) {
            boolean autoCommit = conn.getAutoCommit();
            if (autoCommit) {
                conn.setAutoCommit(false);
            }
            try {
                try (PreparedStatement ps = conn.prepareStatement(chestSql)) {
                    ps.setString(1, uuid.toString());
                    ps.setInt(2, chestId);
                    ps.setInt(3, rows);
                    ps.setString(4, serialized);
                    ps.executeUpdate();
                }

                if (name != null) {
                    try (PreparedStatement ps2 = conn.prepareStatement(playerSql)) {
                        ps2.setString(1, uuid.toString());
                        ps2.setString(2, name);
                        ps2.executeUpdate();
                    }
                }
                if (autoCommit) {
                    conn.commit();
                }
            } catch (SQLException e) {
                if (autoCommit) {
                    try {
                        conn.rollback();
                    } catch (SQLException ignored) {
                        // the original exception is more useful
                    }
                }
                throw e;
            } finally {
                if (autoCommit) {
                    try {
                        conn.setAutoCommit(true);
                    } catch (SQLException ignored) {
                        // connection is returned to the pool; Hikari resets the state
                    }
                }
            }
        }
    }

    public void migrate(DatabaseType from, DatabaseType to, Consumer<Boolean> callback) {
        migrate(from, to, 1, 6, callback);
    }

    public void migrate(DatabaseType from, DatabaseType to, int targetChestId, int targetRows, Consumer<Boolean> callback) {
        if (to == DatabaseType.VANILLA) {
            callback.accept(false);
            return;
        }

        if (from == DatabaseType.VANILLA) {
            migrateFromVanilla(to, targetChestId, targetRows, callback);
            return;
        }

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Connection srcConn = null;
            Connection destConn = null;
            boolean success = false;
            try {
                srcConn = (from == currentType && isFunctional())
                        ? getConnection()
                        : createDirectConnection(from, getDatabaseFile(), mysqlHost, mysqlPort, mysqlDb, mysqlUser, mysqlPassword);
                destConn = (to == currentType && isFunctional())
                        ? getConnection()
                        : createDirectConnection(to, getDatabaseFile(), mysqlHost, mysqlPort, mysqlDb, mysqlUser, mysqlPassword);

                initTables(destConn);

                String selectChests = "SELECT `UUID`, `CHEST_ID`, `ROWS`, `CONTENTS` FROM enderchests";
                String insertChests;
                if (to == DatabaseType.H2) {
                    insertChests = "MERGE INTO enderchests (`UUID`, `CHEST_ID`, `ROWS`, `CONTENTS`) KEY (`UUID`, `CHEST_ID`) VALUES (?, ?, ?, ?)";
                } else if (to == DatabaseType.SQLITE) {
                    insertChests = "INSERT INTO enderchests (`UUID`, `CHEST_ID`, `ROWS`, `CONTENTS`) VALUES (?, ?, ?, ?) ON CONFLICT(`UUID`, `CHEST_ID`) DO UPDATE SET `ROWS`=excluded.`ROWS`, `CONTENTS`=excluded.`CONTENTS`";
                } else {
                    insertChests = "INSERT INTO enderchests (`UUID`, `CHEST_ID`, `ROWS`, `CONTENTS`) VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE `ROWS`=VALUES(`ROWS`), `CONTENTS`=VALUES(`CONTENTS`)";
                }

                try (Statement s = srcConn.createStatement();
                     ResultSet rs = s.executeQuery(selectChests);
                     PreparedStatement ps = destConn.prepareStatement(insertChests)) {
                    while (rs.next()) {
                        ps.setString(1, rs.getString("UUID"));
                        ps.setInt(2, rs.getInt("CHEST_ID"));
                        ps.setInt(3, rs.getInt("ROWS"));
                        ps.setString(4, rs.getString("CONTENTS"));
                        ps.executeUpdate();
                    }
                }

                String selectPlayers = "SELECT `UUID`, `NAME` FROM players";
                String insertPlayers;
                if (to == DatabaseType.H2) {
                    insertPlayers = "MERGE INTO players (`UUID`, `NAME`) KEY (`UUID`) VALUES (?, ?)";
                } else if (to == DatabaseType.SQLITE) {
                    insertPlayers = "INSERT INTO players (`UUID`, `NAME`) VALUES (?, ?) ON CONFLICT(`UUID`) DO UPDATE SET `NAME`=excluded.`NAME`";
                } else {
                    insertPlayers = "INSERT INTO players (`UUID`, `NAME`) VALUES (?, ?) ON DUPLICATE KEY UPDATE `NAME`=VALUES(`NAME`)";
                }

                try (Statement s = srcConn.createStatement();
                     ResultSet rs = s.executeQuery(selectPlayers);
                     PreparedStatement ps = destConn.prepareStatement(insertPlayers)) {
                    while (rs.next()) {
                        ps.setString(1, rs.getString("UUID"));
                        ps.setString(2, rs.getString("NAME"));
                        ps.executeUpdate();
                    }
                }

                success = true;
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Migration error from " + from + " to " + to + ": " + e.getMessage(), e);
                success = false;
            } finally {
                if (srcConn != null) {
                    try { srcConn.close(); } catch (Exception ignored) {}
                }
                if (destConn != null) {
                    try { destConn.close(); } catch (Exception ignored) {}
                }
                final boolean result = success;
                Bukkit.getScheduler().runTask(plugin, () -> callback.accept(result));
            }
        });
    }

    private void migrateFromVanilla(DatabaseType to, int targetChestId, int targetRows, Consumer<Boolean> callback) {
        File worldFolder = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0).getWorldFolder();
        int rows = Math.max(3, Math.min(6, targetRows));
        int allocSlots = rows * 9;

        // Snapshot online players' vanilla enderchests on the main thread
        Map<UUID, ItemStack[]> onlineChests = new HashMap<>();
        Map<UUID, String> onlineNames = new HashMap<>();
        for (org.bukkit.entity.Player online : Bukkit.getOnlinePlayers()) {
            ItemStack[] raw = online.getEnderChest().getContents();
            ItemStack[] padded = new ItemStack[allocSlots];
            boolean hasAny = false;
            for (int i = 0; i < allocSlots; i++) {
                if (i < raw.length && raw[i] != null && raw[i].getType() != Material.AIR) {
                    padded[i] = raw[i].clone();
                    hasAny = true;
                } else {
                    padded[i] = new ItemStack(Material.AIR);
                }
            }
            if (hasAny) {
                onlineChests.put(online.getUniqueId(), padded);
            }
            onlineNames.put(online.getUniqueId(), online.getName());
        }

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Connection destConn = null;
            boolean success = false;
            try {
                Map<UUID, ItemStack[]> allChests = VanillaEnderChestReader.readAllFromWorld(worldFolder, allocSlots, plugin.getLogger());
                allChests.putAll(onlineChests);

                destConn = (to == currentType && isFunctional())
                        ? getConnection()
                        : createDirectConnection(to, getDatabaseFile(), mysqlHost, mysqlPort, mysqlDb, mysqlUser, mysqlPassword);
                initTables(destConn);

                String insertChests = buildInsertChestSql(to);
                String insertPlayers = buildInsertPlayerSql(to);

                try (PreparedStatement psChest = destConn.prepareStatement(insertChests);
                     PreparedStatement psPlayer = destConn.prepareStatement(insertPlayers)) {
                    for (Map.Entry<UUID, ItemStack[]> entry : allChests.entrySet()) {
                        UUID uuid = entry.getKey();
                        String serialized = ItemStackSerializer.serialize(entry.getValue());
                        psChest.setString(1, uuid.toString());
                        psChest.setInt(2, targetChestId);
                        psChest.setInt(3, rows);
                        psChest.setString(4, serialized);
                        psChest.executeUpdate();

                        String name = onlineNames.get(uuid);
                        if (name == null) {
                            name = Bukkit.getOfflinePlayer(uuid).getName();
                        }
                        if (name != null && !name.isEmpty()) {
                            psPlayer.setString(1, uuid.toString());
                            psPlayer.setString(2, name);
                            psPlayer.executeUpdate();
                        }
                    }
                }
                success = true;
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Migration error from VANILLA to " + to + ": " + e.getMessage(), e);
                success = false;
            } finally {
                if (destConn != null) {
                    try { destConn.close(); } catch (Exception ignored) {}
                }
                final boolean result = success;
                Bukkit.getScheduler().runTask(plugin, () -> callback.accept(result));
            }
        });
    }

    private static String buildInsertChestSql(DatabaseType to) {
        if (to == DatabaseType.H2) {
            return "MERGE INTO enderchests (`UUID`, `CHEST_ID`, `ROWS`, `CONTENTS`) KEY (`UUID`, `CHEST_ID`) VALUES (?, ?, ?, ?)";
        } else if (to == DatabaseType.SQLITE) {
            return "INSERT INTO enderchests (`UUID`, `CHEST_ID`, `ROWS`, `CONTENTS`) VALUES (?, ?, ?, ?) ON CONFLICT(`UUID`, `CHEST_ID`) DO UPDATE SET `ROWS`=excluded.`ROWS`, `CONTENTS`=excluded.`CONTENTS`";
        }
        return "INSERT INTO enderchests (`UUID`, `CHEST_ID`, `ROWS`, `CONTENTS`) VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE `ROWS`=VALUES(`ROWS`), `CONTENTS`=VALUES(`CONTENTS`)";
    }

    private static String buildInsertPlayerSql(DatabaseType to) {
        if (to == DatabaseType.H2) {
            return "MERGE INTO players (`UUID`, `NAME`) KEY (`UUID`) VALUES (?, ?)";
        } else if (to == DatabaseType.SQLITE) {
            return "INSERT INTO players (`UUID`, `NAME`) VALUES (?, ?) ON CONFLICT(`UUID`) DO UPDATE SET `NAME`=excluded.`NAME`";
        }
        return "INSERT INTO players (`UUID`, `NAME`) VALUES (?, ?) ON DUPLICATE KEY UPDATE `NAME`=VALUES(`NAME`)";
    }

    public void clearPlayer(UUID uuid) throws Exception {
        if (uuid == null) return;
        String sql = "DELETE FROM enderchests WHERE `UUID`=?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            ps.executeUpdate();
        }
    }

    public void clearAllPlayers() throws Exception {
        String sql = "DELETE FROM enderchests";
        try (Connection conn = getConnection();
             Statement s = conn.createStatement()) {
            s.executeUpdate(sql);
        }
    }

    public void close() {
        if (reconnectTask != null) {
            reconnectTask.cancel();
        }
        closeDataSource();
    }

    public boolean hasPlayer(String name) {
        return getPlayerUuid(name) != null;
    }

    public UUID getPlayerUuid(String name) {
        if (!isFunctional() || name == null) return null;
        String sql = "SELECT `UUID` FROM players WHERE LOWER(`NAME`)=LOWER(?) LIMIT 1";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return UUID.fromString(rs.getString("UUID"));
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public boolean hasPlayerData(UUID uuid) {
        if (!isFunctional() || uuid == null) return false;
        String sql = "SELECT 1 FROM players WHERE `UUID`=? LIMIT 1";
        String sql2 = "SELECT 1 FROM enderchests WHERE `UUID`=? LIMIT 1";
        try (Connection conn = getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return true;
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(sql2)) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public Map<UUID, String> loadAllPlayerNames() throws SQLException {
        Map<UUID, String> names = new HashMap<>();
        String sql = "SELECT `UUID`, `NAME` FROM players";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                try {
                    UUID uuid = UUID.fromString(rs.getString("UUID"));
                    String name = rs.getString("NAME");
                    if (name != null) names.put(uuid, name);
                } catch (IllegalArgumentException ignored) {}
            }
        }
        return names;
    }

    public Set<UUID> getAllChestOwnerUuids() throws SQLException {
        Set<UUID> uuids = new LinkedHashSet<>();
        String sql = "SELECT DISTINCT `UUID` FROM enderchests";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                try {
                    uuids.add(UUID.fromString(rs.getString("UUID")));
                } catch (IllegalArgumentException ignored) {}
            }
        }
        return uuids;
    }

    public Map<UUID, Map<Integer, ItemStack[]>> loadChestsForBatch(List<UUID> uuids) throws Exception {
        Map<UUID, Map<Integer, ItemStack[]>> result = new HashMap<>();
        if (uuids == null || uuids.isEmpty()) return result;

        // Keep the parameter count of the IN (...) clause sane (SQLite/MySQL limits)
        for (int start = 0; start < uuids.size(); start += MAX_BATCH_PARAMS) {
            List<UUID> chunk = uuids.subList(start, Math.min(start + MAX_BATCH_PARAMS, uuids.size()));
            loadChestsForBatchChunk(chunk, result);
        }
        return result;
    }

    private void loadChestsForBatchChunk(List<UUID> uuids, Map<UUID, Map<Integer, ItemStack[]>> result) throws Exception {
        String placeholders = String.join(",", Collections.nCopies(uuids.size(), "?"));
        String sql = "SELECT `UUID`, `CHEST_ID`, `CONTENTS` FROM enderchests WHERE `UUID` IN (" + placeholders + ")";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < uuids.size(); i++) {
                ps.setString(i + 1, uuids.get(i).toString());
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        UUID ownerUuid = UUID.fromString(rs.getString("UUID"));
                        int chestId = rs.getInt("CHEST_ID");
                        String contents = rs.getString("CONTENTS");
                        ItemStack[] items = ItemStackSerializer.deserialize(contents, 54);
                        result.computeIfAbsent(ownerUuid, k -> new HashMap<>()).put(chestId, items);
                    } catch (IllegalArgumentException ignored) {}
                }
            }
        }
    }

    public DatabaseType getCurrentType() {
        return currentType;
    }
}
