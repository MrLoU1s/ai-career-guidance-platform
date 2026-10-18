package com.careerguidance.backend.datasets;

import java.time.Duration;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.slf4j.Logger;

/**
 * The start-up import waits for the model server instead of giving up on its first refusal. After {@code docker compose
 * up -d} the backend starts before Ollama has loaded the embedding model, so the import is refused ("the model server is
 * not available") with nothing changed, and a fresh database stays empty until someone restarts the backend. Only that
 * refusal is retried; any other failure ends the attempt at once.
 */
final class StartupImportRetry {

    private StartupImportRetry() {
    }

    static DatasetReport run(Supplier<DatasetReport> attempt, int retries, Duration wait, Consumer<Duration> sleep,
            Logger log) {
        for (int made = 0;; made++) {
            try {
                return attempt.get();
            } catch (DatasetImportUnavailableException e) {
                if (made >= retries) {
                    throw e;
                }
                log.warn("Dataset import: the model server is not ready; waiting {} s before try {} of {}",
                        wait.toSeconds(), made + 2, retries + 1);
                sleep.accept(wait);
            }
        }
    }

    /** Sleeps, and ends the wait (with the interrupt kept) if the thread is interrupted, as at shutdown. */
    static void sleep(Duration wait) {
        try {
            Thread.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DatasetImportUnavailableException(e);
        }
    }
}
