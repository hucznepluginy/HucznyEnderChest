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

        if (type == null) {
            plugin.getLogger().warning("Unknown database type '" + typeStr + "', defaulting to H2");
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

    public boolean isFunctional() {
        HikariDataSource pool = this.dataSource;
        if (!functional || pool == null || pool.isClosed()) {
            return false;
        }

        if (currentType == DatabaseType.SQLITE) {
            File file = getDatabaseFile();
            if (!file.exists()) {
                functional = false;
                return false;
            }
        } else if (currentType == DatabaseType.H2) {
            File file = getDatabaseFile();
            String base = file.getAbsolutePath().replace(".db", "");
            File mvFile = new File(base + ".mv.db");
            if (!file.exists() && !mvFile.exists()) {
                functional = false;
                return false;
            }
        }
        return true;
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

        try (Statement s = conn.createStatement()) {
            s.executeQuery("SELECT `CHEST_ID` FROM enderchests LIMIT 1");
        } catch (SQLException e) {
            try (Statement alter = conn.createStatement()) {
                alter.execute("ALTER TABLE enderchests ADD COLUMN `CHEST_ID` INT NOT NULL DEFAULT 1");
            } catch (SQLException ignored) {}
        }
    }

    private static HikariDataSource createDataSource(DatabaseType type, File file, String host, int port, String db, String user, String pass)
            throws ClassNotFoundException {
        HikariConfig config = new HikariConfig();
        config.setPoolName("HucznyEnderChest-" + type.name());

        switch (type) {
            case H2 -> {
                Class.forName("org.h2.Driver");
                String basePath = file.getAbsolutePath().replace(".db", "");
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
                String basePath = file.getAbsolutePath().replace(".db", "");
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
        }
    }

    public void migrate(DatabaseType from, DatabaseType to, Consumer<Boolean> callback) {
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
        return result;
    }

    public DatabaseType getCurrentType() {
        return currentType;
    }
}
