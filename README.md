# 🎵 Drhapso Download Center — NMPFS
### *(No More Paid For Streaming)*

> **Tu centro de descargas de audio en consola: 100% libre, sin suscripciones, sin licencias y fácil de usar.**

**NMPFS** te permite descargar canciones, álbumes, playlists completas, podcasts y audio desde múltiples plataformas directamente desde una interfaz en consola limpia, colorida y guiada paso a paso.

---

## ✨ ¿Qué puedes hacer con NMPFS?

- **Descargar desde enlaces o texto:** Pega un enlace de Spotify, un enlace directo (YouTube, SoundCloud y cientos de sitios compatibles) o simplemente escribe el nombre del artista y la canción.
- **Descargas por lotes:** Crea un archivo `.txt` con decenas o miles de canciones/enlaces y descárgalos todos en cola automáticamente.
- **Múltiples formatos de audio:** Guarda tu música en **MP3, FLAC, M4A, OPUS, WAV, AAC u OGG** con la calidad que prefieras.
- **Música organizada y etiquetada:** Incrusta automáticamente el título, artista, álbum, número de pista y la carátula del álbum en cada archivo descargado.
- **Playlists gigantes (+100 canciones):** Conecta tu cuenta gratuita de Spotify desde el propio menú para leer listas de miles de canciones sin límites.
- **Menú limpio siempre:** Cada pantalla limpia la consola automáticamente y te ofrece volver al menú principal en cualquier momento escribiendo `0` o `volver`.

---

## 📁 Estructura del proyecto

Así está organizado **NMPFS** para que encuentres todo fácilmente:

```text
NoMoreSpotiPaid/
├── NMPFS.bat              # Lanzador principal para Windows (doble clic, abre como Administrador)
├── install-linux.sh       # Instalador automático para Linux (Ubuntu, Debian, Fedora, Arch, etc.)
├── nmpfs.sh               # Lanzador principal para Linux
├── README.md              # Guía de uso y documentación general
├── pyproject.toml         # Información básica del programa y comando "nmpfs"
├── src/
│   └── nmpfs/
│       ├── __init__.py    # Nombre y versión de la aplicación
│       ├── __main__.py    # Permite iniciar el programa como módulo
│       ├── cli.py         # Menú interactivo en consola, pantallas y barras de progreso
│       ├── config.py      # Guardado de tus preferencias (carpeta, formato, calidad)
│       ├── metadata.py    # Lectura de información de canciones, álbumes y playlists
│       └── downloader.py  # Descarga, conversión de formato y guardado de carátulas/etiquetas
└── tests/
    └── test_nmpfs.py      # Pruebas automáticas para verificar que todo funcione bien
```

---

## 🚀 Cómo empezar

### 1. Abrir la aplicación (Windows)
1. Ve a la carpeta del proyecto.
2. Haz **doble clic en `NMPFS.bat`**.
3. Acepta el permiso de Administrador cuando Windows te lo pida.

### 2. Instalar y abrir la aplicación (Linux)
Compatible con **Ubuntu, Linux Mint, Debian, Fedora, Arch Linux, SteamOS, Rocky/AlmaLinux y openSUSE**.

1. Abre una terminal en la carpeta del proyecto y ejecuta el instalador automático:
   ```bash
   chmod +x install-linux.sh nmpfs.sh
   ./install-linux.sh
   ```
2. Inicia **NMPFS** en cualquier momento con:
   ```bash
   ./nmpfs.sh
   ```
   *(O escribiendo `nmpfs` directamente si `~/.local/bin` está en tu PATH).*

¡Listo! Se abrirá el menú principal con un resumen de tu configuración actual (formato elegido, carpeta de destino y estado de las herramientas de audio).

---

## 🧭 Guía detallada del Menú Principal

Al iniciar **NMPFS**, verás el panel de estado y estas opciones:

### `1` • Descargar audio
Ideal para descargar una canción, un álbum, una playlist o buscar por nombre.
1. Escribe o pega:
   - Un enlace de Spotify (canción, álbum, playlist, artista o podcast).
   - Un enlace de otra plataforma (ej. YouTube).
   - O simplemente el nombre: `Daft Punk - Instant Crush`.
