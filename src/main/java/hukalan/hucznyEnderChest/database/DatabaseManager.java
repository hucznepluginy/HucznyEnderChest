package hukalan.hucznyEnderChest.database;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.util.ItemStackSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

public class DatabaseManager {

    private final Main plugin;
    private DatabaseType currentType;
    private Connection connection;
    private volatile boolean functional = false;
    private BukkitTask reconnectTask;

    private String dbFileName;
    private String mysqlHost;
    private int mysqlPort;
    private String mysqlDb;
    private String mysqlUser;
    private String mysqlPassword;

    public DatabaseManager(Main plugin) {
        this.plugin = plugin;
    }

    public void init() {
        // Load database config from database.yml
        File dbFile = new File(plugin.getDataFolder(), "database.yml");
        if (!dbFile.exists()) {
            plugin.saveResource("database.yml", false);
        }
        FileConfiguration dbConfig = YamlConfiguration.loadConfiguration(dbFile);

        // Load defaults from jar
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
        if (connection != null && !connection.isClosed()) {
            try { connection.close(); } catch (Exception ignored) {}
        }

        connection = createConnection(currentType, getDatabaseFile(), mysqlHost, mysqlPort, mysqlDb, mysqlUser, mysqlPassword);
        initTables(connection, currentType);
    }

    private void startReconnectTask() {
        if (reconnectTask != null && !reconnectTask.isCancelled()) {
            reconnectTask.cancel();
        }

        reconnectTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            if (functional && isConnectionAlive()) {
                return;
            }
            try {
                plugin.getLogger().info("Retrying connection to MySQL database...");
                connect();
                functional = true;
                plugin.getLogger().info("Successfully connected to MySQL database!");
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

    public synchronized boolean isFunctional() {
        if (!functional || connection == null) {
            return false;
        }

        try {
            if (connection.isClosed()) {
                functional = false;
                if (currentType == DatabaseType.MYSQL) startReconnectTask();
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
        } catch (SQLException e) {
            functional = false;
            return false;
        }
    }

    private boolean isConnectionAlive() {
        try {
            return connection != null && !connection.isClosed() && connection.isValid(2);
        } catch (Exception e) {
            return false;
        }
    }

    private static void initTables(Connection conn, DatabaseType type) throws SQLException {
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

    public static Connection createConnection(DatabaseType type, File file, String host, int port, String db, String user, String pass)
            throws SQLException, ClassNotFoundException {
        switch (type) {
            case H2: {
                Class.forName("org.h2.Driver");
                String basePath = file.getAbsolutePath().replace(".db", "");
                String url = "jdbc:h2:" + basePath + ";MODE=MySQL;NON_KEYWORDS=KEY,VALUE;AUTO_SERVER=TRUE";
                return DriverManager.getConnection(url);
            }
            case SQLITE: {
                Class.forName("org.sqlite.JDBC");
                String url = "jdbc:sqlite:" + file.getAbsolutePath();
                return DriverManager.getConnection(url);
            }
            case MYSQL: {
                Class.forName("com.mysql.cj.jdbc.Driver");
                String url = "jdbc:mysql://" + host + ":" + port + "/" + db + "?autoReconnect=true&useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8";
                return DriverManager.getConnection(url, user, pass);
            }
            default:
                throw new IllegalArgumentException("Unknown database type: " + type);
        }
    }

    public synchronized ItemStack[] loadChest(UUID uuid, int chestId, int defaultSize) throws Exception {
        if (!isFunctional()) {
            throw new SQLException("Database is not functional or disconnected");
        }

        String sql = "SELECT CONTENTS FROM enderchests WHERE `UUID`=? AND `CHEST_ID`=?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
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
        for (int i = 0; i < defaultSize; i++) empty[i] = new ItemStack(org.bukkit.Material.AIR);
        return empty;
    }

    public synchronized Map<Integer, ItemStack[]> loadAllChests(UUID uuid) throws Exception {
        if (!isFunctional()) {
            throw new SQLException("Database is not functional or disconnected");
        }

        Map<Integer, ItemStack[]> result = new HashMap<>();
        String sql = "SELECT `CHEST_ID`, `CONTENTS` FROM enderchests WHERE `UUID`=?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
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

    public synchronized void saveChest(UUID uuid, String name, int chestId, int rows, ItemStack[] items) throws Exception {
        if (!isFunctional()) {
            throw new SQLException("Database is not functional or disconnected");
        }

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

        try (PreparedStatement ps = connection.prepareStatement(chestSql)) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, chestId);
            ps.setInt(3, rows);
            ps.setString(4, serialized);
            ps.executeUpdate();
        }

        if (name != null) {
            try (PreparedStatement ps2 = connection.prepareStatement(playerSql)) {
                ps2.setString(1, uuid.toString());
                ps2.setString(2, name);
                ps2.executeUpdate();
            }
        }
    }

    public void migrate(DatabaseType from, DatabaseType to, Consumer<Boolean> callback) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Connection srcConn = null;
            Connection destConn = null;
            boolean success = false;
            try {
                srcConn = createConnection(from, getDatabaseFile(), mysqlHost, mysqlPort, mysqlDb, mysqlUser, mysqlPassword);
                destConn = createConnection(to, getDatabaseFile(), mysqlHost, mysqlPort, mysqlDb, mysqlUser, mysqlPassword);

                initTables(destConn, to);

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
                plugin.getLogger().severe("Migration error from " + from + " to " + to + ": " + e.getMessage());
                e.printStackTrace();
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
        if (connection != null) {
            try { connection.close(); } catch (SQLException ignored) {}
        }
    }

    public synchronized boolean hasPlayer(String name) {
        if (!isFunctional() || name == null) return false;
        String sql = "SELECT 1 FROM players WHERE LOWER(`NAME`)=LOWER(?) LIMIT 1";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public synchronized UUID getPlayerUuid(String name) {
        if (!isFunctional() || name == null) return null;
        String sql = "SELECT `UUID` FROM players WHERE LOWER(`NAME`)=LOWER(?) LIMIT 1";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return UUID.fromString(rs.getString("UUID"));
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public synchronized boolean hasPlayerData(UUID uuid) {
        if (!isFunctional() || uuid == null) return false;
        String sql = "SELECT 1 FROM players WHERE `UUID`=? LIMIT 1";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return true;
            }
        } catch (Exception ignored) {}
        String sql2 = "SELECT 1 FROM enderchests WHERE `UUID`=? LIMIT 1";
        try (PreparedStatement ps = connection.prepareStatement(sql2)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public DatabaseType getCurrentType() {
        return currentType;
    }
}
