package dev.aegisbans.bukkit.placeholder;

import dev.aegisbans.bukkit.AegisBansBukkit;
import dev.aegisbans.core.AegisCore;
import dev.aegisbans.core.DurationParser;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.core.TimeUtil;
import dev.aegisbans.core.util.TtlCache;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * PlaceholderAPI expansion exposing AegisBans state as {@code %aegisbans_<name>%}.
 * All hot placeholders are served from AegisBans' in-memory caches; history is
 * cached briefly because PAPI can request many tokens for one player per tick.
 */
public final class AegisBansExpansion extends PlaceholderExpansion {

    private final AegisBansBukkit plugin;
    /** Small summary instead of caching up to 200 full Punishment objects per player. */
    private final TtlCache<UUID, HistorySummary> historyCache = new TtlCache<>(5_000, 256);

    private record HistorySummary(int count, String lastType) {
    }

    public AegisBansExpansion(AegisBansBukkit plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "aegisbans";
    }

    @Override
    public String getAuthor() {
        return "AegisBans";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String getRequiredPlugin() {
        return plugin.getName();
    }

    @Override
    public boolean canRegister() {
        return true;
    }

    @Override
    public List<String> getPlaceholders() {
        return List.of(
                "is_banned", "ban_reason", "ban_duration", "ban_expires", "ban_id",
                "is_muted", "mute_reason", "mute_duration", "mute_expires", "mute_id",
                "is_punished", "warn_count", "punishment_count", "last_punishment", "version");
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (player == null || params == null) {
            return null;
        }
        String key = params.toLowerCase(Locale.ROOT);
        if (key.equals("version")) {
            return plugin.getDescription().getVersion();
        }
        AegisCore core = plugin.core();
        if (core == null) {
            return null;
        }

        UUID uuid = player.getUniqueId();
        Instant now = Instant.now();

        // Resolve the identity once, from the identity cache (no DB round-trip).
        PlayerIdentity identity = new PlayerIdentity(
                player.getName(), uuid, core.identities().lastIp(uuid).orElse(null));

        return switch (key) {
            case "is_banned", "ban_reason", "ban_duration", "ban_expires", "ban_id" ->
                    banValue(key, core, identity, now);
            case "is_muted", "mute_reason", "mute_duration", "mute_expires", "mute_id" ->
                    muteValue(key, core, identity, now);
            case "is_punished" -> bool(core.service().activeBan(identity, now).isPresent()
                    || core.service().activeMute(identity, now).isPresent());
            case "warn_count" -> String.valueOf(core.service().activeWarnCount(identity, now));
            case "punishment_count" -> String.valueOf(history(core, uuid).count());
            case "last_punishment" -> history(core, uuid).lastType();
            default -> null;
        };
    }

    private String banValue(String key, AegisCore core, PlayerIdentity identity, Instant now) {
        Optional<Punishment> ban = core.service().activeBan(identity, now);
        return switch (key) {
            case "is_banned" -> bool(ban.isPresent());
            case "ban_reason" -> ban.map(Punishment::reason).orElse("");
            case "ban_duration" -> ban.map(punishment -> DurationParser.format(punishment.duration())).orElse("");
            case "ban_expires" -> ban.map(punishment -> expiry(punishment)).orElse("");
            case "ban_id" -> ban.map(punishment -> punishment.id().toString()).orElse("");
            default -> null;
        };
    }

    private String muteValue(String key, AegisCore core, PlayerIdentity identity, Instant now) {
        Optional<Punishment> mute = core.service().activeMute(identity, now);
        return switch (key) {
            case "is_muted" -> bool(mute.isPresent());
            case "mute_reason" -> mute.map(Punishment::reason).orElse("");
            case "mute_duration" -> mute.map(punishment -> DurationParser.format(punishment.duration())).orElse("");
            case "mute_expires" -> mute.map(punishment -> expiry(punishment)).orElse("");
            case "mute_id" -> mute.map(punishment -> punishment.id().toString()).orElse("");
            default -> null;
        };
    }

    /** Invalidate cached history summaries (called when punishments change). */
    public void clearHistory() {
        historyCache.clear();
    }

    private HistorySummary history(AegisCore core, UUID uuid) {
        return historyCache.get(uuid, key -> {
            List<Punishment> entries = core.storage().history(TargetType.PLAYER, key.toString());
            return new HistorySummary(entries.size(),
                    entries.isEmpty() ? "none" : entries.get(0).type().id());
        });
    }

    private static String bool(boolean value) {
        return value ? "true" : "false";
    }

    private static String expiry(Punishment punishment) {
        return punishment.expiresAt() == null
                ? "permanent" : TimeUtil.format(punishment.expiresAt());
    }
}
