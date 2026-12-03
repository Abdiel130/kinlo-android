# Changelog

Todos los cambios notables en este proyecto serán documentados en este archivo.

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/),
y este proyecto se adhiere a [Semantic Versioning](https://semver.org/lang/es/).

## [Unreleased]

## [0.0.2] - 2026-12-02

Kinlo para Android ahora llega a muchos más celulares: la versión mínima baja
de Android 14 a Android 12, sin perder los colores que se adaptan a tu fondo
de pantalla. Además, el README indica qué celulares y qué PCs son
compatibles, y la guía para contribuir aclara qué pasa con las versiones 0.x.

### Added
- **Requisitos a la vista**: el README indica que la app necesita Android 12
  o superior y que Kinlo escritorio corre en Windows 10 u 11, Ubuntu 22.04+
  y Debian 12+.
- **Versiones 0.x documentadas**: la guía para contribuir aclara que las
  versiones 0.x se prueban y compilan, pero no se firman ni se publican
  hasta la 1.0.

### Changed
- **Compatible desde Android 12**: la app se puede instalar en celulares con
  Android 12 o superior, no solo en Android 14 o superior. Android 12 es la
  base porque trae los permisos de Bluetooth que Kinlo usará para avisar que
  estás cerca y los colores de Material You del tema.

## [0.0.1] - 2026-12-02

Primera versión de Kinlo para Android: la base de la app que será el puente
seguro, solo por red local, entre tu celular y tus PCs. Por ahora es una
pantalla que espera a una PC emparejada; ahí vivirán la conexión con
Spotify, el servidor cifrado y el aviso por Bluetooth de que estás cerca. Es
software libre bajo la GPL v3 y está listo para recibir aportes.

### Added
- **App de Kinlo**: pantalla inicial con el tema de Kinlo que indica que
  está esperando una PC emparejada en tu red.
- **Guías de comunidad**: guía para contribuir, acuerdo de contribución
  (CLA), código de conducta y política de seguridad con reportes privados por
  GitHub.
- **Pruebas automáticas**: cada cambio se compila y pasa por pruebas y lint.
- **Releases desde la 1.0**: al etiquetar una versión se prueba y se compila
  el APK; las versiones 0.x no se firman ni se publican, y a partir de la 1.0
  se publica solo el APK firmado con sus sumas de verificación y estas notas.