2. **NMPFS** mostrará una tabla previa con todas las canciones detectadas y su duración.
3. Confirma con `s` (o pulsa **Enter**) para iniciar la descarga con barra de progreso en vivo, o escribe `n` para cancelar y volver al menú.

> **Tip:** Si entras por error, escribe `0` o `volver` y regresarás al menú principal al instante.

---

### `2` • Descarga por lotes (archivo `.txt`)
Pensada para descargar muchas canciones distintas de una sola vez.
1. Crea un archivo de texto (por ejemplo `mi_lista.txt`) con una canción o enlace por línea:
   ```text
   # Líneas con # se ignoran
   Daft Punk - One More Time
   https://open.spotify.com/track/...
   https://www.youtube.com/watch?v=...
   ```
2. Selecciona la opción `2` e indica la ruta del archivo `.txt`.
3. Revisa la lista detectada y confirma para descargar toda la cola.

---

### `3` • Formato y calidad
Personaliza cómo se guardan tus archivos de audio:
- **Formatos disponibles:** `mp3`, `m4a`, `flac`, `opus`, `wav`, `aac`, `ogg`.
- **Calidad:** `0` corresponde a la máxima calidad disponible (recomendado). También puedes indicar valores específicos como `320K`, `256K` o `192K`.

Tus cambios quedan guardados automáticamente para futuras sesiones.

---

### `4` • Carpeta y metadatos
Configura dónde y cómo se guardan tus canciones:
- **Carpeta de descargas:** Por defecto se guardan en `Música\NMPFS` dentro de tu usuario. Puedes cambiarla a cualquier carpeta que desees.
- **Etiquetas (título, artista, álbum):** Activa o desactiva el etiquetado automático de cada canción.
- **Carátula del álbum:** Decide si quieres que el archivo incluya la imagen de portada.

---

### `5` • Credenciales Spotify *(para playlists de más de 100 canciones)*
Por defecto, **NMPFS** funciona sin iniciar sesión y sin claves, pero Spotify limita las listas públicas sin cuenta a **100 canciones**.

Si quieres descargar playlists grandes (por ejemplo de 500, 2,000 o 9,000 canciones):
1. Crea una aplicación gratuita en el **Spotify Developer Dashboard**.
2. En la configuración (**Settings → Redirect URIs**) de tu app en Spotify, agrega exactamente esta dirección y guarda:
   `http://127.0.0.1:8888/callback`
3. En **NMPFS**, entra a la **Opción 5**, pega tu **Client ID** y **Client Secret**.
4. Cuando te pregunte si deseas iniciar sesión en el navegador, elige **`s` (Sí)** y acepta el permiso en la ventana que se abrirá.

A partir de ese momento, el estado cambiará a **OAuth Usuario (Ilimitado)** y podrás leer playlists completas sin importar cuántas canciones tengan.

---

### `6` • Diagnóstico
Comprueba en segundos que todo lo necesario está listo para funcionar:
- Versión del entorno.
- Disponibilidad de las herramientas de descarga y conversión de audio.
- Carpeta de salida configurada.

---

### `0` • Salir
Cierra la aplicación limpiando la pantalla.

---

## ⚡ Uso rápido desde terminal (sin menú)

Si prefieres ejecutar descargas en una sola línea sin abrir el menú interactivo:

```powershell
# Descargar una canción o playlist en MP3 confirmando automáticamente
.\NMPFS.bat "https://open.spotify.com/track/..." -f mp3 -y

# Buscar y descargar en formato FLAC en una carpeta específica
.\NMPFS.bat "Daft Punk - Instant Crush" -f flac -o "D:\Musica" -y

# Descargar desde un archivo de lista
.\NMPFS.bat -b ".\mi_lista.txt" -f mp3 -y

# Ver diagnóstico del sistema
.\NMPFS.bat --doctor
```

---

## 💡 Preguntas frecuentes

- **¿Necesito pagar o activar alguna licencia?**
  No. **NMPFS** es completamente libre y gratuito.
- **¿Por qué solo detectó 100 canciones en una playlist gigante?**
  Porque estabas usando el modo sin cuenta. Vincula tu cuenta gratuita de Spotify en la **Opción 5** para leer la playlist completa.
- **¿Cómo regreso al menú si me equivoqué de opción?**
  Escribe `0` o `volver` en cualquier entrada de texto, o presiona `Enter` al finalizar una tarea para limpiar la pantalla y volver al inicio.
