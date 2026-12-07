package dev.aegisbans.core.storage;

import dev.aegisbans.core.PluginConfig;

import java.nio.file.Path;
import java.sql.SQLException;

public final class StorageFactory {

    private StorageFactory() {
    }

    public static PunishmentStorage create(PluginConfig config, Path dataDirectory) throws SQLException {
        String backend = config.getString("storage.type", "H2").toUpperCase();
        return switch (backend) {
            case "MEMORY" -> new MemoryPunishmentStorage();
            case "MYSQL" -> new SqlPunishmentStorage(
                    String.format("jdbc:mysql://%s:%d/%s?useSSL=false&allowPublicKeyRetrieval=true"
                                    + "&serverTimezone=UTC&cachePrepStmts=true&prepStmtCacheSize=250"
                                    + "&prepStmtCacheSqlLimit=2048&useServerPrepStmts=true",
                            config.getString("storage.mysql.host", "localhost"),
                            config.getInt("storage.mysql.port", 3306),
                            config.getString("storage.mysql.database", "aegisbans")),
                    config.getString("storage.mysql.username", "aegisbans"),
                    config.getString("storage.mysql.password", ""),
                    config);
            case "MARIADB" -> new SqlPunishmentStorage(
                    String.format("jdbc:mariadb://%s:%d/%s",
                            config.getString("storage.mysql.host", "localhost"),
                            config.getInt("storage.mysql.port", 3306),
                            config.getString("storage.mysql.database", "aegisbans")),
                    config.getString("storage.mysql.username", "aegisbans"),
                    config.getString("storage.mysql.password", ""),
                    config);
            case "H2" -> {
                Path database = dataDirectory.resolve("database").toAbsolutePath();
                yield new SqlPunishmentStorage(
                        "jdbc:h2:file:" + database + ";AUTO_SERVER=TRUE;CACHE_SIZE=4096", "sa", "", config);
            }
            default -> throw new IllegalArgumentException("Unknown storage backend: " + backend);
        };
    }
}
