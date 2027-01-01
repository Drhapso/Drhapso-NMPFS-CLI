<div align="center">
  <img src="docs/images/banner.jpg" alt="NMPFS: Drhapso Download Center, tu centro de descargas de música y video" width="100%" />

  <h1>NMPFS · Drhapso Download Center</h1>
  <p><strong>Descarga tu música, álbumes, playlists y videos en un solo lugar: gratis, guiado paso a paso y sin suscripciones.</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Windows_y_Linux-Compatible-0f1115?style=flat-square" alt="Windows y Linux" />
    <img src="https://img.shields.io/badge/Gratis-Sin_suscripciones-f59e0b?style=flat-square" alt="Gratis" />
    <img src="https://img.shields.io/badge/Audio_y_Video-M%C3%BAltiples_formatos-22c55e?style=flat-square" alt="Audio y Video" />
    <img src="https://img.shields.io/badge/Car%C3%A1tulas-Autom%C3%A1ticas-22d3ee?style=flat-square" alt="Carátulas automáticas" />
  </p>

  <p>
    <a href="#para-qué-sirve">Para qué sirve</a> ·
    <a href="#cómo-se-ve">Cómo se ve</a> ·
    <a href="#cómo-funciona">Cómo funciona</a> ·
    <a href="#menú-principal">Menú principal</a> ·
    <a href="#cómo-empezar">Cómo empezar</a> ·
    <a href="#preguntas-frecuentes">Preguntas frecuentes</a>
  </p>
</div>

---

## Para qué sirve

**NMPFS** (*No More Paid For Streaming*) te ayuda a guardar tus canciones favoritas, discos completos, listas de reproducción y videos directamente en tu computadora.

Todo funciona desde un **menú guiado muy fácil de seguir**: eliges un número, pegas un enlace o escribes un nombre, revisas la lista previa y confirmas. Tus archivos quedan guardados con su **título, artista, álbum y portada**.

---

## Cómo se ve

<div align="center">
  <img src="docs/images/preview.jpg" alt="Vista de referencia del menú guiado de NMPFS con opciones numeradas y cola de descargas con portadas" width="92%" />
  <p><em>Vista de referencia: menú principal limpio con opciones numeradas y barra de progreso en vivo mientras se guardan tus archivos.</em></p>
</div>

---

## Cómo funciona

```mermaid
flowchart LR
    A["1. Pega un enlace o busca"] --> B["2. Revisa la lista previa"]
    B --> C["3. Guarda todo ordenado"]
```

1. **Elige qué quieres bajar:** una canción, un álbum, una playlist, la discografía de un artista o un video.
2. **Confirma antes de descargar:** NMPFS te muestra cuántas pistas encontró y cuánto dura cada una.
3. **Disfruta tu biblioteca:** guarda todo con la calidad que elijas y lo acomoda por artista y álbum si tú quieres.

---

## Menú principal

Cada vez que abres NMPFS verás estas opciones claras (y en cualquier momento puedes escribir **`0`** para volver atrás):

| Opción | Qué hace |
| :---: | :--- |
| **1. Descargar enlace o texto** | Pega un enlace de Spotify, YouTube, SoundCloud, TikTok, Bandcamp y muchos sitios más, o simplemente escribe el nombre de la canción y el artista. |
| **2. Buscador interno** | Encuentra canciones, artistas o géneros sin tener que abrir el navegador. |
| **3. Discografía completa** | Busca a un artista por su nombre y reúne sus álbumes, EPs y sencillos. |
| **4. Descarga por lotes** | Dale un archivo `.txt` con varias canciones o enlaces (uno por línea) y los descargará todos seguidos. |
| **5. Modo, formato y calidad** | Elige si prefieres solo **Audio** (MP3, FLAC, M4A, WAV, etc.), solo **Video** (MP4, MKV, etc.) o **Ambos**, además de la calidad. |
| **6. Carpeta y etiquetas** | Escoge dónde se guardan tus descargas, si quieres incluir portada y etiquetas, y cuántas bajar al mismo tiempo. |
| **7. Organizar biblioteca** | Acomoda automáticamente tus canciones actuales y futuras en carpetas de **Artista / Álbum**. |
| **8. Conectar Spotify** | Opcional: vincula tu cuenta gratuita de Spotify si quieres descargar listas con **más de 100 canciones**. |
| **9. Plataformas y diagnóstico** | Revisa qué sitios son compatibles y comprueba en segundos que todo está listo en tu equipo. |
| **0. Salir** | Cierra el programa dejando la pantalla limpia. |

---

## Cómo empezar

### En Windows
1. Abre la carpeta del proyecto.
2. Haz **doble clic en `NMPFS.bat`**.
3. Acepta el permiso que muestra Windows para abrirlo.
4. ¡Listo! Verás el menú principal con tu configuración actual.

### En Linux
Compatible con las distribuciones más populares (Ubuntu, Linux Mint, Debian, Fedora, Arch, SteamOS y más).
1. Abre una terminal dentro de la carpeta del proyecto y ejecuta el instalador una sola vez:
   ```bash
   ./install-linux.sh
   ```
2. Cuando quieras usar la app, simplemente ejecuta:
   ```bash
   ./nmpfs.sh
   ```

---

## Truco para listas gigantes de Spotify (+100 canciones)

> [!TIP]
> Por defecto, NMPFS funciona **sin iniciar sesión**, pero Spotify limita las listas públicas a 100 canciones si no usas una cuenta.
> Si tienes playlists grandes (de 500 o miles de canciones), entra en la **Opción 8** del menú: el programa te guiará paso a paso para vincular tu cuenta gratuita y desbloquear la lista completa.

---

## Preguntas frecuentes

**¿Tengo que pagar o activar alguna licencia?**
No. NMPFS es completamente gratuito.

**¿Dónde se guardan mis canciones y videos?**
Por defecto se guardan en una carpeta llamada `NMPFS` dentro de tu carpeta de **Música**, pero puedes cambiarla fácilmente desde la **Opción 6**.

**¿Puedo conservar la portada del álbum en cada canción?**
Sí. NMPFS agrega automáticamente el título, el artista, el álbum y la imagen de portada para que tu reproductor los muestre bien.

**¿Qué hago si entré a una opción por error?**
Escribe `0` y volverás de inmediato al menú principal.

**¿Cómo sé si me falta algún complemento en mi computadora?**
Entra en la **Opción 9 (Plataformas y diagnóstico)** y el programa comprobará todo por ti.
