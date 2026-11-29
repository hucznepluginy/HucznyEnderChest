package hukalan.hucznyEnderChest;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Lightweight Bukkit Server/Plugin/Inventory harness for JUnit tests (no external mock libraries required).
 */
public final class BukkitTestHarness {

    private static final Logger TEST_LOGGER = Logger.getLogger("HucznyEnderChestTest");
    private static final ExecutorService ASYNC_POOL = Executors.newCachedThreadPool();
    private static final AtomicInteger TASK_ID_GEN = new AtomicInteger(1);

    private static volatile Executor mainExecutor = Executors.newSingleThreadExecutor();
    private static final Map<UUID, PlayerState> ONLINE_PLAYERS = new ConcurrentHashMap<>();

    static {
        installServerIfNeeded();
    }

    private BukkitTestHarness() {}

    public static void ensureInstalled() {
        installServerIfNeeded();
        ONLINE_PLAYERS.clear();
    }

    public static void setMainExecutor(Executor executor) {
        mainExecutor = executor;
    }

    public static void resetMainExecutor() {
        mainExecutor = Executors.newSingleThreadExecutor();
    }

    private static synchronized void installServerIfNeeded() {
        if (Bukkit.getServer() != null) return;

        ItemFactory itemFactory = createItemFactoryProxy();
        PluginManager pluginManager = createPluginManagerProxy();
        BukkitScheduler scheduler = createSchedulerProxy();
        @SuppressWarnings("deprecation")
        org.bukkit.UnsafeValues unsafeValues = createUnsafeValuesProxy();

        Server server = (Server) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getLogger" -> TEST_LOGGER;
                    case "getName", "getVersion", "getBukkitVersion" -> "TestServer-1.21.1";
                    case "getScheduler" -> scheduler;
                    case "getItemFactory" -> itemFactory;
                    case "getPluginManager" -> pluginManager;
                    case "getUnsafe" -> unsafeValues;
                    case "getOnlinePlayers" -> ONLINE_PLAYERS.values().stream().map(s -> s.player).toList();
                    case "getPlayer" -> {
                        if (args != null && args.length == 1 && args[0] instanceof UUID uuid) {
                            PlayerState st = ONLINE_PLAYERS.get(uuid);
                            yield st != null ? st.player : null;
                        }
                        if (args != null && args.length == 1 && args[0] instanceof String name) {
                            for (PlayerState st : ONLINE_PLAYERS.values()) {
                                if (st.name.equalsIgnoreCase(name)) yield st.player;
                            }
                        }
                        yield null;
                    }
                    case "getOfflinePlayer" -> createOfflinePlayerProxy(
                            args != null && args[0] instanceof UUID u ? u : UUID.nameUUIDFromBytes(String.valueOf(args[0]).getBytes()),
                            args != null && args[0] instanceof String s ? s : "Offline"
                    );
                    case "createInventory" -> {
                        InventoryHolder holder = (InventoryHolder) args[0];
                        int size = (Integer) args[1];
                        yield createInventoryProxy(holder, size);
                    }
                    case "isPrimaryThread" -> false;
                    default -> defaultReturn(method.getReturnType());
                }
        );

        Bukkit.setServer(server);
    }

    public static Plugin createPluginProxy(File dataFolder) {
        PluginDescriptionFile desc = new PluginDescriptionFile("HucznyEnderChest", "1.2.1", "hukalan.hucznyEnderChest.Main");
        final YamlConfiguration[] cachedConfig = new YamlConfiguration[1];

        return (Plugin) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getDataFolder" -> dataFolder;
                    case "getLogger" -> TEST_LOGGER;
                    case "getDescription" -> desc;
                    case "getName" -> "HucznyEnderChest";
                    case "isEnabled" -> true;
                    case "getResource" -> {
                        String path = (String) args[0];
                        yield BukkitTestHarness.class.getClassLoader().getResourceAsStream(path);
                    }
                    case "saveResource" -> {
                        String path = (String) args[0];
                        boolean replace = args.length > 1 && Boolean.TRUE.equals(args[1]);
                        File out = new File(dataFolder, path);
                        if (!out.exists() || replace) {
                            out.getParentFile().mkdirs();
                            try (InputStream in = BukkitTestHarness.class.getClassLoader().getResourceAsStream(path)) {
                                if (in != null) Files.copy(in, out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                            } catch (IOException e) {
                                throw new RuntimeException(e);
                            }
                        }
                        yield null;
                    }
                    case "reloadConfig" -> {
                        File cfg = new File(dataFolder, "config.yml");
                        cachedConfig[0] = cfg.exists() ? YamlConfiguration.loadConfiguration(cfg) : new YamlConfiguration();
                        yield null;
                    }
                    case "getConfig" -> {
                        if (cachedConfig[0] == null) {
                            File cfg = new File(dataFolder, "config.yml");
                            cachedConfig[0] = cfg.exists() ? YamlConfiguration.loadConfiguration(cfg) : new YamlConfiguration();
                        }
                        yield cachedConfig[0];
                    }
                    default -> defaultReturn(method.getReturnType());
                }
        );
    }

    public static Player registerOnlinePlayer(UUID uuid, String name, Set<String> permissions) {
        PlayerState state = new PlayerState(uuid, name, permissions);
        Player player = (Player) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> state.uuid;
                    case "getName" -> state.name;
                    case "isOnline" -> state.online;
                    case "hasPermission" -> {
                        String perm = String.valueOf(args[0]);
                        yield state.permissions.contains("*") || state.permissions.contains(perm);
                    }
                    case "openInventory" -> {
                        Inventory target = (Inventory) args[0];
                        if (state.topInventory != null) {
                            getViewersList(state.topInventory).remove(proxy);
                        }
                        state.topInventory = target;
                        getViewersList(target).add((HumanEntity) proxy);
                        yield state.view;
                    }
                    case "getOpenInventory" -> state.view;
                    case "closeInventory" -> {
                        if (state.topInventory != null) {
                            getViewersList(state.topInventory).remove(proxy);
                            state.topInventory = null;
                        }
                        yield null;
                    }
                    case "equals" -> args != null && args.length == 1 && args[0] == proxy;
                    case "hashCode" -> state.uuid.hashCode();
                    case "toString" -> "TestPlayer{" + state.name + "}";
                    default -> defaultReturn(method.getReturnType());
                }
        );

        state.view = (InventoryView) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{InventoryView.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getTopInventory" -> state.topInventory != null ? state.topInventory : createInventoryProxy(null, 27);
                    case "getPlayer" -> player;
                    default -> defaultReturn(method.getReturnType());
                }
        );
        state.player = player;
        ONLINE_PLAYERS.put(uuid, state);
        return player;
    }

    public static void setPlayerOffline(UUID uuid) {
        PlayerState st = ONLINE_PLAYERS.remove(uuid);
        if (st != null) st.online = false;
    }

    public static Inventory createInventoryProxy(InventoryHolder holder, int size) {
        ItemStack[] contents = new ItemStack[size];
        List<HumanEntity> viewers = Collections.synchronizedList(new ArrayList<>());

        return (Inventory) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{Inventory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getHolder" -> holder;
                    case "getSize" -> size;
                    case "getItem" -> contents[(Integer) args[0]];
                    case "setItem" -> {
                        contents[(Integer) args[0]] = (ItemStack) args[1];
                        yield null;
                    }
                    case "getContents" -> contents.clone();
                    case "getViewers" -> viewers;
                    case "equals" -> args != null && args.length == 1 && args[0] == proxy;
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> defaultReturn(method.getReturnType());
                }
        );
    }

    @SuppressWarnings("unchecked")
    private static List<HumanEntity> getViewersList(Inventory inv) {
        return inv.getViewers();
    }

    private static org.bukkit.OfflinePlayer createOfflinePlayerProxy(UUID uuid, String name) {
        return (org.bukkit.OfflinePlayer) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{org.bukkit.OfflinePlayer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> uuid;
                    case "getName" -> name;
                    case "isOnline" -> false;
                    case "hasPlayedBefore" -> false;
                    case "isOp" -> false;
                    default -> defaultReturn(method.getReturnType());
                }
        );
    }

    private static ItemFactory createItemFactoryProxy() {
        return (ItemFactory) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{ItemFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getItemMeta" -> {
                        Material mat = (Material) args[0];
                        yield (mat == null || mat == Material.AIR) ? null : createSerializableMetaProxy();
                    }
                    case "equals" -> {
                        ItemMeta m1 = (ItemMeta) args[0];
                        ItemMeta m2 = (ItemMeta) args[1];
                        if (isEmptyMeta(m1) && isEmptyMeta(m2)) yield true;
                        yield Objects.equals(m1, m2);
                    }
                    case "asMetaFor" -> args[0];
                    case "isApplicable" -> true;
                    default -> defaultReturn(method.getReturnType());
                }
        );
    }

    private static boolean isEmptyMeta(ItemMeta meta) {
        return meta == null || (!meta.hasDisplayName() && !meta.hasLore() && meta.getItemFlags().isEmpty());
    }

    private static ItemMeta createSerializableMetaProxy() {
        return (ItemMeta) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{ItemMeta.class},
                new SerializableMetaHandler()
        );
    }

    private static class SerializableMetaHandler implements java.lang.reflect.InvocationHandler, java.io.Serializable {
        private String displayName;
        private List<String> lore = new ArrayList<>();
        private final Set<org.bukkit.inventory.ItemFlag> flags = EnumSet.noneOf(org.bukkit.inventory.ItemFlag.class);

        @Override
        public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
            return switch (method.getName()) {
                case "setDisplayName" -> { displayName = (String) args[0]; yield null; }
                case "getDisplayName" -> displayName;
                case "hasDisplayName" -> displayName != null;
                case "setLore" -> {
                    lore = new ArrayList<>();
                    if (args != null && args[0] instanceof List<?> list) {
                        for (Object o : list) lore.add(String.valueOf(o));
                    }
                    yield null;
                }
                case "getLore" -> new ArrayList<>(lore);
                case "hasLore" -> !lore.isEmpty();
                case "addItemFlags" -> {
                    if (args != null && args[0] instanceof org.bukkit.inventory.ItemFlag[] arr) {
                        flags.addAll(Arrays.asList(arr));
                    }
                    yield null;
                }
                case "getItemFlags" -> EnumSet.copyOf(flags);
                case "hasItemFlag" -> flags.contains(args[0]);
                case "serialize" -> Collections.emptyMap();
                case "clone" -> proxy;
                case "equals" -> args != null && args.length == 1 && args[0] == proxy;
                case "hashCode" -> System.identityHashCode(proxy);
                default -> defaultReturn(method.getReturnType());
            };
        }
    }

    @SuppressWarnings("deprecation")
    private static org.bukkit.UnsafeValues createUnsafeValuesProxy() {
        return (org.bukkit.UnsafeValues) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{org.bukkit.UnsafeValues.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getDataVersion" -> 3955; // 1.21.1 data version
                    case "getMaterial" -> Material.getMaterial(String.valueOf(args[0]));
                    case "fromLegacy" -> args[0];
                    case "processClass" -> args[2];
                    default -> defaultReturn(method.getReturnType());
                }
        );
    }

    private static PluginManager createPluginManagerProxy() {
        return (PluginManager) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{PluginManager.class},
                (proxy, method, args) -> defaultReturn(method.getReturnType())
        );
    }

    private static BukkitScheduler createSchedulerProxy() {
        return (BukkitScheduler) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{BukkitScheduler.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "runTaskAsynchronously" -> {
                        Runnable r = (Runnable) args[1];
                        ASYNC_POOL.submit(r);
                        yield createTaskProxy();
                    }
                    case "runTask" -> {
                        Runnable r = (Runnable) args[1];
                        mainExecutor.execute(r);
                        yield createTaskProxy();
                    }
                    case "runTaskLater" -> createTaskProxy();
                    case "runTaskTimerAsynchronously" -> createTaskProxy();
                    default -> defaultReturn(method.getReturnType());
                }
        );
    }

    private static BukkitTask createTaskProxy() {
        int id = TASK_ID_GEN.getAndIncrement();
        AtomicBoolean cancelled = new AtomicBoolean(false);
        return (BukkitTask) Proxy.newProxyInstance(
                BukkitTestHarness.class.getClassLoader(),
                new Class<?>[]{BukkitTask.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getTaskId" -> id;
                    case "isCancelled" -> cancelled.get();
                    case "cancel" -> { cancelled.set(true); yield null; }
                    default -> defaultReturn(method.getReturnType());
                }
        );
    }

    private static Object defaultReturn(Class<?> returnType) {
        if (returnType == void.class) return null;
        if (returnType == boolean.class) return false;
        if (returnType == int.class) return 0;
        if (returnType == long.class) return 0L;
        if (returnType == float.class) return 0f;
        if (returnType == double.class) return 0d;
        return null;
    }

    private static class PlayerState {
        final UUID uuid;
        final String name;
        final Set<String> permissions;
        volatile boolean online = true;
        volatile Player player;
        volatile Inventory topInventory;
        volatile InventoryView view;

        PlayerState(UUID uuid, String name, Set<String> permissions) {
            this.uuid = uuid;
            this.name = name;
            this.permissions = permissions;
        }
    }
}
