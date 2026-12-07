package dev.aegisbans.core.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.core.PluginConfig;
import dev.aegisbans.api.TargetType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Pooled JDBC backend. Works with H2 (local file) and MySQL/MariaDB (shared network database). */
public final class SqlPunishmentStorage implements PunishmentStorage {

    private static final ConcurrentHashMap<Integer, String> IN_MARKS = new ConcurrentHashMap<>();

    private final String url;
    private final HikariDataSource dataSource;

    public SqlPunishmentStorage(String url, String username, String password) throws SQLException {
        this(url, username, password, null);
    }

    public SqlPunishmentStorage(String url, String username, String password, PluginConfig config) throws SQLException {
        this.url = url;
        HikariConfig hikari = new HikariConfig();
        hikari.setJdbcUrl(url);
        hikari.setUsername(username);
        hikari.setPassword(password);
        // Pin the driver so DriverManager never service-loads the other bundled
        // driver (H2 vs MySQL) into metaspace for nothing.
        String driverClassName = driverClassName(url);
        if (driverClassName != null) {
            hikari.setDriverClassName(driverClassName);
        }
        hikari.setPoolName("AegisBans-" + Integer.toHexString(url.hashCode()));
        hikari.setMaximumPoolSize(config == null ? 4 : config.getInt("storage.pool.maximum-pool-size", 4));
        hikari.setMinimumIdle(config == null ? 1 : config.getInt("storage.pool.minimum-idle", 1));
        hikari.setConnectionTimeout(config == null ? 10_000 : config.getInt("storage.pool.connection-timeout-ms", 10_000));
        hikari.setMaxLifetime(config == null ? 1_800_000 : config.getInt("storage.pool.max-lifetime-ms", 1_800_000));
        hikari.setIdleTimeout(config == null ? 60_000 : config.getInt("storage.pool.idle-timeout-ms", 60_000));
        this.dataSource = new HikariDataSource(hikari);
        try {
            initialize();
        } catch (SQLException exception) {
            dataSource.close();
            throw exception;
        }
    }

    private static String driverClassName(String url) {
        if (url.startsWith("jdbc:h2:")) {
            return "org.h2.Driver";
        }
        if (url.startsWith("jdbc:mariadb")) {
            return "org.mariadb.jdbc.Driver";
        }
        if (url.contains("mysql") || url.contains("mariadb")) {
            return "com.mysql.cj.jdbc.Driver";
        }
        return null;
    }

    private Connection connection() throws SQLException {
        return dataSource.getConnection();
    }

