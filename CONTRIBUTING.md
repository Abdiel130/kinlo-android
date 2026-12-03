# Cómo contribuir a Kinlo (Android)

¡Gracias por querer ayudar! Toda aportación cuenta: reportar errores, proponer
ideas, mejorar la documentación o enviar código.

## Antes de empezar

- Para cambios grandes (una función nueva, un mensaje nuevo del protocolo) abre
  primero un issue para acordar el enfoque. El roadmap, la arquitectura y el
  protocolo viven en [`kinlo-desktop`](https://github.com/Abdiel130/kinlo-desktop).
- Para integrar un PR necesitas firmar el [CLA](CLA.md). En tu primer PR el bot
  de CLA Assistant te deja un enlace: entras con tu cuenta de GitHub y aceptas.
  Se firma una sola vez.
- Sigue el [código de conducta](CODE_OF_CONDUCT.md).
- Las fallas de seguridad **no** van en issues: sigue [SECURITY.md](SECURITY.md).

## Preparar el entorno

Requisitos: Android Studio (o su JDK 21 en `JAVA_HOME`) y SDK 37.

```sh
git clone https://github.com/<tu-usuario>/kinlo-android.git
cd kinlo-android
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

## Convenciones

- **Estándares de código**: [CLAUDE.md](CLAUDE.md) es la referencia obligatoria
  (arquitectura, estado, estilo de Kotlin, pruebas). Aplica igual a personas y
  agentes.
- **Idioma**: documentación, comentarios, textos de la app y commits en
  español. Identificadores en inglés.
- **Cabecera** en cada archivo `.kt` o `.kts` nuevo:

  ```kotlin
  // SPDX-License-Identifier: GPL-3.0-only
  // Copyright (C) 2026 Abdiel Chávez
  ```

- **Protocolo**: un mensaje nuevo se documenta primero en
  `protocol/PROTOCOL.md` de `kinlo-desktop` y después se implementa en los dos
  lados.
- **Pruebas**: todo cambio de comportamiento lleva prueba; el dominio se prueba
  sin Android.
- **Commits**: [Conventional Commits](https://www.conventionalcommits.org/es/) en
  español y con el asunto en minúsculas: `feat: …`, `fix(presencia): …`, `docs: …`.
- **Changelog**: si el usuario nota el cambio, agrega una entrada en
  `CHANGELOG.md` bajo `## [Unreleased]`. La versión la sube el mantenedor con
  `./up-version.sh`.

## Flujo de un PR

1. Haz fork y crea una rama desde `main` (`feature/<nombre>`).
2. Haz tus cambios con pruebas.
3. `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`.
4. Abre el PR llenando la plantilla.
5. CI y el CLA deben quedar en verde.

## Licencia de tus aportes

El proyecto se distribuye bajo GPL-3.0-only. Al firmar el CLA conservas el
copyright de tu aporte y otorgas al titular del proyecto una licencia que le
permite distribuirlo también bajo otras licencias.

## Publicar una versión (mantenedor)

1. `./up-version.sh` y commit.
2. Tag `vX.Y.Z` y push del tag: el workflow *Release* prueba, compila, firma el
   APK y crea el release con las notas del CHANGELOG.

Las versiones `0.x` todavía no son estables: el workflow las prueba y compila,
pero no firma ni publica nada. El release se crea a partir de la `1.0.0`.

La firma usa estos secretos del repositorio (*Settings › Secrets and variables
› Actions*); la llave nunca se sube al código:

| Secreto | Contenido |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | El keystore en base64 (`base64 -w0 kinlo.jks`) |
| `ANDROID_KEYSTORE_PASSWORD` | Contraseña del keystore |
| `ANDROID_KEY_ALIAS` | Alias de la llave |
| `ANDROID_KEY_PASSWORD` | Contraseña de la llave |
