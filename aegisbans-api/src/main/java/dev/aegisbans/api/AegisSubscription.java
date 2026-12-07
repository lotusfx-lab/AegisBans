package dev.aegisbans.api;

/** Handle for an event listener. Close it to stop receiving events. */
public interface AegisSubscription extends AutoCloseable {

    void unsubscribe();

    @Override
    default void close() {
        unsubscribe();
    }
}
