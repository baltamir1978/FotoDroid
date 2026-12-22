<p align="center"><img src="docs/icono.png" width="96" alt="Icono de FotoDroid"></p>

<h1 align="center">FotoDroid</h1>

<p align="center"><b>Galería de fotos y vídeos por carpetas, rápida y minimalista</b></p>

<p align="center"><img alt="versión: 0.13" src="https://img.shields.io/badge/versi%C3%B3n-0.13-2E7D32"> <img alt="Android: 15+" src="https://img.shields.io/badge/Android-15%2B-3DDC84?logo=android&logoColor=white"> <img alt="GrapheneOS: sin Google" src="https://img.shields.io/badge/GrapheneOS-sin%20Google-1A73E8"> <img alt="Kotlin: Compose" src="https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white"></p>

<p align="center">
  <img src="docs/capturas/foto-carpeta.webp" width="200" alt="Una carpeta">
  <img src="docs/capturas/foto-visor.webp" width="200" alt="El visor">
  <img src="docs/capturas/foto-seleccion.webp" width="200" alt="Selección múltiple con compartir, mover y eliminar">
</p>

Sin álbumes y sin edición: ver, ampliar, compartir, mover a otra carpeta y borrar, con papelera. Pensada para un Pixel con Android 17; no funciona por debajo de Android 15. Se reparte por Google Play (prueba interna) y como APK firmado.

## Descargar

El APK firmado de la última versión está en **[Releases](../../releases/latest)**: se descarga y se abre en el móvil.

## Qué hace

- **Carpetas reales** del almacenamiento, con su portada y número de archivos. Además de lo que
  indexa el sistema, recorre el almacenamiento y encuentra también las carpetas con `.nomedia` (y,
  si se activa, las que empiezan por punto), sin traerse la basura de las apps: papelera de Google
  Fotos, cachés, miniaturas, stickers, iconos ni las carpetas de apps del sistema en `Android/media`.
- **Ocultas**: carpetas aparte que sólo se ven al entrar en «Ocultas» (con huella si se quiere).
- **Ignoradas**: carpetas (y sus subcarpetas) que no aparecen en ningún sitio.
- **Orden personalizado**: mantener pulsada una carpeta y arrastrarla, distinto para las normales, las ocultas y las ignoradas.
- **Juntar carpetas**: varias carpetas se ven como una sola, con todos sus archivos seguidos por
  fecha. Juntar carpetas con un grupo que ya existe las añade a ese grupo (con su nombre). Se
  pueden separar después.
- Selección individual o múltiple de carpetas y de archivos, con las acciones en una barra flotante.
- **Mover** archivos a otra carpeta (o a una nueva en Imágenes) sin salir de la app.
- **Portada de cada carpeta a elegir**: dentro de la carpeta, mantener pulsada una foto o un vídeo → «Portada». Sin elegir, la más reciente.
- **Pellizcar** en las cuadrículas para cambiar el número de columnas; miniaturas nítidas a cualquier tamaño.
- Diseño Material 3 actual: colores del fondo de pantalla, fuentes del Pixel, título grande plegable,
  **barras de cristal** translúcidas y desenfocadas e iconos redondeados en círculos tonales.
- Visor con **zoom** (doble toque a 2,5×), deslizar hacia abajo para cerrar, imágenes enormes sin perder detalle, GIF animados, HEIF,
  AVIF, WebP, RAW que entienda el sistema…
- **Encaje del vídeo** con un botón del visor: entero (con bandas negras), llenando la pantalla (recorta lo que sobra) o con zoom libre; en los dos primeros, el doble toque alterna entre ellos. Se recuerda el último.
- Vídeo con Media3/ExoPlayer: MP4, MOV, MKV, WebM, AVI, TS, 3GP…, con FFmpeg para el audio que el
  móvil no sabe decodificar (AC3, DTS…). Una **barra mínima** abajo para saltar y recorrer el
  vídeo arrastrando mientras se reproduce.
- **Abrir desde otras apps** («Abrir con FotoDroid» desde Archivos, las descargas o un adjunto): el mismo visor, con el resto de
  la carpeta para pasar con el dedo (sólo el archivo si la app o esa carpeta van con bloqueo).
- **Bloqueo** con huella o PIN del móvil (toda la app o sólo las ocultas).
- Borrar archivos y carpetas, con **papelera**: lo borrado se guarda 30 días (Ajustes → Papelera)
  y se puede restaurar a su sitio o borrar para siempre. Se puede desactivar.

## Compatible con Jarvis

La app tiene una puerta para [Jarvis](https://github.com/baltamir1978/droid-common) (un asistente personal): desde él se puede ver qué fotos hay por carpeta o por fechas y pasarlas a tu ordenador (las carpetas ocultas quedan fuera). Es un proveedor de contenido (`JarvisDoor`, sobre `JarvisLink` de droid-common) que sólo contesta a la app del asistente, comprobando su firma; sin ella instalada no hace nada.

## Compilar

```sh
Tools/instalar-entorno.sh       # JDK 17, Android SDK y Gradle en ~/Android, sin sudo
./gradlew testDebugUnitTest lintDebug assembleRelease
```

En cada push, GitHub Actions pasa las pruebas y el lint (`.github/workflows/android.yml`).

La release se firma con una clave que no está en el repositorio (ver `CLAUDE.md`); sin ella sale
sin firmar.

Necesita el permiso de **acceso a todos los archivos** (la app lo pide al abrirla).

## Licencias

Bibliotecas: AndroidX/Media3 (Apache 2.0), Coil (Apache 2.0), telephoto (Apache 2.0),
Reorderable (Apache 2.0), Haze (Apache 2.0), decodificador FFmpeg de Jellyfin (GPL 3.0 por FFmpeg).
