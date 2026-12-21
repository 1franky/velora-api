package mx.velora.api.importing;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import mx.velora.api.activity.ActivityReprocessing;
import mx.velora.api.importing.job.ImportJobRepository;
import mx.velora.api.importing.job.ImportProperties;
import mx.velora.api.platform.storage.OriginalFileStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Entrada de la sincronización con Strava al pipeline (ADR-030): guarda el documento como original y encola un
 * trabajo de origen {@code STRAVA}. Desde ahí sigue el mismo camino que un archivo subido: validación, métricas,
 * deduplicación, registro, reintentos y reproceso.
 */
@Service
public class StravaImports {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final OriginalFileStore store;
    private final ImportJobRepository jobs;
    private final ImportProperties properties;
    private final Clock clock;
    private final ActivityReprocessing reprocessing;
    private final TransactionTemplate transaction;

    StravaImports(
            OriginalFileStore store,
            ImportJobRepository jobs,
            ImportProperties properties,
            Clock clock,
            ActivityReprocessing reprocessing,
            TransactionTemplate transaction) {
        this.reprocessing = reprocessing;
        this.transaction = transaction;
        this.store = store;
        this.jobs = jobs;
        this.properties = properties;
        this.clock = clock;
    }

    /** @return el id del trabajo de importación */
    public UUID submit(UUID userId, StravaActivityDocument document) {
        var bytes = JSON.writeValueAsBytes(document);
        OriginalFileStore.StoredFile stored;
        try {
            stored = store.store(userId, new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        var jobId = UUID.randomUUID();
        try {
            jobs.insertStrava(
                    jobId,
                    userId,
                    "strava-" + document.activity().id() + ".json",
                    stored.storageKey(),
                    stored.sha256(),
                    stored.sizeBytes(),
                    properties.maxAttempts(),
                    clock.instant());
        } catch (RuntimeException e) {
            discard(stored.storageKey());
            throw e;
        }
        return jobId;
    }

    /** Si ya hay un reproceso en cola: su original no se puede cambiar hasta que termine. */
    public boolean refreshPending(UUID userId, UUID activityId) {
        return jobs.pendingReprocess(userId, activityId).isPresent();
    }

    /**
     * Actualiza una actividad ya importada con lo que Strava entrega ahora (p. ej. distancia corregida): cambia su
     * original y encola el reproceso, que conserva título, bicicleta e historial de métricas.
     *
     * @return el trabajo, o vacío si no hay nada que hacer (mismo contenido, actividad borrada o reproceso pendiente)
     */
    public Optional<UUID> refresh(UUID userId, UUID activityId, StravaActivityDocument document) {
        var previous = reprocessing.originalOf(userId, activityId).orElse(null);
        if (previous == null || refreshPending(userId, activityId)) {
            return Optional.empty();
        }
        OriginalFileStore.StoredFile stored;
        try {
            stored = store.store(userId, new ByteArrayInputStream(JSON.writeValueAsBytes(document)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (Arrays.equals(stored.sha256(), previous.sha256())) {
            // Ya se procesó este mismo contenido: repetirlo daría lo mismo.
            discard(stored.storageKey());
            return Optional.empty();
        }
        var jobId = UUID.randomUUID();
        try {
            transaction.executeWithoutResult(status -> {
                reprocessing.replaceOriginal(
                        userId, activityId, stored.storageKey(), stored.sha256(), stored.sizeBytes());
                jobs.insertReprocess(
                        jobId,
                        userId,
                        activityId,
                        stored.storageKey(),
                        stored.sha256(),
                        stored.sizeBytes(),
                        previous.bikeId(),
                        properties.maxAttempts(),
                        clock.instant());
            });
        } catch (RuntimeException e) {
            discard(stored.storageKey());
            throw e;
        }
        discard(previous.storageKey());
        return Optional.of(jobId);
    }

    private void discard(String storageKey) {
        try {
            store.delete(storageKey);
        } catch (IOException | RuntimeException ignored) {
            // El original queda huérfano y no es accesible por la API.
        }
    }
}
