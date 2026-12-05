package hukalan.hucznyEnderChest.database;

public enum DatabaseType {
    H2,
    SQLITE,
    MYSQL,
    VANILLA;

    public static DatabaseType fromString(String name) {
        if (name == null) return null;
        for (DatabaseType type : values()) {
            if (type.name().equalsIgnoreCase(name.trim())) {
                return type;
            }
        }
        return null;
    }
}
