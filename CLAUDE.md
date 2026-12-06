# Estándares de código — Kinlo (Android)

Reglas obligatorias para cualquier persona o agente que escriba código en este repositorio. El
contexto del producto está en [README.md](README.md). Toda pantalla sigue la identidad visual
«Latido», documentada en `docs/design.md` de `kinlo-desktop` y compartida con escritorio.

Principio rector: **antes de crear algo, busca lo que ya existe.** Añadir un color, un componente o
una utilidad paralela a uno que ya existe es un error de revisión, no una preferencia de estilo.

---

## 1. Reglas que no se negocian

1. **Cero cadenas de texto en el código.** Todo texto visible va en `res/values/strings.xml` y se
   lee con `stringResource(R.string.x)`.
2. **Cero colores literales en composables.** El color sale de `Kinlo.colors` (tokens de la
   identidad en `ui/theme/`). Si falta uno, se añade al tema en claro y oscuro, y también al tema
   de escritorio y a la guía de identidad.
3. **Cero `dp` sueltos para espaciado.** Se usan los tokens de espaciado, radio, tamaño y movimiento
   del tema (`KinloSpacing`, `KinloRadius`, `KinloSize`, `KinloMotion`).
4. **Cero emoji en la interfaz.** Iconografía vectorial en `res/drawable/ic_<nombre>.xml`.
5. **La UI nunca toca persistencia ni red directamente.** Pasa por un repositorio, siempre a través
   de su interfaz de dominio.
6. **Nada de `if/else` anidados.** Se usa `when`, retorno temprano o extracción de función.

---

## 2. Arquitectura y SOLID

`ui → domain ← data`. `domain` no importa nada de Android.

- **Responsabilidad única.** Un repositorio por dominio. Un caso de uso hace una cosa. Una pantalla
  pinta y delega.
- **Abierto/cerrado.** Se extiende con componentes y tipos nuevos, no reescribiendo la lógica base.
- **Sustitución de Liskov.** Las implementaciones respetan el contrato de su interfaz.
- **Segregación de interfaces.** Interfaces pequeñas por dominio, nunca un `Repository` general.
- **Inversión de dependencias.** ViewModels y casos de uso reciben **interfaces** por constructor.
  Un único contenedor de dependencias conoce las implementaciones concretas.

### Reglas de estado

- El estado de pantalla es un `data class` inmutable expuesto como `StateFlow`.
- Se recoge con `collectAsStateWithLifecycle()`, nunca con `collectAsState()`.
- `stateIn(..., SharingStarted.WhileSubscribed(5_000), valorInicial)`.
- Nada de `LiveData`, nada de `mutableStateOf` público en el ViewModel.
- Composables sin estado: reciben datos y lambdas.

---

## 3. Tiempo e identificadores

- **Nunca** `Instant.now()` ni `LocalDate.now()` en producción: se inyecta un reloj.
- **Nunca** `UUID.randomUUID()` directo: se inyecta un generador de identificadores.

---

## 4. Estilo de Kotlin

- Máximo 100 caracteres por línea.
- Constantes con nombre en lugar de números mágicos.
- Funciones cortas, con un solo nivel de abstracción y bien tipadas.
- `sealed interface` para estados cerrados; `enum class` para catálogos.
- Nada de `!!`. Nada de `runCatching` que se traga el error sin registrarlo.
- Los comentarios explican **por qué**, no **qué**. Se conservan los comentarios existentes.
- Comentarios y documentación en español, sin tildes en identificadores.
- Cabecera SPDX en cada `.kt`/`.kts`: `// SPDX-License-Identifier: GPL-3.0-only` +
  `// Copyright (C) 2026 Abdiel Chávez`. El proyecto es GPL-3.0-only con [CLA](CLA.md).
- Dependencias nuevas solo a través de `gradle/libs.versions.toml`.

---

## 5. Pruebas

- El dominio se prueba sin Android.
- Los tests viven en `app/src/test/` y se ejecutan con `./gradlew :app:testDebugUnitTest`.

---

## 6. Antes de dar algo por terminado

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Es lo mismo que corre CI en cada PR: si aquí pasa, en el PR también. Debe pasar sin
advertencias nuevas del compilador. `./up-version.sh` cambia `versionName` y `versionCode`, y al
terminar vuelve a correr estas revisiones: no se hace commit ni tag si fallan.

---

## 7. Registro de cambios

Todo cambio que alguien pueda **notar usando la app** se anota en [CHANGELOG.md](CHANGELOG.md),
bajo `## [Unreleased]`, antes de darlo por terminado. Se escribe qué cambió para quien usa la app,
nunca qué ficheros o clases se tocaron: eso es el mensaje del commit.

Al publicar una versión se ejecuta `./up-version.sh`: `## [Unreleased]` pasa a
`## [x.y.z] - AAAA-MM-DD` y `versionName`, `versionCode` y el README se mueven con ella. Nunca se
editan a mano por separado.
