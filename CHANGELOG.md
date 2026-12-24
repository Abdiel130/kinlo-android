# Changelog

Todos los cambios notables en este proyecto serán documentados en este archivo.

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/),
y este proyecto se adhiere a [Semantic Versioning](https://semver.org/lang/es/).

## [Unreleased]

Las fotos y stickers que te llegan en notificaciones de chat ya no se
quedan en el celular: ahora la PC también los puede ver. El celular los
guarda en memoria solo mientras la notificación sigue activa y los manda
únicamente cuando la PC los pide, primero en miniatura y en grande solo
si los abres, así que no gasta batería ni red de más.

### Added
- **Fotos y stickers en tus notificaciones**: las imágenes y stickers de
  los mensajes de chat, y la foto grande que traen algunas notificaciones,
  ahora llegan a la PC. Los mensajes que solo traen una foto o un sticker,
  sin texto, también se muestran en lugar de perderse.
- **Imágenes bajo demanda y livianas**: la PC recibe solo una referencia
  y pide la imagen cuando la va a mostrar, en miniatura para el aviso o en
  alta calidad al ampliarla. Los stickers conservan su transparencia.
- **Memoria que se limpia sola**: el celular guarda las imágenes en un
  espacio pequeño de memoria, las suelta en cuanto la notificación
  desaparece y lo vacía por completo cuando no hay PCs conectadas. Nada se
  escribe en el almacenamiento del teléfono.

## [0.4.0] - 2026-12-23

El celular ahora respalda el reproductor completo de la PC sin gastar
batería de más: envía portadas grandes, la cola de reproducción, las apps
activas, la salida de audio y las acciones propias de cada reproductor, y
busca letras sincronizadas solo cuando abres el panel de letra en la PC.

### Added
- **Letras bajo demanda con caché local**: al abrir el modo letra en la PC,
  el celular busca la letra sincronizada o simple en LRCLIB para la canción
  actual y la guarda en una caché pequeña en el teléfono para no repetir
  peticiones. Con el panel cerrado no busca ni descarga nada.
- **Portadas en grande bajo pedido**: cuando abres el reproductor completo
  en la PC, el celular entrega la portada en mayor resolución solo en ese
  momento, sin subir el tráfico mientras usas el reproductor flotante.
- **Controles y contexto completo de medios**: la PC ahora puede cambiar
  aleatorio, repetir y velocidad de reproducción, ejecutar acciones propias
  de cada app con su ícono, ver y saltar en la cola de reproducción, elegir
  entre varias apps de audio activas, ver dónde suena el audio y abrir la
  app de música directo en el celular.

## [0.3.0] - 2026-12-13

Ahora tus PCs se conectan solas en cualquier Wi-Fi donde estén junto con
tu celular, sin tener que agregar cada red, y si hay una donde no quieres
que una PC se conecte, la bloqueas con un toque. Además, la música que
suena en tu celular, de cualquier app, se ve y se controla desde la PC,
sin gastar más batería: el celular solo avisa cuando algo cambia.

### Added
- **Tu música en la PC**: lo que suena en el celular (Spotify, YouTube
  Music, un podcast…) aparece en tus PCs con título, artista, portada y
  tiempo, y desde ellas puedes pausar, saltar, moverte en la canción y
  cambiar el volumen del celular. Lo que hagas en el celular también se ve
  allá al momento.
- **Música que no gasta de más**: el celular solo escucha la música
  mientras hay alguna PC conectada, no la consulta a cada rato y avisa
  únicamente cuando cambia algo de verdad. La portada viaja una sola vez
  por canción y el tiempo lo avanza la PC por su cuenta.

### Changed
- **Un solo permiso para notificaciones y música**: el acceso a
  notificaciones que ya pedía Kinlo ahora también sirve para la música, y
  su explicación en la pantalla principal lo dice. No hay permisos nuevos.
- **Redes bloqueadas en vez de redes permitidas**: cada PC se conecta sola
  en cualquier Wi-Fi que compartas con ella, salvo las redes que bloquees.
  «Bloquear» la red actual cierra en ese momento la sesión abierta ahí, y
  desbloquearla la deja conectarse de nuevo. Las redes que tenías
  permitidas se ignoran, así que una PC que antes solo se conectaba en
  ciertas redes ahora se conecta en todas hasta que bloquees alguna.
- **Bloqueos que no fallan en silencio**: si Android no deja leer el nombre
  del Wi-Fi, una PC sin redes bloqueadas se conecta igual. Una PC con redes
  bloqueadas no se conecta sola, porque no se sabría si es una de ellas, y
  la pantalla explica por qué.

### Removed
- **Fijar el punto de acceso**: servía para limitar una red permitida a un
  solo punto de acceso. Con redes bloqueadas ya no tiene sentido: bloquear
  una red la bloquea en todos sus puntos de acceso.

## [0.2.0] - 2026-12-06

Kinlo ya comparte tus notificaciones con tus PCs al instante y solo
mientras alguna está conectada. Desde la PC puedes responder tus chats y
escribirle a cualquiera de tus contactos por SMS, WhatsApp, Telegram o
Signal. Los permisos nuevos se piden desde la pantalla principal, cada uno
con una explicación de para qué sirve.

### Added
- **Tus notificaciones en tus PCs**: el celular comparte las que se pueden
  descartar, con la foto de quien escribe y el ícono de cada app, y avisa a
  la PC solo de lo que sonó o vibró. Lo que descartas en la PC se descarta
  en el celular, y sin una PC conectada no se comparte nada.
- **Responder chats desde la PC**: la respuesta sale por la propia app de
  mensajería, como si la hubieras escrito en la notificación.
- **Mensajes nuevos desde la PC**: la PC puede buscar en tus contactos y
  escribirles. El SMS sale directo desde tu número. Por WhatsApp, Telegram o
  Signal sale solo si ya hay un chat reciente con esa persona; si no, el
  chat queda abierto con el mensaje listo y un aviso te lleva a él con un
  toque, porque Android pide ese toque para mandar por otra app.
- **Permisos explicados**: «Notificaciones en tu PC», «Contactos» y «Enviar
  SMS» aparecen en la pantalla principal con para qué sirven. Si Android
  bloquea el acceso a notificaciones por «ajuste restringido», un segundo
  botón lleva directo a la info de Kinlo para permitirlo.

## [0.1.1] - 2026-12-06

Publicar una versión de la app vuelve a compilar, probar y revisar con lint
justo después de subir el número, igual que CI. Así una versión nueva no
sale con fallas que solo se descubrirían en GitHub.

### Changed
- **Versiones revisadas antes de publicarse**: al subir la versión se
  compila la app, se corren sus pruebas y se pasa lint, lo mismo que CI. Si
  algo falla, avisa que no se haga commit ni tag y sugiere deshacer la
  versión.

## [0.1.0] - 2026-12-02

Kinlo ya vincula tu celular con tus PCs de verdad. Apuntas la cámara al
código que muestra la PC y quedan unidos, sin cuentas, sin contraseñas y sin
salir de tu red. La app estrena la identidad visual «Latido», que también
usa escritorio. Una pantalla nueva muestra tus PCs y cómo está cada una. El
enlace sigue vivo en segundo plano y vuelve solo después de reiniciar. Y una
pantalla «Acerca de» cuenta qué es Kinlo y da crédito a todo lo que usa.

### Added
- **Vincular con un código**: la cámara lee el código de la PC y los dos
  equipos se presentan y se verifican de forma cifrada. Si el código no es
  de Kinlo, si la PC no aparece o si la verificación falla, la app te dice
  qué pasó y sigue buscando. El visor conserva su tamaño en cualquier
  pantalla y sus indicaciones nunca tapan las esquinas del código.
- **Tus PCs en una pantalla**: ves cuáles están conectadas, cuáles esperan y
  cuáles están en otra red, y puedes agregar más PCs cuando quieras. Los
  datos de abajo se acomodan en varias líneas si no caben, sin deformarse.
- **Ajustes por cada PC**: decides si cada PC se reconecta sola, en qué
  redes Wi-Fi puede hacerlo y si solo vale un punto de acceso fijo. También
  puedes olvidar una PC, con una confirmación para no hacerlo por error.
- **Enlace siempre listo**: un aviso en la barra muestra con qué PCs estás
  conectado. El enlace se mantiene con la app cerrada y vuelve a escuchar
  solo al encender el celular o al actualizar la app.
- **Presencia por Bluetooth**: si la activas, la PC sabe que estás cerca y
  se puede bloquear cuando te alejas. Es opcional y nunca sirve para ubicar
  nada.
- **Permisos explicados**: la app enumera lo que falta para el enlace
  completo, explica para qué sirve cada permiso y te lleva directo a
  concederlo o a encender lo que esté apagado.
- **Pantalla «Acerca de»**: se abre desde el botón junto a la Isla con la
  misma expansión que el resto de la app, y el botón Atrás la cierra. Cuenta
  qué es Kinlo y sus principios, y trae tres pestañas:
  - **Celular**: el equipo, la versión de Android, la de Kinlo, el
    protocolo, tus PCs, tu Wi-Fi y la huella con la que te reconocen tus
    PCs, con un botón para copiar los datos al reportar un problema.
  - **Créditos**: Kotlin, Compose, CameraX, ZXing, kotlinx y las fuentes,
    con lo que aporta cada uno.
  - **Licencias**: un buscador con la licencia y el texto completo de cada
    biblioteca y fuente que viaja dentro de la app.
- **Avisos legales completos**: el copyright, que Kinlo se ofrece sin
  garantía, el texto íntegro de la GPL v3 y el enlace al código fuente están
  siempre a la mano, como pide la licencia.

### Changed
- **Identidad visual «Latido»**: colores, tipografías, íconos y animaciones
  propios en claro y oscuro, con una Isla arriba que muestra el estado del
  enlace en todo momento. El ícono de la app también se renovó y ya se
  adapta a los íconos temáticos de Android.
- **Sin destello al abrir**: la app abre directo con su color de fondo, sin
  mostrar antes un color ajeno.
- **Spotify como control remoto**: el plan de la música queda acotado a lo
  que hace Spotify en el auto: reproducir, elegir playlist, la cola, la
  búsqueda y «me gusta». Crear y editar playlists se queda en la app de
  Spotify.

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

