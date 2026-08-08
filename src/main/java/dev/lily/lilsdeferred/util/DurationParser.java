package dev.lily.lilsdeferred.util;

import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DurationParser {

    private static final Pattern PART_PATTERN = Pattern.compile("(\\d+)([smhdw])");

    private DurationParser() {
    }

    public static Duration parse(String input) {

        if (input == null || input.isBlank()) throw new IllegalArgumentException("Duration cannot be empty.");

        String value = input.trim().toLowerCase(Locale.ROOT);

        Matcher matcher = PART_PATTERN.matcher(value);

        long totalSeconds = 0;
        int position = 0;

        while (matcher.find()) {

            if (matcher.start() != position) throw invalidDuration();

            long amount;

            try {
                amount = Long.parseLong(matcher.group(1));
            } catch (NumberFormatException exception) {
                throw invalidDuration();
            }

            long multiplier = switch (matcher.group(2)) {
                case "s" -> 1;
                case "m" -> 60;
                case "h" -> 3_600;
                case "d" -> 86_400;
                case "w" -> 604_800;
                default -> throw invalidDuration();
            };

            try {

                totalSeconds = Math.addExact(totalSeconds, Math.multiplyExact(amount, multiplier));

            } catch (ArithmeticException exception) {
                throw new IllegalArgumentException("Duration is too large.");
            }

            position = matcher.end();
        }

        if (position != value.length() || totalSeconds <= 0) throw invalidDuration();

        return Duration.ofSeconds(totalSeconds);
    }

    private static IllegalArgumentException invalidDuration() {

        return new IllegalArgumentException("Invalid duration. Examples: 30s, 10m, 2h, 1d, 1h30m.");
    }
}