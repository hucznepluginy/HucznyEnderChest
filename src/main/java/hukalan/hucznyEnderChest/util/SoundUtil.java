package hukalan.hucznyEnderChest.util;

import org.bukkit.Sound;
import org.bukkit.entity.Player;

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
 * <p>Resolution results (including "this name is not a valid enum constant") are cached, because
 * a GUI can easily play hundreds of sounds per minute and {@link Sound#valueOf(String)} throws
 * (and fills the stack trace with garbage) on every typo.</p>
 */
public final class SoundUtil {

    private static final Map<String, Optional<Sound>> ENUM_CACHE = new ConcurrentHashMap<>();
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

        final Optional<Sound> enumSound = resolveEnum(raw);
        try {
            if (enumSound.isPresent()) {
                player.playSound(player.getLocation(), enumSound.get(), safeVolume, safePitch);
                return;
            }
            player.playSound(player.getLocation(), toNamespacedKey(raw), safeVolume, safePitch);
        } catch (IllegalArgumentException e) {
            warnOnce(raw, org.bukkit.Bukkit.getLogger(), "Unknown sound '" + raw + "' configured in sounds.yml");
        }
    }

    /**
     * @return {@code true} when the name resolves to a Bukkit {@link Sound} enum constant
     */
    public static boolean isEnumSound(String soundName) {
        return soundName != null && resolveEnum(soundName.trim()).isPresent();
    }

    private static Optional<Sound> resolveEnum(String raw) {
        return ENUM_CACHE.computeIfAbsent(raw, key -> {
            try {
                return Optional.of(Sound.valueOf(key.toUpperCase(Locale.ROOT).replace('.', '_').replace(':', '_')));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        });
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

    /**
     * Clears caches, used by {@code /aec reload} so edited sound names are re-resolved.
     */
    public static void clearCache() {
        ENUM_CACHE.clear();
        WARNED.clear();
    }
}
