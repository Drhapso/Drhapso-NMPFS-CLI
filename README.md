# 🎵🎬 Drhapso Download Center — NMPFS
### *(No More Paid For Streaming)*

> **Tu centro de descargas de audio y video en consola: 100% libre, multiplataforma (Windows y Linux), sin suscripciones y fácil de usar.**

**NMPFS** te permite descargar canciones, videos musicales, álbumes, discografías completas, playlists gigantes y contenido de múltiples plataformas directamente desde una interfaz en consola limpia, colorida y guiada paso a paso.

---

## ✨ ¿Qué puedes hacer con NMPFS?

- **Audio, Video o Ambos:** Elige si quieres guardar solo el audio (**MP3, FLAC, M4A, OPUS, WAV, AAC, OGG**), solo el video (**MP4, MKV, WEBM, MOV, AVI** hasta 4K) o **ambos archivos** al mismo tiempo.
- **Buscador interno multiplataforma:** Escribe el nombre de una canción o artista y **NMPFS** busca en la red (YouTube, SoundCloud e iTunes) para mostrarte los resultados y descargar exactamente el que quieras.
- **Descarga de discografías completas:** Escribe solo el nombre de un artista; **NMPFS** indexa en la red su listado completo de álbumes, EPs y sencillos por año para que descargues toda su discografía o los álbumes que elijas.
- **Organización opcional por Artista y Álbum:** Puedes activar que tus descargas se guarden automáticamente ordenadas en carpetas `Artista / Álbum /` (desactivado por defecto para que tú elijas).
- **Más plataformas de audio y video:** Compatible con YouTube, YouTube Music, Spotify, SoundCloud, Bandcamp, TikTok, Instagram, Facebook, X (Twitter), Vimeo, Twitch, Mixcloud, Dailymotion y más.
- **Actualización inteligente de playlists:** Recuerda las canciones ya descargadas de tus listas; si agregas canciones nuevas, detecta y descarga **únicamente las nuevas** sin repetir toda la lista.
- **Escaneo previo anti-duplicados:** Antes de cualquier descarga masiva, revisa tu carpeta de descargas para detectar canciones que ya tienes y omitir duplicados innecesarios.
- **Log de validación y reanudación:** Guarda el progreso canción por canción; si se corta internet o cierras la consola, puedes validar y reanudar solo lo que quedó pendiente o fallido.
- **Descargas rápidas en paralelo:** Descarga varias canciones al mismo tiempo (configurable de 1 a 8 en paralelo), acelera descargas por fragmentos y reutiliza carátulas sin sacrificar nada de calidad.
- **Playlists gigantes (+100 canciones):** Conecta tu cuenta gratuita de Spotify desde el propio menú para leer listas de miles de canciones sin límites.

---

## 📁 Estructura del proyecto

```text
Drhapso-NMPFS-CLI/
├── NMPFS.bat              # Lanzador para Windows (doble clic, abre como Administrador)
├── install-linux.sh       # Instalador automático para Linux (Ubuntu, Debian, Fedora, Arch, etc.)
├── nmpfs.sh               # Lanzador principal para Linux
├── README.md              # Guía completa de uso para todo público
├── pyproject.toml         # Información básica del programa y comando "nmpfs"
├── src/
│   └── nmpfs/
│       ├── __init__.py    # Nombre y versión de la aplicación
│       ├── __main__.py    # Permite iniciar el programa como módulo
│       ├── cli.py         # Menú interactivo en consola, pantallas y barras de progreso
│       ├── config.py      # Guardado de preferencias (carpeta, formato, orden, cookies)
│       ├── history.py     # Registro de playlists para detectar canciones nuevas
│       ├── metadata.py    # Lectura de información de canciones, álbumes y playlists
│       ├── search.py      # Buscador interno en múltiples plataformas
│       ├── discography.py # Indexador de discografías completas por artista
│       ├── platforms.py   # Catálogo de plataformas compatibles y guías de uso
│       └── downloader.py  # Descarga, conversión de audio/video, carpetas y etiquetas
└── tests/
    └── test_nmpfs.py      # Pruebas automáticas para verificar que todo funcione bien
```

