# Changelog

Todos los cambios notables en este proyecto serán documentados en este archivo.

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/),
y este proyecto se adhiere a [Semantic Versioning](https://semver.org/lang/es/).

## [Unreleased]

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

