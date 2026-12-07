package dev.aegisbans.core.text;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Version-aware text capabilities.
 *
 * <p>Minecraft clients support 24-bit RGB chat colours from 1.16, but AegisBans
 * only enables gradients from 1.16.5 upwards; legacy servers get the nearest
 * classic colour instead.
 */
public final class TextFeatures {

    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?");

    /** Legacy colour palette (code, packed RGB). */
    private static final Map<Character, Integer> PALETTE = Map.ofEntries(
            Map.entry('0', 0x000000), Map.entry('1', 0x0000AA), Map.entry('2', 0x00AA00),
            Map.entry('3', 0x00AAAA), Map.entry('4', 0xAA0000), Map.entry('5', 0xAA00AA),
            Map.entry('6', 0xFFAA00), Map.entry('7', 0xAAAAAA), Map.entry('8', 0x555555),
            Map.entry('9', 0x5555FF), Map.entry('a', 0x55FF55), Map.entry('b', 0x55FFFF),
            Map.entry('c', 0xFF5555), Map.entry('d', 0xFF55FF), Map.entry('e', 0xFFFF55),
            Map.entry('f', 0xFFFFFF));

    private TextFeatures() {
    }

    /** True for Minecraft 1.16.5 and above. Unknown versions default to true. */
    public static boolean supportsRgb(String minecraftVersion) {
        if (minecraftVersion == null) {
            return true;
        }
        Matcher matcher = VERSION.matcher(minecraftVersion);
        if (!matcher.find()) {
            return true;
        }
        int major;
        int minor;
        int patch;
        try {
            major = Integer.parseInt(matcher.group(1));
            minor = Integer.parseInt(matcher.group(2));
            patch = matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3));
        } catch (NumberFormatException numericOverflow) {
            return true; // an absurd but recognisable version number -> assume modern
        }
        if (major < 1) {
            return false;
        }
        if (major > 1) {
            return true;
        }
        if (minor != 16) {
            return minor > 16;
        }
        return patch >= 5;
    }

    /** Replaces {@code &#rrggbb} with the closest legacy colour code. */
    public static String downgrade(String input) {
        if (input == null || input.indexOf("&#") < 0) {
            return input;
        }
        Matcher matcher = HEX.matcher(input);
        StringBuilder out = new StringBuilder(input.length());
        while (matcher.find()) {
            int rgb = Integer.parseInt(matcher.group(1), 16);
            matcher.appendReplacement(out, Matcher.quoteReplacement("&" + nearestLegacy(rgb)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    static char nearestLegacy(int rgb) {
        int red = (rgb >> 16) & 0xFF;
        int green = (rgb >> 8) & 0xFF;
        int blue = rgb & 0xFF;
        char best = 'f';
        long bestDistance = Long.MAX_VALUE;
        for (Map.Entry<Character, Integer> entry : PALETTE.entrySet()) {
            int candidate = entry.getValue();
            int dr = red - ((candidate >> 16) & 0xFF);
            int dg = green - ((candidate >> 8) & 0xFF);
            int db = blue - (candidate & 0xFF);
            long distance = (long) dr * dr + (long) dg * dg + (long) db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = entry.getKey();
            }
        }
        return best;
    }

    static String hex(int rgb) {
        return String.format(Locale.ROOT, "&#%06x", rgb & 0xFFFFFF);
    }
}
