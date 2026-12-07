package dev.aegisbans.bukkit.menu;

import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.bukkit.AegisBansBukkit;
import dev.aegisbans.core.DurationParser;
import dev.aegisbans.core.TimeUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Paginated in-game browser for active punishments. */
public final class GuiMenu implements InventoryHolder {

    public static final int PAGE_SIZE = 45;

    public enum View {
        BANS("bans", PunishmentType.BAN, Material.RED_DYE),
        MUTES("mutes", PunishmentType.MUTE, Material.ORANGE_DYE),
        WARNS("warns", PunishmentType.WARN, Material.YELLOW_DYE);

        private final String id;
        private final PunishmentType type;
        private final Material material;

        View(String id, PunishmentType type, Material material) {
            this.id = id;
            this.type = type;
            this.material = material;
        }

        public PunishmentType type() {
            return type;
        }

        public static View of(String input) {
            for (View view : values()) {
                if (view.id.equalsIgnoreCase(input) || view.name().equalsIgnoreCase(input)) {
                    return view;
                }
            }
            return BANS;
        }

        public View next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public enum Kind {
        REVOKE, PREVIOUS, NEXT, SWITCH, CLOSE
    }

    public record Action(Kind kind, UUID punishmentId, int page, View view) {
    }

    private final AegisBansBukkit plugin;
    private final View view;
    private final int page;
    private final Inventory inventory;
    private final Map<Integer, Action> actions = new HashMap<>();

    public GuiMenu(AegisBansBukkit plugin, View view, int page) {
        this.plugin = plugin;
        this.view = view;
        this.page = Math.max(0, page);
        this.inventory = Bukkit.createInventory(this, 54,
                Component.text("AegisBans - " + view.id + " (page " + (this.page + 1) + ")",
                        NamedTextColor.GOLD));
    }

    private void populate(List<Punishment> rows) {
        Instant now = Instant.now();
        int slot = 0;
        for (Punishment punishment : rows) {
            if (slot >= PAGE_SIZE) {
                break;
            }
            if (punishment.isExpired(now)) {
                continue;
            }
            inventory.setItem(slot, item(view.material,
                    Component.text(targetDisplay(punishment), NamedTextColor.AQUA),
                    List.of(
                            Component.text(punishment.reason(), NamedTextColor.GRAY),
                            Component.text("Remaining: " + dev.aegisbans.core.TimeUtil.formatRemaining(
                                            punishment.expiresAt(), Instant.now()),
                                    NamedTextColor.YELLOW),
                            Component.text("By: " + punishment.operatorName(), NamedTextColor.DARK_GRAY),
                            Component.text(TimeUtil.format(punishment.issuedAt()), NamedTextColor.DARK_GRAY),
                            Component.text("Left-click to revoke", NamedTextColor.RED))));
            actions.put(slot, new Action(Kind.REVOKE, punishment.id(), page, view));
            slot++;
        }

        inventory.setItem(49, item(Material.BOOK, Component.text("Switch view: " + view.next().id,
                NamedTextColor.YELLOW), List.of()));
        actions.put(49, new Action(Kind.SWITCH, null, page, view.next()));

        inventory.setItem(45, item(Material.ARROW, Component.text("Previous page",
                NamedTextColor.GREEN), List.of()));
        actions.put(45, new Action(Kind.PREVIOUS, null, Math.max(0, page - 1), view));

        inventory.setItem(53, item(Material.ARROW, Component.text("Next page",
                NamedTextColor.GREEN), List.of()));
        actions.put(53, new Action(Kind.NEXT, null, page + 1, view));

        inventory.setItem(46, item(Material.BARRIER, Component.text("Close", NamedTextColor.RED), List.of()));
        actions.put(46, new Action(Kind.CLOSE, null, page, view));
    }

    private static ItemStack item(Material material, Component name, List<Component> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(name);
            if (!lore.isEmpty()) {
                meta.lore(lore);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public Action actionAt(int slot) {
        return actions.get(slot);
    }

    public View view() {
        return view;
    }

    public int page() {
        return page;
    }

    /** Queries async, then fills and opens on the player's own thread (required on Folia). */
    public void open(Player player) {
        plugin.tasks().runAsync(() -> {
            List<Punishment> rows;
            try {
                rows = plugin.core().storage()
                        .activeByType(view.type, PAGE_SIZE, page * PAGE_SIZE);
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("Could not load punishments for GUI: " + exception.getMessage());
                return;
            }
            plugin.tasks().runFor(player, () -> {
                if (player.isOnline()) {
                    populate(rows);
                    player.openInventory(inventory);
                }
            });
        });
    }

    private String targetDisplay(Punishment punishment) {
        if (punishment.targetType() == dev.aegisbans.api.TargetType.IP) {
            return punishment.target();
        }
        try {
            UUID uuid = UUID.fromString(punishment.target());
            return plugin.core().identities().byUuid(uuid)
                    .map(identity -> identity.name() == null ? punishment.target() : identity.name())
                    .orElse(punishment.target());
        } catch (IllegalArgumentException ignored) {
            return punishment.target();
        }
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
