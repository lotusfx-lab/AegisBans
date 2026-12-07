package dev.aegisbans.core;

import dev.aegisbans.core.text.Gradients;
import dev.aegisbans.core.text.TextFeatures;
import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Version gating for RGB gradients and the gradient expander. */
class TextFeaturesTest {

    @Test
    void rgbIsOnlyEnabledFrom1165() {
        assertFalse(TextFeatures.supportsRgb("1.8.8-R0.1-SNAPSHOT"));
        assertFalse(TextFeatures.supportsRgb("1.12.2-R0.1-SNAPSHOT"));
        assertFalse(TextFeatures.supportsRgb("1.16.4-R0.1-SNAPSHOT"));
        assertTrue(TextFeatures.supportsRgb("1.16.5-R0.1-SNAPSHOT"));
        assertTrue(TextFeatures.supportsRgb("1.17.1-R0.1-SNAPSHOT"));
        assertTrue(TextFeatures.supportsRgb("1.21.4-R0.1-SNAPSHOT"));
        assertTrue(TextFeatures.supportsRgb("2.0.0"));
        assertTrue(TextFeatures.supportsRgb("unknown"), "unknown versions keep modern behaviour");
    }

    @Test
    void legacyVersionsGetTheNearestClassicColour() {
        String downgraded = TextFeatures.downgrade("&#ff0000red &#00ff00green &#ffffffwhite");
        assertFalse(downgraded.contains("&#"), downgraded);
        assertTrue(Pattern.compile("&[0-9a-f]red &[0-9a-f]green &[0-9a-f]white").matcher(downgraded).matches(),
                downgraded);
        assertEquals("&f", TextFeatures.downgrade("&#ffffff"));
        assertEquals("&0", TextFeatures.downgrade("&#000000"));
    }

    @Test
    void gradientsExpandToPerCharacterHex() {
        String expanded = Gradients.expand("<gradient:#ff0000:#00ff00>abc</gradient>");
        assertTrue(expanded.startsWith("&#ff0000a"), expanded);
        assertTrue(expanded.contains("b"));
        assertTrue(expanded.endsWith("&#00ff00c"), expanded);

        assertEquals("plain", Gradients.expand("plain"));
        assertEquals("&cred", Gradients.expand("&cred"));
        assertTrue(Gradients.expand("<gradient:red:blue>x</gradient>").startsWith("&#ff5555x"));
    }

    @Test
    void gradientIsDowngradedOnLegacyServers() {
        String expanded = Gradients.expand("<gradient:#ff0000:#00ff00>abc</gradient>");
        String downgraded = TextFeatures.downgrade(expanded);
        assertFalse(downgraded.contains("&#"), downgraded);
        assertEquals(3, downgraded.replaceAll("&[0-9a-f]", "").length(), "text characters preserved");
    }
}