    private void initialize() throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS punishments (
                      id VARCHAR(36) PRIMARY KEY,
                      target_type VARCHAR(8) NOT NULL,
                      target VARCHAR(64) NOT NULL,
                      type VARCHAR(16) NOT NULL,
                      reason VARCHAR(512),
                      operator_name VARCHAR(64),
                      operator_key VARCHAR(64),
                      operator_uuid VARCHAR(36),
                      issued_at BIGINT NOT NULL,
                      duration_seconds BIGINT,
                      active BOOLEAN NOT NULL,
                      origin VARCHAR(64)
                    )""");
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS identities (
                      uuid VARCHAR(36) PRIMARY KEY,
                      name VARCHAR(64) NOT NULL,
                      name_key VARCHAR(64),
                      ip VARCHAR(64),
                      last_seen BIGINT NOT NULL
                    )""");
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS languages (
                      uuid VARCHAR(36) PRIMARY KEY,
                      language VARCHAR(16) NOT NULL
                    )""");
            // Backfill normalized columns for databases created by older versions.
            addColumnIfMissing(statement, connection, "punishments", "reason", "VARCHAR(512)");
            addColumnIfMissing(statement, connection, "punishments", "operator_name", "VARCHAR(64)");
            addColumnIfMissing(statement, connection, "punishments", "operator_key", "VARCHAR(64)");
            addColumnIfMissing(statement, connection, "punishments", "operator_uuid", "VARCHAR(36)");
            addColumnIfMissing(statement, connection, "punishments", "origin", "VARCHAR(64)");
            addColumnIfMissing(statement, connection, "identities", "name_key", "VARCHAR(64)");
            addColumnIfMissing(statement, connection, "identities", "ip", "VARCHAR(64)");
            statement.executeUpdate("UPDATE punishments SET operator_key = LOWER(operator_name) WHERE operator_key IS NULL");
            statement.executeUpdate("UPDATE identities SET name_key = LOWER(name) WHERE name_key IS NULL");

            // Index syntax differs between vendors; handle each independently.
            executeIgnoringErrors(statement, "CREATE INDEX idx_punishments_lookup ON punishments (active, type, target_type, target)");
            executeIgnoringErrors(statement, "CREATE INDEX idx_punishments_operator ON punishments (operator_key)");
            executeIgnoringErrors(statement, "CREATE INDEX idx_identities_name ON identities (name_key)");
            executeIgnoringErrors(statement, "CREATE INDEX idx_identities_ip ON identities (ip)");
        }
    }

    /** Adds a column when absent instead of swallowing every SQL error. */
    private static void addColumnIfMissing(Statement statement, Connection connection,
                                           String table, String column, String type) throws SQLException {
        if (!columnExists(connection, table, column)) {
            statement.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + type);
        }
    }

    private static boolean columnExists(Connection connection, String table, String column) {
        try {
            // Try original, UPPER (H2), lower (PostgreSQL) casing.
            if (columnExists(connection, table, column, table, column)) {
                return true;
            }
            if (columnExists(connection, table, column, table.toUpperCase(java.util.Locale.ROOT),
                    column.toUpperCase(java.util.Locale.ROOT))) {
                return true;
            }
            return columnExists(connection, table, column, table.toLowerCase(java.util.Locale.ROOT),
                    column.toLowerCase(java.util.Locale.ROOT));
        } catch (SQLException exception) {
            return false; // attempt ALTER; it will surface any real error
        }
    }

    private static boolean columnExists(Connection connection, String table, String column,
                                        String metaTable, String metaColumn) throws SQLException {
        try (java.sql.ResultSet columns = connection.getMetaData().getColumns(
                null, null, metaTable, metaColumn)) {
            return columns.next();
        }
    }

    private static void executeIgnoringErrors(Statement statement, String sql) {
        try {
            statement.executeUpdate(sql);
        } catch (SQLException ignored) {
            // Column/index already exists or the vendor rejects this syntax.
        }
    }

    @Override
    public void add(Punishment punishment) {
        String sql = """
                INSERT INTO punishments
                (id, target_type, target, type, reason, operator_name, operator_key, operator_uuid,
                 issued_at, duration_seconds, active, origin)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, punishment.id().toString());
            statement.setString(2, punishment.targetType().dbValue());
            statement.setString(3, punishment.target());
            statement.setString(4, punishment.type().id());
            statement.setString(5, punishment.reason());
            statement.setString(6, punishment.operatorName());
            statement.setString(7, punishment.operatorName().toLowerCase(java.util.Locale.ROOT));
            statement.setString(8, punishment.operatorUuid() == null ? null : punishment.operatorUuid().toString());
            statement.setLong(9, punishment.issuedAt().getEpochSecond());
            if (punishment.duration() == null) {
                statement.setNull(10, java.sql.Types.BIGINT);
            } else {
                statement.setLong(10, punishment.duration().getSeconds());
            }
            statement.setBoolean(11, punishment.active());
            statement.setString(12, punishment.origin());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not store punishment", exception);
        }
    }

    @Override
    public Optional<Punishment> findById(UUID id) {
        return query("SELECT * FROM punishments WHERE id = ? LIMIT 1",
                statement -> statement.setString(1, id.toString())).stream().findFirst();
    }

    @Override
    public boolean deactivate(UUID id) {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE punishments SET active = FALSE WHERE id = ? AND active = TRUE")) {
            statement.setString(1, id.toString());
            return statement.executeUpdate() > 0;
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not deactivate punishment", exception);
        }
    }

    @Override
    public int deactivate(PunishmentType type, TargetType targetType, String target) {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE punishments SET active = FALSE
                     WHERE type = ? AND target_type = ? AND target = ? AND active = TRUE""")) {
            statement.setString(1, type.id());
            statement.setString(2, targetType.dbValue());
            statement.setString(3, target);
            return statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not deactivate punishments", exception);
        }
    }

    @Override
    public List<Punishment> active(TargetType targetType, String target, PunishmentType type) {
        return query("""
                SELECT * FROM punishments
                WHERE target_type = ? AND target = ? AND type = ? AND active = TRUE
                    AND (duration_seconds IS NULL OR issued_at + duration_seconds > ?)
                ORDER BY issued_at DESC, id DESC""",
                statement -> {
                    statement.setString(1, targetType.dbValue());
                    statement.setString(2, target);
                    statement.setString(3, type.id());
                    statement.setLong(4, Instant.now().getEpochSecond());
                });
    }

    @Override
    public List<Punishment> activeByType(PunishmentType type, int limit, int offset) {
        return query("""
                SELECT * FROM punishments
                WHERE type = ? AND active = TRUE
                    AND (duration_seconds IS NULL OR issued_at + duration_seconds > ?)
                ORDER BY issued_at DESC, id DESC LIMIT ? OFFSET ?""",
                statement -> {
                    statement.setString(1, type.id());
                    statement.setLong(2, Instant.now().getEpochSecond());
                    statement.setInt(3, Math.max(1, limit));
                    statement.setInt(4, Math.max(0, offset));
                });
    }

    @Override
    public List<Punishment> activeByTypes(Collection<PunishmentType> types, int limit) {
        if (types.isEmpty()) {
            return List.of();
        }
        String marks = IN_MARKS.computeIfAbsent(types.size(),
                size -> String.join(",", Collections.nCopies(size, "?")));
        return query("SELECT * FROM punishments WHERE active = TRUE AND type IN ("
                        + marks + ") AND (duration_seconds IS NULL OR issued_at + duration_seconds > ?) "
                        + "ORDER BY issued_at DESC, id DESC LIMIT ?",
                statement -> {
                    int index = 1;
                    for (PunishmentType type : types) {
                        statement.setString(index++, type.id());
                    }
                    statement.setLong(index++, Instant.now().getEpochSecond());
                    statement.setInt(index, Math.max(1, limit));
                });
    }

    @Override
    public List<Punishment> history(TargetType targetType, String target) {
        return query("""
                SELECT * FROM punishments
                WHERE target_type = ? AND target = ?
                ORDER BY issued_at DESC, id DESC LIMIT 200""",
                statement -> {
                    statement.setString(1, targetType.dbValue());
                    statement.setString(2, target);
                });
    }

    @Override
    public List<Punishment> byOperatorName(String operatorName) {
        return query("""
                SELECT * FROM punishments
                WHERE operator_key = ?
                ORDER BY issued_at DESC, id DESC LIMIT 200""",
                statement -> statement.setString(1, operatorName.toLowerCase(java.util.Locale.ROOT)));
    }

    @Override
    public void recordIdentity(UUID uuid, String name, String ip) {
        boolean mysql = url.contains("mysql") || url.contains("mariadb");
        String sql = mysql
                ? "INSERT INTO identities (uuid, name, name_key, ip, last_seen) VALUES (?, ?, ?, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE name = VALUES(name), name_key = VALUES(name_key), "
                        + "ip = VALUES(ip), last_seen = VALUES(last_seen)"
                : "MERGE INTO identities (uuid, name, name_key, ip, last_seen) KEY(uuid) VALUES (?, ?, ?, ?, ?)";
        String effectiveIp = ip;
        if (effectiveIp == null) {
            effectiveIp = lastIp(uuid).orElse(null); // don't erase a known address
        }
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, uuid.toString());
            statement.setString(2, name);
            statement.setString(3, name.toLowerCase(java.util.Locale.ROOT));
            statement.setString(4, effectiveIp);
            statement.setLong(5, Instant.now().getEpochSecond());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not record identity", exception);
        }
    }

    @Override
    public Optional<PlayerIdentity> identityByName(String name) {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT uuid, name, ip FROM identities WHERE name_key = ? LIMIT 1")) {
            statement.setString(1, name.toLowerCase(java.util.Locale.ROOT));
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return Optional.of(new PlayerIdentity(result.getString("name"),
                            UUID.fromString(result.getString("uuid")), result.getString("ip")));
                }
                return Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not look up identity", exception);
        }
    }

    @Override
    public Optional<PlayerIdentity> identityByUuid(UUID uuid) {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT uuid, name, ip FROM identities WHERE uuid = ? LIMIT 1")) {
            statement.setString(1, uuid.toString());
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return Optional.of(new PlayerIdentity(result.getString("name"),
                            UUID.fromString(result.getString("uuid")), result.getString("ip")));
                }
                return Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not look up identity", exception);
        }
    }

    @Override
    public Optional<String> lastIp(UUID uuid) {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT ip FROM identities WHERE uuid = ? LIMIT 1")) {
            statement.setString(1, uuid.toString());
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.ofNullable(result.getString("ip")) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not look up IP", exception);
        }
    }

    @Override
    public List<PlayerIdentity> alts(String ip) {
        if (ip == null) {
            return List.of();
        }
        List<PlayerIdentity> result = new ArrayList<>();
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT uuid, name, ip FROM identities WHERE ip = ? ORDER BY name LIMIT 100")) {
            statement.setString(1, ip);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new PlayerIdentity(rows.getString("name"),
                            UUID.fromString(rows.getString("uuid")), rows.getString("ip")));
                }
            }
            return result;
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not look up alts", exception);
        }
    }

    @Override
    public int purgeExpired() {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE punishments SET active = FALSE
                     WHERE active = TRUE AND duration_seconds IS NOT NULL
                         AND issued_at + duration_seconds <= ?""")) {
            statement.setLong(1, Instant.now().getEpochSecond());
            return statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not purge expired punishments", exception);
        }
    }

    @Override
    public void setLanguage(UUID uuid, String language) {
        boolean mysql = url.contains("mysql") || url.contains("mariadb");
        String sql = mysql
                ? "INSERT INTO languages (uuid, language) VALUES (?, ?) "
                        + "ON DUPLICATE KEY UPDATE language = VALUES(language)"
                : "MERGE INTO languages (uuid, language) KEY(uuid) VALUES (?, ?)";
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, uuid.toString());
            statement.setString(2, language);
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not store language", exception);
        }
    }

    @Override
    public Optional<String> language(UUID uuid) {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT language FROM languages WHERE uuid = ? LIMIT 1")) {
            statement.setString(1, uuid.toString());
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.ofNullable(result.getString("language")) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not look up language", exception);
        }
    }

    private List<Punishment> query(String sql, StatementBinder binder) {
        List<Punishment> result = new ArrayList<>();
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(fromRow(rows));
                }
            }
            return result;
        } catch (SQLException exception) {
            throw new IllegalStateException("Punishment query failed", exception);
        }
    }

    private static Punishment fromRow(ResultSet rows) throws SQLException {
        long durationSeconds = rows.getLong("duration_seconds");
        Duration duration = rows.wasNull() ? null : Duration.ofSeconds(durationSeconds);
        return new Punishment(
                UUID.fromString(rows.getString("id")),
                TargetType.fromDb(rows.getString("target_type")),
                rows.getString("target"),
                PunishmentType.fromId(rows.getString("type")).orElseThrow(() ->
                        new IllegalStateException("Unknown persisted punishment type")),
                rows.getString("reason"),
                rows.getString("operator_name"),
                rows.getString("operator_uuid") == null ? null : UUID.fromString(rows.getString("operator_uuid")),
                Instant.ofEpochSecond(rows.getLong("issued_at")),
                duration,
                rows.getBoolean("active"),
                rows.getString("origin"));
    }

    @FunctionalInterface
    private interface StatementBinder {
        void bind(PreparedStatement statement) throws SQLException;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
