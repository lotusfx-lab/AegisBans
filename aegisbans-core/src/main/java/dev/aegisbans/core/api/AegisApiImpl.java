package dev.aegisbans.core.api;

import dev.aegisbans.api.AegisApi;
import dev.aegisbans.api.AegisEvent;
import dev.aegisbans.api.AegisSubscription;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentRequest;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.core.IdentityService;
import dev.aegisbans.core.LanguageService;
import dev.aegisbans.core.PunishmentService;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** Core implementation of the public API. */
public final class AegisApiImpl implements AegisApi {

    private final PunishmentService service;
    private final IdentityService identities;
    private final LanguageService languages;
    private final EventBus events;
    private final String version;

    public AegisApiImpl(PunishmentService service, IdentityService identities, LanguageService languages,
                        EventBus events, String version) {
        this.service = service;
        this.identities = identities;
        this.languages = languages;
        this.events = events;
        this.version = version;
    }

    @Override
    public String version() {
        return version;
    }

    @Override
    public Punishment punish(PunishmentRequest request) {
        return service.punish(request);
    }

    @Override
    public boolean undo(UUID id) {
        return service.undo(id);
    }

    @Override
    public int undo(PunishmentType type, TargetType targetType, String target) {
        return service.undo(type, targetType, target);
    }

    @Override
    public Optional<Punishment> activeBan(PlayerIdentity identity, Instant now) {
        return service.activeBan(identity, now);
    }

    @Override
    public Optional<Punishment> activeMute(PlayerIdentity identity, Instant now) {
        return service.activeMute(identity, now);
    }

    @Override
    public int activeWarnCount(PlayerIdentity identity, Instant now) {
        return service.activeWarnCount(identity, now);
    }

    @Override
    public List<Punishment> history(TargetType targetType, String target) {
        return service.history(targetType, target);
    }

    @Override
    public List<PlayerIdentity> alts(String ip) {
        return identities.alts(ip);
    }

    @Override
    public Optional<String> language(UUID playerUuid) {
        return identities.language(playerUuid);
    }

    @Override
    public void setLanguage(UUID playerUuid, String locale) {
        languages.setLanguage(playerUuid, locale);
    }

    @Override
    public <T extends AegisEvent> AegisSubscription subscribe(Class<T> eventType, Consumer<T> listener) {
        return events.subscribe(eventType, listener);
    }
}