---

## 🚀 Cómo empezar

### 1. En Windows
1. Ve a la carpeta del proyecto.
2. Haz **doble clic en `NMPFS.bat`** y acepta el permiso de Administrador.

### 2. En Linux *(Ubuntu, Mint, Debian, Fedora, Arch, SteamOS, Rocky, openSUSE)*
1. Abre una terminal en la carpeta del proyecto y ejecuta el instalador:
   ```bash
   chmod +x install-linux.sh nmpfs.sh
   ./install-linux.sh
   ```
2. Inicia **NMPFS** cuando quieras con `./nmpfs.sh` (o escribiendo `nmpfs`).

---

## 🧭 Guía detallada del Menú Principal

### `1` • Descargar enlace o texto
Pega un enlace de Spotify, YouTube, SoundCloud, Bandcamp, TikTok, Vimeo, Instagram, etc., o escribe el nombre de una canción (`Artista - Canción`). Verás una vista previa antes de descargar.
- **Filtrar por artista o género dentro de una playlist:** Al cargar una lista de reproducción, puedes elegir **Filtrar por artista o género** para ver los artistas o géneros detectados en esa lista y descargar **únicamente** las canciones que coincidan con tu selección.

### `2` • Buscador interno
¿No tienes el enlace? Escribe el nombre de la canción o el artista y **NMPFS** buscará en YouTube, SoundCloud e iTunes al mismo tiempo, mostrándote una tabla numerada para elegir uno o varios resultados (`1`, `1,3` o `all`).

### `3` • Discografía completa
Escribe el nombre de un artista (por ejemplo `Daft Punk`):
1. Eliges el artista correcto de la lista.
2. **NMPFS** indexa y ordena por año toda su discografía (álbumes de estudio, EPs y sencillos).
3. Eliges si descargar **solo álbumes de estudio**, **toda la discografía completa** o **números específicos** (`1,3-5`).

### `4` • Descarga por lotes (`.txt`)
Carga un archivo de texto con una canción o enlace por línea para descargar todo en cola.

### `5` • Actualizar última lista *(solo pistas nuevas)*
Revisa la última playlist que descargaste y descarga **únicamente las canciones nuevas** que hayas agregado desde la última vez.

### `6` • Modo, formato y calidad
Elige qué y cómo quieres descargar:
- **Modo:** `audio` (solo música), `video` (solo video) o `both` (descarga ambos).
- **Audio:** `mp3`, `m4a`, `flac`, `opus`, `wav`, `aac`, `ogg` (calidad `0` = máxima).
- **Audio Sin Pérdida (HiFi / Hi-Res para FLAC y WAV):**
  - `auto`: Conserva la calidad nativa de la fuente sin alterar.
  - `hifi_16_44`: Calidad CD (**16 bits / 44.1 kHz**).
  - `hires_24_48`: Hi-Res (**24 bits / 48 kHz**).
  - `hires_24_96`: Hi-Res Studio (**24 bits / 96 kHz**).
  - `hires_24_192`: Hi-Res Master (**24 bits / 192 kHz**).
  *(Nota: la calidad Hi-Res real requiere que la plataforma de origen entregue audio sin pérdida, como Bandcamp o archivos originales).*
- **Video:** `mp4`, `mkv`, `webm`, `mov`, `avi` (resolución `best`, `2160` 4K, `1440`, `1080`, `720`, `480`, `360`).

