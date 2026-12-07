package dev.aegisbans.core.text;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Expands {@code <gradient:#start:#end>text</gradient>} into per-character hex
 * codes understood by Adventure's legacy serializer. On legacy servers the hex
 * codes are later downgraded by {@link TextFeatures#downgrade(String)}.
 */
public final class Gradients {

    private static final Pattern GRADIENT = Pattern.compile(
            "<gradient:(#[0-9a-fA-F]{6}|[a-zA-Z_]+):(#[0-9a-fA-F]{6}|[a-zA-Z_]+)>(.*?)</gradient>",
            Pattern.DOTALL);

    private static final Map<String, Integer> NAMED = Map.ofEntries(
            Map.entry("black", 0x000000), Map.entry("dark_blue", 0x0000AA),
            Map.entry("dark_green", 0x00AA00), Map.entry("dark_aqua", 0x00AAAA),
            Map.entry("dark_red", 0xAA0000), Map.entry("dark_purple", 0xAA00AA),
            Map.entry("gold", 0xFFAA00), Map.entry("gray", 0xAAAAAA),
            Map.entry("dark_gray", 0x555555), Map.entry("blue", 0x5555FF),
            Map.entry("green", 0x55FF55), Map.entry("aqua", 0x55FFFF),
            Map.entry("red", 0xFF5555), Map.entry("light_purple", 0xFF55FF),
            Map.entry("yellow", 0xFFFF55), Map.entry("white", 0xFFFFFF));

    private Gradients() {
    }

    public static String expand(String input) {
        if (input == null || input.indexOf("<gradient:") < 0) {
            return input;
        }
        Matcher matcher = GRADIENT.matcher(input);
        StringBuilder out = new StringBuilder(input.length());
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(
                    gradient(rgb(matcher.group(1)), rgb(matcher.group(2)), matcher.group(3))));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\w+\\}");

    private static String gradient(int start, int end, String text) {
        // {placeholders} are restored after rendering; don't give them per-letter colours.
        Matcher placeholders = PLACEHOLDER.matcher(text);
        if (!placeholders.find()) {
            return colorRun(start, end, text);
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        int last = 0;
        placeholders.reset();
        while (placeholders.find()) {
            if (placeholders.start() > last) {
                out.append(colorRun(start, end, text.substring(last, placeholders.start())));
            }
            out.append(placeholders.group());
            last = placeholders.end();
        }
        if (last < text.length()) {
            out.append(colorRun(start, end, text.substring(last)));
        }
        return out.toString();
    }

    private static String colorRun(int start, int end, String text) {
        int[] points = text.codePoints().toArray();
        int steps = Math.max(1, points.length - 1);
        StringBuilder out = new StringBuilder(points.length * 9);
        for (int i = 0; i < points.length; i++) {
            double t = (double) i / steps;
            int red = lerp((start >> 16) & 0xFF, (end >> 16) & 0xFF, t);
            int green = lerp((start >> 8) & 0xFF, (end >> 8) & 0xFF, t);
            int blue = lerp(start & 0xFF, end & 0xFF, t);
            out.append(TextFeatures.hex((red << 16) | (green << 8) | blue));
            out.appendCodePoint(points[i]);
        }
        return out.toString();
    }

    private static int lerp(int from, int to, double t) {
        return (int) Math.round(from + (to - from) * t);
    }

    private static int rgb(String value) {
        if (value.startsWith("#")) {
            return Integer.parseInt(value.substring(1), 16);
        }
        return NAMED.getOrDefault(value.toLowerCase(Locale.ROOT), 0xFFFFFF);
    }
}
