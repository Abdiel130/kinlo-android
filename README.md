# Kinlo — Android

App del celular de Kinlo: el puente seguro, solo por red local, entre tu
Android y tus PCs con Windows o Linux. Aquí viven la conexión con Spotify, el
servidor cifrado al que se conectan las PCs y el anuncio Bluetooth que les
demuestra que estás cerca.

Versión actual: **0.2.0**

> Estado: esqueleto inicial. El roadmap, la arquitectura y el protocolo viven en
> [`kinlo-desktop`](https://github.com/Abdiel130/kinlo-desktop).

## Qué hace (cuando esté listo)

- Controla Spotify como en el auto, con la Web API: me gusta, elegir playlist,
  cola y búsqueda; las playlists se editan en la app de Spotify. El
  token nunca sale del celular.
- Abre su servidor en cualquier Wi-Fi donde estén los dos, salvo las redes que bloquees para cada PC.
- Anuncia su presencia por BLE con un token que cambia cada 30 s.
- Reenvía notificaciones, portapapeles y archivos a las PCs emparejadas.

## Requisitos

Android 12 o superior. En la PC, Kinlo escritorio corre en Windows 10 u 11 y en
Ubuntu 22.04+ o Debian 12+.

Las versiones 0.x se prueban pero todavía no se publican: el primer APK llegará
con la 1.0.

## Desarrollo

Requisitos: Android Studio (o su JDK en `JAVA_HOME`) y SDK 37.

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

## Licencia

Copyright (C) 2026 Abdiel Chávez.

Kinlo es software libre bajo la [GNU General Public License v3.0](LICENSE)
(GPL-3.0-only): puedes usarlo, estudiarlo, modificarlo y redistribuirlo, y
cualquier versión modificada que distribuyas debe seguir siendo GPL con su código
fuente disponible. El autor conserva el copyright del proyecto; las
contribuciones se reciben bajo el [CLA](CLA.md), que permite al autor ofrecer
el proyecto también bajo otras licencias. Ver [CONTRIBUTING.md](CONTRIBUTING.md)
y, para reportar fallas de seguridad, [SECURITY.md](SECURITY.md).

El nombre "Kinlo" identifica a este proyecto; los forks deben usar un nombre
distinto para no confundirse con la versión oficial.