### `7` • Carpeta, orden y cookies
- **Carpeta de descargas:** Por defecto `Música\NMPFS`.
- **Organizar por Artista/Álbum:** Opcional (desactivado por defecto). Si lo activas, cada canción se guarda ordenada en `TuCarpeta / Nombre del Artista / Nombre del Álbum /`.
- **Etiquetas y carátula:** Activa o desactiva el guardado automático de título, artista, álbum y portada.
- **Descargas simultáneas:** Elige cuántas canciones bajar al mismo tiempo (de `1` a `8`, por defecto `3`) para acelerar listas grandes manteniendo la misma calidad.
- **Cookies del navegador:** Permite leer tu sesión de Chrome, Chromium, Edge, Firefox, Brave, Opera o Vivaldi para plataformas que piden inicio de sesión (ver guía abajo).

### `8` • Credenciales Spotify *(para playlists de más de 100 canciones)*
1. Crea una app gratuita en el **Spotify Developer Dashboard**.
2. En **Settings → Redirect URIs** agrega exactamente: `http://127.0.0.1:8888/callback` y guarda.
3. Entra a la **Opción 8**, pega tu **Client ID** y **Client Secret**, y acepta **iniciar sesión en el navegador**. Así desbloqueas playlists de miles de canciones.

### `9` • Plataformas y diagnóstico
Muestra la tabla completa de plataformas compatibles, qué necesita cada una y verifica que todas las herramientas del sistema estén listas.

### `10` • Reanudar / Reintentar log
Si una descarga masiva (playlist, discografía o lote) se interrumpió o tuvo errores de red:
1. Entra a la **Opción 10** (también verás un aviso en el estado inicial si hay pendientes).
2. **NMPFS** valida el archivo de log contra tu carpeta real en disco.
3. Te muestra cuántas canciones ya están completas y descarga **únicamente las pendientes o fallidas**.

---

## 🌐 Cómo configurar plataformas adicionales (explicado sencillo)

La gran mayoría de sitios funcionan **sin hacer nada**, solo pegando el enlace:
- **Listas al instante:** YouTube, YouTube Music, SoundCloud, Bandcamp, Vimeo, Dailymotion, Twitch (clips/VODs), Mixcloud y videos públicos de TikTok/Instagram/Facebook/X.

**¿Qué hago si una página me pide iniciar sesión o dice "contenido privado / restricción de edad"?**
1. Abre esa página (por ejemplo YouTube, Instagram, X o SoundCloud) en tu navegador normal (**Chrome, Edge, Firefox, Brave u Opera**) e inicia sesión allí como siempre.
2. En **NMPFS**, entra a la **Opción 7 (`Carpeta, orden y cookies`)**.
3. Al final te preguntará qué navegador usas; elige el tuyo (ej. `chrome` o `edge`).
4. ¡Listo! **NMPFS** usará tu sesión abierta de forma segura sin pedirte contraseñas.

---

## ⚡ Uso rápido desde terminal

```powershell
# Buscar y descargar una canción en MP3
.\NMPFS.bat --search "Daft Punk - Instant Crush" -f mp3 -y

# Descargar discografía de un artista organizada en carpetas Artista/Álbum
.\NMPFS.bat --discography "Daft Punk" --organize -f flac -y

# Descargar video en MP4 a 1080p
.\NMPFS.bat "https://www.youtube.com/watch?v=..." -m video --video-format mp4 --video-quality 1080 -y

# Descargar Audio y Video al mismo tiempo
.\NMPFS.bat "https://www.youtube.com/watch?v=..." -m both -f mp3 --video-format mp4 -y

# Descargar en FLAC Hi-Res 24-bit / 96 kHz
.\NMPFS.bat "https://..." -f flac --lossless-profile hires_24_96 -y

# Descargar solo un artista o género específico de una playlist
.\NMPFS.bat "https://open.spotify.com/playlist/..." --filter-artist "Daft Punk" -y
.\NMPFS.bat "https://open.spotify.com/playlist/..." --filter-genre "rock" -y

# Validar el último log y reanudar únicamente lo pendiente o fallido
.\NMPFS.bat --resume -y

# Ajustar descargas simultáneas (ej. 5 hilos en paralelo)
.\NMPFS.bat "https://open.spotify.com/playlist/..." -j 5 -f mp3 -y
```
