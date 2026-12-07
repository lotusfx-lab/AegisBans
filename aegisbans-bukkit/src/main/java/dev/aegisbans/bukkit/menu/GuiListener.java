package dev.aegisbans.bukkit.menu;

import dev.aegisbans.api.Punishment;
import dev.aegisbans.bukkit.AegisBansBukkit;
import dev.aegisbans.bukkit.BukkitActor;
import dev.aegisbans.core.CommandResult;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

import java.util.List;

public final class GuiListener implements Listener {

    private final AegisBansBukkit plugin;

    public GuiListener(AegisBansBukkit plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof GuiMenu menu)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        GuiMenu.Action action = menu.actionAt(event.getRawSlot());
        if (action == null) {
            return;
        }
        switch (action.kind()) {
            case CLOSE -> player.closeInventory();
            case PREVIOUS, NEXT -> new GuiMenu(plugin, action.view(), action.page()).open(player);
            case SWITCH -> new GuiMenu(plugin, action.view(), 0).open(player);
            case REVOKE -> {
                if (event.getClick() != ClickType.LEFT) {
                    return; // advertised action is left-click revoke; events stay cancelled
                }
                revoke(player, menu, action);
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof GuiMenu) {
            event.setCancelled(true);
        }
    }

    private void revoke(Player player, GuiMenu menu, GuiMenu.Action action) {
        BukkitActor actor = new BukkitActor(player,
                plugin.core().placeholderResolver(), plugin.core().language(), plugin.tasks());
        String locale = actor.locale();

        boolean admin = player.hasPermission("aegisbans.admin");
        if (!(admin || player.hasPermission("aegisbans.gui.revoke"))) {
            actor.sendMessage(plugin.core().messages().getLocalized(locale, "error.no-permission"));
            return;
        }

        Punishment revoked = findActive(menu.view(), action.punishmentId());
        boolean removed = plugin.core().service().undo(action.punishmentId());
        String type = revoked == null ? menu.view().type().id() : revoked.type().id();
        String target = revoked == null ? String.valueOf(action.punishmentId()) : revoked.target();

        CommandResult result = removed
                ? CommandResult.ok(plugin.core().messages().fmtLocalized(locale, "undo.success",
                        "count", 1, "type", type, "target", target))
                : CommandResult.error(plugin.core().messages().fmtLocalized(locale, "error.not-found",
                        "type", type, "target", target));
        actor.sendMessage(result.message());

        int reopenPage = menu.page();
        if (reopenPage > 0) {
            List<Punishment> current = plugin.core().storage()
                    .activeByType(menu.view().type(), GuiMenu.PAGE_SIZE, reopenPage * GuiMenu.PAGE_SIZE);
            if (current.isEmpty()) {
                reopenPage = reopenPage - 1; // page shifted; clamp to the new last page
            }
        }
        new GuiMenu(plugin, menu.view(), reopenPage).open(player);
    }

    private Punishment findActive(GuiMenu.View view, java.util.UUID id) {
        if (id == null) {
            return null;
        }
        List<Punishment> active = plugin.core().storage()
                .activeByType(view.type(), GuiMenu.PAGE_SIZE * 100, 0);
        for (Punishment punishment : active) {
            if (punishment.id().equals(id)) {
                return punishment;
            }
        }
        return null;
    }
}
