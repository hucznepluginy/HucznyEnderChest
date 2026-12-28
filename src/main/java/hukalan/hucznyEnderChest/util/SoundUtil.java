package hukalan.hucznyEnderChest.util;

import hukalan.hucznyEnderChest.Main;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Plays configured sounds in a version-tolerant way.
 *
 * <p>Two formats are accepted in {@code sounds.yml}:</p>
 * <ul>
 *   <li>the Bukkit enum name (e.g. {@code BLOCK_ENDER_CHEST_OPEN} or the legacy {@code BLOCK_ENDERCHEST_OPEN}),</li>
 *   <li>a namespaced sound key (e.g. {@code minecraft:block.ender_chest.open} or {@code ui.button.click}).</li>
 * </ul>
 *
 * <p>Sound constants are looked up <b>reflectively</b> instead of calling
 * {@code Sound.valueOf(String)}. Since 1.21.3 Bukkit's {@code Sound} is an interface, while on
 * 1.21.0&ndash;1.21.2 (and older) it is an enum, so a directly linked {@code valueOf} call is compiled
 * either against a class or against an interface and fails on the other platform with
 * {@link IncompatibleClassChangeError} ("Method 'org.bukkit.Sound org.bukkit.Sound.valueOf(java.lang.String)'
 * must be Methodref constant"). The constants themselves
 * ({@code public static final Sound BLOCK_ENDER_CHEST_OPEN}) exist in both shapes and can be read
 * through {@link Class#getField(String)}, which links the same way on every version.</p>
 *
 * <p>Resolution results (including "this name has no matching sound constant") are cached, because
 * a GUI can easily play hundreds of sounds per minute and a reflective miss is not free either.</p>
 */
public final class SoundUtil {

    private static final Map<String, Optional<Sound>> CONSTANT_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> WARNED = new ConcurrentHashMap<>();
    private static final float DEFAULT_VOLUME = 1.0f;
    private static final float DEFAULT_PITCH = 1.0f;

    private SoundUtil() {
    }

    /**
     * Plays {@code soundName} to a single player.
     *
     * @param soundName configured sound name, blank/null disables the sound
     * @param volume    volume multiplier (config value, {@code <= 0} falls back to 1.0)
     * @param pitch     pitch multiplier (config value, {@code <= 0} falls back to 1.0)
     */
    public static void play(Player player, String soundName, float volume, float pitch) {
        if (player == null || soundName == null) {
            return;
        }
        final String raw = soundName.trim();
        if (raw.isEmpty()) {
            return;
        }

        final float safeVolume = volume > 0f ? volume : DEFAULT_VOLUME;
        final float safePitch = pitch > 0f ? pitch : DEFAULT_PITCH;

        final Optional<Sound> constant = resolveEnum(raw);
        try {
            if (constant.isPresent()) {
                player.playSound(player.getLocation(), constant.get(), safeVolume, safePitch);
                return;
            }
            player.playSound(player.getLocation(), toNamespacedKey(raw), safeVolume, safePitch);
        } catch (RuntimeException | LinkageError e) {
            warnOnce(raw, getLogger(), "Could not play sound '" + raw + "' configured in sounds.yml ("
                    + e.getClass().getSimpleName() + ")");
        }
    }

    /**
     * @return {@code true} when the name resolves to a Bukkit {@link Sound} constant on this server version
     */
    public static boolean isEnumSound(String soundName) {
        return soundName != null && resolveEnum(soundName.trim()).isPresent();
    }

    private static Optional<Sound> resolveEnum(String raw) {
        return CONSTANT_CACHE.computeIfAbsent(raw, key -> Optional.ofNullable(lookupSoundConstant(toConstantName(key))));
    }

    /**
     * Normalises a configured value to the shape of a {@link Sound} constant name, for example
     * {@code minecraft:block.ender_chest.open}, {@code block.ender_chest.open} and
     * {@code BLOCK_ENDER_CHEST_OPEN} all become {@code BLOCK_ENDER_CHEST_OPEN}.
     */
    static String toConstantName(String raw) {
        String name = raw.trim().toUpperCase(Locale.ROOT)
                .replace('.', '_')
                .replace('-', '_')
                .replace(':', '_');
        if (name.startsWith("MINECRAFT_")) {
            name = name.substring("MINECRAFT_".length());
        }
        return name;
    }

    /**
     * Reads a {@code public static final Sound} constant through reflection.
     *
     * <p>Reflection is intentional: {@link Sound} is an enum on 1.21.0&ndash;1.21.2 and an interface
     * since 1.21.3, so any direct {@code Sound.valueOf(...)} call breaks with
     * {@link IncompatibleClassChangeError} when the server does not match the compile-time API.
     * The constants (and thus {@link Class#getField(String)}) look identical on both.</p>
     *
     * @return the constant, or {@code null} when this server version has no constant of that name
     */
    private static Sound lookupSoundConstant(String constantName) {
        try {
            Field field = Sound.class.getField(constantName);
            if (!Modifier.isStatic(field.getModifiers())) {
                return null;
            }
            Object value = field.get(null);
            return value instanceof Sound ? (Sound) value : null;
        } catch (NoSuchFieldException | IllegalAccessException | RuntimeException | LinkageError e) {
            // No such constant on this server version (or the server API class itself cannot be linked):
            // the caller falls back to the namespaced key overload of playSound.
            return null;
        }
    }

    private static String toNamespacedKey(String raw) {
        String key = raw.toLowerCase(Locale.ROOT);
        if (key.indexOf(':') < 0) {
            key = "minecraft:" + key;
        }
        return key;
    }

    private static void warnOnce(String raw, Logger logger, String message) {
        if (WARNED.putIfAbsent(raw.toUpperCase(Locale.ROOT), Boolean.TRUE) == null && logger != null) {
            logger.log(Level.WARNING, message);
        }
    }

    private static Logger getLogger() {
        Main instance = Main.getInstance();
        return instance != null ? instance.getLogger() : Bukkit.getLogger();
    }

    /**
     * Clears caches, used by {@code /aec reload} so edited sound names are re-resolved.
     */
    public static void clearCache() {
        CONSTANT_CACHE.clear();
        WARNED.clear();
    }
}
