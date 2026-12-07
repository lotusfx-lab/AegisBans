package dev.aegisbans.core;

import dev.aegisbans.api.AegisApi;
import dev.aegisbans.core.api.AegisApiImpl;
import dev.aegisbans.core.api.EventBus;
import dev.aegisbans.core.storage.PunishmentStorage;
import dev.aegisbans.core.storage.StorageFactory;
import dev.aegisbans.core.text.PlaceholderResolver;
import dev.aegisbans.core.web.WebServer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.function.BiFunction;

/** Assembles the shared components for a platform adapter. */
public final class AegisCore {

    public static final String VERSION = "1.0.0";

    /** Running version from package metadata when available. */
    public static String version() {
        String version = AegisCore.class.getPackage().getImplementationVersion();
        return version == null || version.isBlank() ? VERSION : version;
    }

    private final PluginConfig config;
    private final Messages messages;
    private final PunishmentStorage storage;
    private final IdentityService identities;
    private final PunishmentCache cache;
    private final LanguageService language;
    private final PlayerResolver resolver;
    private final PunishmentService service;
    private final CommandDispatcher dispatcher;
    private final AegisApi api;
    private final WebServer web;
    private final EventBus events;
    private volatile PlaceholderResolver placeholderResolver = PlaceholderResolver.noop();

    public AegisCore(Path dataDirectory, String serverName, PlatformHook hook,
                     BiFunction<PunishmentStorage, IdentityService, PlayerResolver> resolverFactory,
                     InputStream defaultConfig, InputStream defaultMessages,
                     java.util.function.BooleanSupplier reloadHook) throws IOException, SQLException {
        this(dataDirectory, serverName, hook, resolverFactory, defaultConfig, defaultMessages,
                reloadHook, null);
    }

    /** Reuse {@code sharedEvents} (e.g. across reloads) so subscriptions are not lost. */
    public AegisCore(Path dataDirectory, String serverName, PlatformHook hook,
                     BiFunction<PunishmentStorage, IdentityService, PlayerResolver> resolverFactory,
                     InputStream defaultConfig, InputStream defaultMessages,
                     java.util.function.BooleanSupplier reloadHook,
                     EventBus sharedEvents) throws IOException, SQLException {
        Files.createDirectories(dataDirectory);
        this.config = new PluginConfig(dataDirectory.resolve("config.yml"), defaultConfig);
        GeyserSupport.configure(config);
        OfflineUuidSupport.configureMode(
                UuidMode.from(config.getString("settings.uuid-mode", "auto")));
        this.messages = new Messages(dataDirectory, config.getString("settings.default-language", "en"),
                defaultMessages);
        this.storage = StorageFactory.create(config, dataDirectory);
        boolean constructed = false;
        try {
            this.identities = new IdentityService(storage,
                    config.getInt("settings.identity-cache-max-entries", 5000));
            this.cache = new PunishmentCache(storage, config);
            this.language = new LanguageService(identities, config, messages);
            this.resolver = resolverFactory.apply(storage, identities);
            this.events = sharedEvents == null ? new EventBus() : sharedEvents;
            this.service = new PunishmentService(storage, config, cache, events);
            Templates templates = new Templates(dataDirectory.resolve("templates.yml"));
            WarnEscalation escalation = new WarnEscalation(config.getSection("warn-escalation"));
            this.dispatcher = new CommandDispatcher(service, identities, language, templates, escalation,
                    messages, config, resolver, hook, serverName, reloadHook);
            this.api = new AegisApiImpl(service, identities, language, events, version());
            this.web = config.getBoolean("web.enabled", false)
                    ? new WebServer(config, storage, identities, messages) : null;
            constructed = true;
        } catch (IOException | RuntimeException exception) {
            if (!constructed) {
                // Construction failed partway; don't leak connections, scheduler threads or sockets.
                closeQuietly(storage);
            }
            throw exception;
        }
    }

    private static void closeQuietly(PunishmentStorage storage) {
        try { storage.close(); } catch (RuntimeException ignored) { /* nothing more */ }
    }

    public PluginConfig config() {
        return config;
    }

    public Messages messages() {
        return messages;
    }

    public PunishmentStorage storage() {
        return storage;
    }

    public IdentityService identities() {
        return identities;
    }

    public PunishmentCache cache() {
        return cache;
    }

    public LanguageService language() {
        return language;
    }

    public PlayerResolver resolver() {
        return resolver;
    }

    public PunishmentService service() {
        return service;
    }

    public CommandDispatcher dispatcher() {
        return dispatcher;
    }

    /** Event bus; can be shared across reloads. */
    public EventBus events() {
        return events;
    }

    /** Public API consumed by other plugins. */
    public AegisApi api() {
        return api;
    }

    /** Expands external placeholders in messages. Never null. */
    public PlaceholderResolver placeholderResolver() {
        return placeholderResolver;
    }

    public void setPlaceholderResolver(PlaceholderResolver placeholderResolver) {
        this.placeholderResolver = placeholderResolver == null
                ? PlaceholderResolver.noop() : placeholderResolver;
    }

    public WebServer web() {
        return web;
    }

    /** Best-effort shutdown; a failure in one component must not skip the rest. */
    public void shutdown() {
        try {
            if (web != null) {
                web.close();
            }
        } catch (RuntimeException ignored) { /* still shut down storage */ }
        try {
            cache.close();
        } catch (RuntimeException ignored) { /* still shut down storage */ }
        try {
            storage.close();
        } catch (RuntimeException ignored) { /* nothing more we can do */ }
    }
}
