package dev.aegisbans.core;

import java.util.Optional;
import java.util.UUID;

/**
 * Chooses the language for a player: an explicit saved preference wins, then the
 * Minecraft client locale, then the configured default.
 */
public final class LanguageService {

    private final IdentityService identities;
    private final PluginConfig config;
    private final Messages messages;

    public LanguageService(IdentityService identities, PluginConfig config) {
        this(identities, config, null);
    }

    public LanguageService(IdentityService identities, PluginConfig config, Messages messages) {
        this.identities = identities;
        this.config = config;
        this.messages = messages;
    }

    public String localeFor(UUID uuid, String clientLocale) {
        if (uuid != null) {
            Optional<String> saved = identities.language(uuid);
            if (saved.isPresent()) {
                return saved.get();
            }
        }
        if (clientLocale != null && !clientLocale.isBlank()
                && config.getBoolean("settings.use-client-locale", true)) {
            return clientLocale;
        }
        return config.getString("settings.default-language", "en");
    }

    /** Persists a player's explicit language choice. */
    public void setLanguage(UUID uuid, String locale) {
        if (uuid == null || locale == null || locale.isBlank()) {
            return;
        }
        String normalized = Messages.normalize(locale);
        if (messages != null && !messages.supports(normalized)) {
            throw new IllegalArgumentException("Unknown language: " + locale);
        }
        identities.setLanguage(uuid, normalized);
    }
}
