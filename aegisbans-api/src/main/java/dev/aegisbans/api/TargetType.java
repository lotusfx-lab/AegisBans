package dev.aegisbans.api;

/** Identifies what a punishment is attached to. */
public enum TargetType {
    PLAYER,
    IP;

    public String dbValue() {
        return name();
    }

    public static TargetType fromDb(String value) {
        if (value == null) {
            throw new IllegalStateException("Unknown persisted target type: null");
        }
        if (value.equalsIgnoreCase("IP")) {
            return IP;
        }
        if (value.equalsIgnoreCase("PLAYER")) {
            return PLAYER;
        }
        throw new IllegalStateException("Unknown persisted target type: " + value);
    }
}
