package dev.stafftools;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses and formats durations like "30m", "2h", "1d12h", "1w". */
public final class DurationUtil {

    private static final Pattern PART = Pattern.compile("(\\d+)([smhdw])", Pattern.CASE_INSENSITIVE);

    private DurationUtil() {}

    /** @return milliseconds, or -1 if the input is invalid. */
    public static long parse(String input) {
        if (input == null || input.isBlank()) return -1;
        String s = input.trim().toLowerCase();
        Matcher m = PART.matcher(s);
        long total = 0;
        int consumed = 0;
        while (m.find()) {
            if (m.start() != consumed) return -1;
            long n;
            try {
                n = Long.parseLong(m.group(1));
            } catch (NumberFormatException ex) {
                return -1;
            }
            long unit = switch (m.group(2).charAt(0)) {
                case 's' -> 1_000L;
                case 'm' -> 60_000L;
                case 'h' -> 3_600_000L;
                case 'd' -> 86_400_000L;
                case 'w' -> 604_800_000L;
                default -> 0L;
            };
            total += n * unit;
            consumed = m.end();
        }
        if (consumed != s.length() || total <= 0) return -1;
        return total;
    }

    public static String format(long ms) {
        if (ms <= 0) return "0s";
        long sec = (ms + 999) / 1000;
        long d = sec / 86400;
        sec %= 86400;
        long h = sec / 3600;
        sec %= 3600;
        long m = sec / 60;
        long s = sec % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append("d ");
        if (h > 0) sb.append(h).append("h ");
        if (m > 0) sb.append(m).append("m ");
        if (s > 0 && d == 0) sb.append(s).append("s ");
        return sb.toString().trim();
    }
}
