package dev.aegisbans.core;

import net.kyori.adventure.text.Component;

/** The outcome of a shared command invocation. The platform sends {@link #message()}. */
public final class CommandResult {

    private final boolean success;
    private final Component message;
    private final boolean reload;

    private CommandResult(boolean success, Component message, boolean reload) {
        this.success = success;
        this.message = message;
        this.reload = reload;
    }

    public static CommandResult ok(Component message) {
        return new CommandResult(true, message, false);
    }

    public static CommandResult error(Component message) {
        return new CommandResult(false, message, false);
    }

    public static CommandResult reload(Component message) {
        return new CommandResult(true, message, true);
    }

    public boolean success() {
        return success;
    }

    public Component message() {
        return message;
    }

    public boolean reload() {
        return reload;
    }
}
