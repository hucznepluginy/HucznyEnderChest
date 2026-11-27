package hukalan.hucznyEnderChest.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RangeUtil {

    public static List<Integer> parseRange(String input) {
        if (input == null) return Collections.emptyList();
        input = input.trim();
        List<Integer> result = new ArrayList<>();
        if (input.contains(";")) {
            String[] parts = input.split(";");
            if (parts.length == 2) {
                try {
                    int start = Integer.parseInt(parts[0].trim());
                    int end = Integer.parseInt(parts[1].trim());
                    int min = Math.min(start, end);
                    int max = Math.max(start, end);
                    for (int i = min; i <= max; i++) {
                        result.add(i);
                    }
                } catch (NumberFormatException ignored) {}
            }
        } else {
            try {
                result.add(Integer.parseInt(input));
            } catch (NumberFormatException ignored) {}
        }
        return result;
    }
}
