package dev.aegisbans.core.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.core.DurationParser;
import dev.aegisbans.core.IdentityService;
import dev.aegisbans.core.Messages;
import dev.aegisbans.core.NetUtil;
import dev.aegisbans.core.PluginConfig;
import dev.aegisbans.core.TimeUtil;
import dev.aegisbans.core.storage.PunishmentStorage;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Small, dependency-free web dashboard and read-only JSON API.
 *
 * <p>Endpoints: {@code /} dashboard, {@code /theme.css}, {@code /api/status},
 * {@code /api/active?type=ban|mute|warn}, {@code /api/history?target=...}.
 * When {@code web.token} is set, requests need {@code ?token=...} or an
 * {@code Authorization: Bearer ...} header.
 */
public final class WebServer implements AutoCloseable {

    private static final String VERSION = "1.0.0";
    private static final int PAGE_SIZE = 25;

    private final HttpServer server;
    private final PunishmentStorage storage;
    private final IdentityService identities;
    private final Messages messages;
    private final String token;
    private final String theme;

    public WebServer(PluginConfig config, PunishmentStorage storage, IdentityService identities,
                     Messages messages) throws IOException {
        this.storage = storage;
        this.identities = identities;
        this.messages = messages;
        this.token = config.getString("web.token", "");
        this.theme = config.getString("web.theme", "dark");

        this.server = HttpServer.create(new InetSocketAddress(
                config.getString("web.host", "0.0.0.0"), config.getInt("web.port", 8080)), 0);
        try {
            server.createContext("/theme.css", this::theme);
            server.createContext("/api/status", this::status);
            server.createContext("/api/active", this::active);
            server.createContext("/api/history", this::history);
            server.createContext("/", this::index);
            server.setExecutor(Executors.newFixedThreadPool(2, runnable -> {
                Thread thread = new Thread(runnable, "AegisBans-web");
                thread.setDaemon(true);
                return thread;
            }));
            server.start();
        } catch (RuntimeException exception) {
            server.stop(0);
            var executor = server.getExecutor();
            if (executor instanceof java.util.concurrent.ExecutorService executorService) {
                executorService.shutdownNow();
            }
            throw exception;
        }
    }

    /** Actual bound port (useful with {@code web.port: 0} in tests). */
    public int port() {
        return server.getAddress().getPort();
    }

    public String theme() {
        return theme;
    }

    @Override
    public void close() {
        server.stop(0);
        var executor = server.getExecutor();
        if (executor instanceof java.util.concurrent.ExecutorService executorService) {
            executorService.shutdownNow();
        }
    }

    // ------------------------------------------------------------------
    // Handlers
    // ------------------------------------------------------------------

