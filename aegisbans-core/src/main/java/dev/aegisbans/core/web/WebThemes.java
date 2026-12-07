package dev.aegisbans.core.web;

import java.util.List;
import java.util.Locale;

/** Built-in CSS themes for the web interface, selected by {@code web.theme}. */
public final class WebThemes {

    private WebThemes() {
    }

    public static List<String> names() {
        return List.of("dark", "light", "contrast");
    }

    public static String css(String theme) {
        String variables = switch (theme == null ? "dark" : theme.toLowerCase(Locale.ROOT)) {
            case "light" -> """
                    --bg: #f5f6f8; --fg: #1c1f24; --muted: #5b6472; --card: #ffffff;
                    --border: #dfe3e9; --accent: #2563eb; --danger: #dc2626; --ok: #16a34a;""";
            case "contrast" -> """
                    --bg: #000000; --fg: #ffffff; --muted: #d0d0d0; --card: #111111;
                    --border: #ffffff; --accent: #ffff00; --danger: #ff5555; --ok: #55ff55;""";
            default -> """
                    --bg: #0f1115; --fg: #e6e9ef; --muted: #9aa4b2; --card: #171a21;
                    --border: #262b36; --accent: #60a5fa; --danger: #f87171; --ok: #4ade80;""";
        };
        return ":root{" + variables + """
                }
                *{box-sizing:border-box}
                body{margin:0;padding:2rem;background:var(--bg);color:var(--fg);
                  font:15px/1.5 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
                h1{margin:0 0 .25rem;font-size:1.6rem}
                .sub{color:var(--muted);margin-bottom:2rem}
                .grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:1.25rem}
                section{background:var(--card);border:1px solid var(--border);border-radius:10px;padding:1rem 1.25rem}
                h2{margin:.25rem 0 .75rem;font-size:1.05rem;letter-spacing:.03em;text-transform:uppercase;color:var(--muted)}
                table{width:100%;border-collapse:collapse;font-size:.9rem}
                th,td{text-align:left;padding:.4rem .35rem;border-bottom:1px solid var(--border);vertical-align:top}
                th{color:var(--muted);font-weight:600}
                code{background:var(--bg);padding:.1rem .3rem;border-radius:4px}
                .badge{display:inline-block;padding:.05rem .45rem;border-radius:999px;font-size:.75rem;
                  border:1px solid var(--border);color:var(--muted)}
                .danger{color:var(--danger)} .ok{color:var(--ok)}
                form{display:flex;gap:.5rem;margin-top:.75rem}
                input{flex:1;padding:.5rem .65rem;border-radius:6px;border:1px solid var(--border);
                  background:var(--bg);color:var(--fg)}
                button{padding:.5rem .9rem;border-radius:6px;border:1px solid var(--accent);
                  background:var(--accent);color:var(--bg);font-weight:600;cursor:pointer}
                footer{margin-top:2rem;color:var(--muted);font-size:.8rem}
                """;
    }
}
