# PostgreSQL 18 + PostGIS 3.7 para el despliegue (compose.deploy.yaml).
#
# Por qué no `postgis/postgis:18-3.7` (la imagen de compose.yaml y de Testcontainers): solo se publica para
# amd64 y el VPS es arm64 (aarch64). Se parte de la imagen oficial `postgres:18` y se instala PostGIS desde el
# repositorio oficial PGDG que ya trae configurado. La extensión la crea la migración V1__enable_postgis.sql.
#
# La versión menor va fija: el paquete de PostGIS se compila contra una versión concreta de PostgreSQL y con otra más
# antigua (p. ej. una `postgres:18` guardada en el VPS) se instala pero no carga. Subir las dos juntas.
FROM postgres:18.7

ARG POSTGIS_VERSION=3.7.0+dfsg-1.pgdg13+2

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        "postgresql-18-postgis-3=${POSTGIS_VERSION}" \
        "postgresql-18-postgis-3-scripts=${POSTGIS_VERSION}" \
    && rm -rf /var/lib/apt/lists/*

# PostGIS debe cargar de verdad: si no, la imagen no se construye y el despliegue se detiene sin tocar la base.
RUN gosu postgres initdb -D /tmp/comprobacion >/dev/null \
    && printf 'create extension postgis;\nselect postgis_lib_version(), st_length(st_makeline(st_makepoint(0, 0), st_makepoint(3, 4)));\n' \
        | gosu postgres postgres --single -c exit_on_error=on -D /tmp/comprobacion postgres \
    && rm -rf /tmp/comprobacion
