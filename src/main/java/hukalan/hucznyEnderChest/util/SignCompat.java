package hukalan.hucznyEnderChest.util;

import org.bukkit.block.Sign;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Version compatible access to the sign API.
 *
 * <p>The plugin supports 1.16 - 1.21+ servers, but the sign API changed in 1.20:</p>
 * <ul>
 *     <li>1.16 - 1.19: only {@code Sign#getLine(int)} and {@code Sign#setLine(int, String)} exist -
 *         signs have no sides, cannot be waxed and there is no API to open the sign editor
 *         ({@code Player#openSign} was added in 1.20), so the search falls back to the chat prompt
 *         there (see {@code settings.search-mode}).</li>
 *     <li>1.20+: {@code org.bukkit.block.sign.Side}/{@code SignSide}, {@code Sign#getSide(Side)},
 *         {@code Sign#setWaxed(boolean)}, {@code Player#openSign(Sign)} and
 *         {@code Player#openSign(Sign, Side)}.</li>
 * </ul>
 *
 * <p>Referencing {@code Side}, {@code SignSide} or {@code Sign#setWaxed} directly would make the
 * plugin fail with {@code NoClassDefFoundError} on 1.16 - 1.19, so every 1.20+ method is looked up
 * reflectively once and the legacy setters stay as the fallback. The lookup also keeps the source
 * compilable against the 1.16.5 API used by the legacy artifact.</p>
 */
public final class SignCompat {

    /** {@code Sign#getSide(Side)} - {@code null} on servers older than 1.20. */
    private static final Method SIGN_GET_SIDE;
    /** The {@code Side.FRONT} constant - {@code null} on servers older than 1.20. */
    private static final Object SIDE_FRONT;
    /** {@code SignSide#setLine(int, String)} - {@code null} on servers older than 1.20. */
    private static final Method SIDE_SET_LINE;
    /** {@code Sign#setWaxed(boolean)} - {@code null} on servers older than 1.20. */
    private static final Method SIGN_SET_WAXED;
    /** {@code Player#openSign(Sign, Side)} - {@code null} on servers older than 1.20. */
    private static final Method PLAYER_OPEN_SIGN_SIDE;
    /**
     * {@code Player#openSign(Sign)} - {@code null} on servers older than 1.20 (the method does not
     * exist in the 1.16.5 API the legacy artifact is compiled against), so it is looked up
     * reflectively as well.
     */
    private static final Method PLAYER_OPEN_SIGN;

    static {
        Method getSide;
        Object front;
        Method sideSetLine;
        Method openSignSide = null;
        try {
            Class<?> sideClass = Class.forName("org.bukkit.block.sign.Side");
            front = sideClass.getField("FRONT").get(null);
            getSide = Sign.class.getMethod("getSide", sideClass);
            // SignSide is the return type of getSide - looking it up that way keeps the
            // class name in a single string, so nothing is linked before it is needed.
            sideSetLine = getSide.getReturnType().getMethod("setLine", int.class, String.class);
            openSignSide = Player.class.getMethod("openSign", Sign.class, sideClass);
        } catch (Throwable ignored) {
            // 1.16 - 1.19: there are no sign sides, the deprecated setters below are used instead
            getSide = null;
            front = null;
            sideSetLine = null;
        }

        Method setWaxed;
        try {
            setWaxed = Sign.class.getMethod("setWaxed", boolean.class);
        } catch (Throwable ignored) {
            setWaxed = null;
        }

        Method openSign;
        try {
            openSign = Player.class.getMethod("openSign", Sign.class);
        } catch (Throwable ignored) {
            openSign = null;
        }

        SIGN_GET_SIDE = getSide;
        SIDE_FRONT = front;
        SIDE_SET_LINE = sideSetLine;
        SIGN_SET_WAXED = setWaxed;
        PLAYER_OPEN_SIGN_SIDE = openSignSide;
        PLAYER_OPEN_SIGN = openSign;
    }

    private SignCompat() {
    }

    /** @return {@code true} when the server has the 1.20+ sign API (sign sides) */
    public static boolean supportsSignSides() {
        return SIGN_GET_SIDE != null && SIDE_FRONT != null && SIDE_SET_LINE != null;
    }

    /**
     * Writes the four lines to the front side of the sign. The lines are used as given, so colour
     * codes have to be applied by the caller ({@link ChatUtil#color(String)}).
     */
    public static void writeLines(Sign sign, List<String> lines) {
        if (sign == null) return;
        writeLines(sign, lines, frontSide(sign));
    }

    /**
     * Core of {@link #writeLines(Sign, List)}, split out so both code paths can be tested without
     * a server: a non-null {@code signSide} writes through {@code SignSide#setLine(int, String)},
     * {@code null} falls back to the deprecated {@code Sign#setLine(int, String)} - the only
     * variant that exists on 1.16 - 1.19.
     */
    static void writeLines(Sign sign, List<String> lines, Object signSide) {
        if (sign == null) return;
        for (int i = 0; i < 4; i++) {
            String line = lines != null && i < lines.size() && lines.get(i) != null ? lines.get(i) : "";
            if (signSide != null && SIDE_SET_LINE != null) {
                invoke(SIDE_SET_LINE, signSide, i, line);
            } else {
                setLegacyLine(sign, i, line);
            }
        }
    }

    /** Removes the wax so the temporary search sign can be edited (no-op before 1.20). */
    public static void setUnwaxed(Sign sign) {
        if (sign == null || SIGN_SET_WAXED == null) return;
        invoke(SIGN_SET_WAXED, sign, false);
    }

    /**
     * Opens the front side of the sign editor. A no-op on servers without the sign editor API
     * (before 1.20) - callers check {@link #supportsSignSides()} first and use the chat prompt there.
     */
    public static void openSignEditor(Player player, Sign sign) {
        if (player == null || sign == null) return;
        if (PLAYER_OPEN_SIGN_SIDE != null && SIDE_FRONT != null) {
            if (invoke(PLAYER_OPEN_SIGN_SIDE, player, sign, SIDE_FRONT)) {
                return;
            }
        }
        if (PLAYER_OPEN_SIGN != null) {
            invoke(PLAYER_OPEN_SIGN, player, sign);
        }
    }

    @SuppressWarnings("deprecation")
    private static void setLegacyLine(Sign sign, int index, String line) {
        sign.setLine(index, line);
    }

    private static Object frontSide(Sign sign) {
        if (SIGN_GET_SIDE == null || SIDE_FRONT == null) return null;
        try {
            return SIGN_GET_SIDE.invoke(sign, SIDE_FRONT);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean invoke(Method method, Object target, Object... args) {
        try {
            method.invoke(target, args);
            return true;
        } catch (Throwable ignored) {
            // Sign not editable / unexpected server build - the caller falls back to the legacy API
            return false;
        }
    }
}
