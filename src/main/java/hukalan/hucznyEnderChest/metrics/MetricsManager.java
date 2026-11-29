package hukalan.hucznyEnderChest.metrics;

import hukalan.hucznyEnderChest.Main;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import hukalan.hucznyEnderChest.database.DatabaseType;

public class MetricsManager {

    private static final int BSTATS_SERVICE_ID = 35737;

    private final Main plugin;

    public MetricsManager(Main plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (BSTATS_SERVICE_ID == 0) {
            plugin.getLogger().warning("[bStats] Service ID is not configured! Set it in MetricsManager.java");
            return;
        }

        Metrics metrics = new Metrics(plugin, BSTATS_SERVICE_ID);

        // Custom chart: database type currently in use
        metrics.addCustomChart(new SimplePie("database_type", () -> {
            DatabaseType type = plugin.getDatabaseManager().getCurrentType();
            return type != null ? type.name() : "UNKNOWN";
        }));

        // Custom chart: number of configured enderchests
        metrics.addCustomChart(new SimplePie("enderchest_count", () -> {
            int count = plugin.getConfigManager().getChestConfigs().size();
            if (count <= 3)
                return "1-3";
            if (count <= 9)
                return "4-9";
            if (count <= 18)
                return "10-18";
            return "19+";
        }));

        // Custom chart: active language
        metrics.addCustomChart(new SimplePie("language", () -> plugin.getConfigManager().getLangFileName()));

        // Custom chart: update checker enabled
        metrics.addCustomChart(new SimplePie("update_checker",
                () -> plugin.getConfigManager().isUpdateCheckerEnabled() ? "enabled" : "disabled"));
    }
}