    private void theme(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            deny(exchange);
            return;
        }
        send(exchange, 200, "text/css", WebThemes.css(theme));
    }

    private void status(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            deny(exchange);
            return;
        }
        String json = "{\"plugin\":\"AegisBans\",\"version\":\"" + VERSION + "\""
                + ",\"theme\":\"" + json(theme) + "\""
                + ",\"locales\":" + messages.availableLocales().size() + "}";
        send(exchange, 200, "application/json", json);
    }

    private void active(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            deny(exchange);
            return;
        }
        Map<String, String> query = query(exchange);
        PunishmentType type = switch (query.getOrDefault("type", "ban").toLowerCase(Locale.ROOT)) {
            case "mute" -> PunishmentType.MUTE;
            case "warn" -> PunishmentType.WARN;
            default -> PunishmentType.BAN;
        };
        int page = page(query);
        List<Punishment> rows = storage.activeByType(type, PAGE_SIZE, (page - 1) * PAGE_SIZE);
        StringBuilder json = new StringBuilder("[");
        Instant now = Instant.now();
        boolean first = true;
        for (Punishment punishment : rows) {
            if (punishment.isExpired(now)) {
                continue;
            }
            if (!first) {
                json.append(',');
            }
            first = false;
            json.append(punishmentJson(punishment));
        }
        json.append(']');
        send(exchange, 200, "application/json", json.toString());
    }

    private void history(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            deny(exchange);
            return;
        }
        String target = query(exchange).get("target");
        if (target == null || target.isBlank()) {
            send(exchange, 400, "application/json", "{\"error\":\"target is required\"}");
            return;
        }
        TargetType targetType = NetUtil.isIp(target) ? TargetType.IP : TargetType.PLAYER;
        String key = target;
        if (targetType == TargetType.PLAYER) {
            key = identities.byName(target).map(identity -> identity.targetKey()).orElse(target);
        }
        List<Punishment> rows = storage.history(targetType, key);
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append(punishmentJson(rows.get(i)));
        }
        json.append(']');
        send(exchange, 200, "application/json", json.toString());
    }

    private void index(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            deny(exchange);
            return;
        }
        send(exchange, 200, "text/html", indexHtml());
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    private String indexHtml() {
        StringBuilder html = new StringBuilder(2048);
        html.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>AegisBans</title><link rel=\"stylesheet\" href=\"/theme.css\"></head><body>")
                .append("<h1>AegisBans</h1><div class=\"sub\">v").append(VERSION)
                .append(" &middot; theme <code>").append(html(theme)).append("</code> &middot; ")
                .append(messages.availableLocales().size()).append(" languages</div>")
                .append("<div class=\"grid\">");
        section(html, "Active bans", PunishmentType.BAN);
        section(html, "Active mutes", PunishmentType.MUTE);
        section(html, "Active warnings", PunishmentType.WARN);
        html.append("</div><section style=\"margin-top:1.25rem\"><h2>Player history</h2>")
                .append("<form action=\"/api/history\" method=\"get\">")
                .append("<input name=\"target\" placeholder=\"Player name, UUID or IP\" required>")
                .append("<button type=\"submit\">Look up</button></form>")
                .append("</section><footer>Read-only dashboard. ")
                .append("Endpoints: <code>/api/status</code>, <code>/api/active</code>, <code>/api/history</code>.")
                .append("</footer></body></html>");
        return html.toString();
    }

    private void section(StringBuilder html, String title, PunishmentType type) {
        html.append("<section><h2>").append(html(title)).append("</h2>");
        List<Punishment> rows = storage.activeByType(type, 5, 0);
        Instant now = Instant.now();
        long shown = rows.stream().filter(punishment -> !punishment.isExpired(now)).count();
        if (shown == 0) {
            html.append("<p class=\"badge\">none</p>");
        } else {
            html.append("<table><tr><th>Target</th><th>Reason</th><th>Duration</th><th>By</th></tr>");
            for (Punishment punishment : rows) {
                if (punishment.isExpired(now)) {
                    continue;
                }
                html.append("<tr><td><code>").append(html(shorten(punishment.target())))
                        .append("</code></td><td>").append(html(punishment.reason()))
                        .append("</td><td>").append(html(DurationParser.format(punishment.duration())))
                        .append("</td><td>").append(html(punishment.operatorName()))
                        .append("</td></tr>");
            }
            html.append("</table>");
        }
        html.append("</section>");
    }

    private static String punishmentJson(Punishment punishment) {
        return "{\"id\":\"" + punishment.id() + "\""
                + ",\"type\":\"" + punishment.type().id() + "\""
                + ",\"targetType\":\"" + punishment.targetType().dbValue() + "\""
                + ",\"target\":\"" + json(punishment.target()) + "\""
                + ",\"reason\":\"" + json(punishment.reason()) + "\""
                + ",\"operator\":\"" + json(punishment.operatorName()) + "\""
                + ",\"issuedAt\":\"" + TimeUtil.format(punishment.issuedAt()) + "\""
                + ",\"duration\":\"" + DurationParser.format(punishment.duration()) + "\""
                + ",\"expires\":\"" + (punishment.expiresAt() == null
                        ? "permanent" : TimeUtil.format(punishment.expiresAt())) + "\""
                + ",\"active\":" + punishment.active() + "}";
    }

    // ------------------------------------------------------------------
    // HTTP helpers
    // ------------------------------------------------------------------

    private boolean authorized(HttpExchange exchange) {
        if (token == null || token.isBlank()) {
            return true;
        }
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header != null && header.equals("Bearer " + token)) {
            return true;
        }
        return token.equals(query(exchange).get("token"));
    }

    private void deny(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
        send(exchange, 401, "application/json", "{\"error\":\"unauthorized\"}");
    }

    private static void send(HttpExchange exchange, int status, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType + "; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static Map<String, String> query(HttpExchange exchange) {
        Map<String, String> result = new HashMap<>();
        String raw = exchange.getRequestURI().getQuery();
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        for (String pair : raw.split("&")) {
            int equals = pair.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            result.put(URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
        }
        return result;
    }

    private static int page(Map<String, String> query) {
        try {
            return Math.max(1, Integer.parseInt(query.getOrDefault("page", "1")));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    private static String json(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static String html(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static String shorten(String value) {
        return value != null && value.length() > 13 ? value.substring(0, 8) + "..." : value;
    }
}
