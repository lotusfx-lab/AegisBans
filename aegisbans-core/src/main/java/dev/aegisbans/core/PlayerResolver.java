package dev.aegisbans.core;

import java.util.Optional;
import java.util.UUID;
import dev.aegisbans.api.PlayerIdentity;

/** Resolves a name, UUID or IP into a stable identity. Implemented per platform. */
public interface PlayerResolver {

    Optional<PlayerIdentity> resolve(String input);

    Optional<PlayerIdentity> online(UUID uuid);
}
