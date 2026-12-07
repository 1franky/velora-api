-- Desnivel de las grabaciones secundarias (ADR-032): el mismo cálculo derivado que el de las actividades
-- (derived-metrics/1, histéresis), sobre la altitud del archivo. NULL si el archivo no trae altitud. Las grabaciones
-- anteriores quedan en NULL: el reloj no mandaba altitud hasta WC-65.
ALTER TABLE secondary_recordings
    ADD COLUMN elevation_gain_meters numeric(10, 2) CHECK (elevation_gain_meters >= 0),
    ADD COLUMN elevation_loss_meters numeric(10, 2) CHECK (elevation_loss_meters >= 0);
