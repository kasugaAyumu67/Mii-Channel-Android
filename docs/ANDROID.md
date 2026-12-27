# Mii Channel en Android

Esta guía explica cómo se construye la app Android, dónde poner tus datos y qué falta todavía
para que el Mii Channel funcione de verdad en un teléfono.

## Cómo funciona

El APK no contiene el juego. Tiene tres piezas:

| Pieza | Qué es | Dónde está |
| :--- | :--- | :--- |
| `MainActivity` | Hereda de `SDLActivity`. Pasa al runtime el directorio de datos de la app. | `app/src/main/java/com/miichannel/android/` |
| `libSDL2.so` | SDL 2.30.9, fijada en CMake. Da ventana, GLES, audio y touch. | descargada por CMake (`FetchContent`) |
| `libmain.so` | El runtime de WiiRecomp más el código generado del `main.dol`. | `app/src/main/cpp/CMakeLists.txt` |

El runtime abre todo relativo a su directorio de trabajo (`config.ini`, `boot.dol`, `nand/`,
`game_path.txt`, `native_runtime.log`). Al arrancar, `src/runtime/android_bootstrap.hpp` cambia a
ese directorio y manda `stdout`/`stderr` a logcat (etiqueta `WiiRecomp`).

Las clases `org/libsdl/app/*.java` están copiadas de la plantilla oficial de SDL 2.30.9 (licencia
zlib, ver `app/src/main/java/org/libsdl/app/LICENSE-SDL.txt`).

## Paso 1: generar el código del juego (en un PC)

El recompilador es una herramienta de PC: traduce el PowerPC del `.dol` a C++. No se hace en el
teléfono.

1. Extrae el DOL y el archivo de caras Mii desde tu propia copia del WAD (ver
   `tools/extract_mii_data.py`). El script comprueba el título, la versión y el SHA-1 del DOL.
   ```bash
   python3 -m venv .venv && .venv/bin/pip install libWiiPy
   .venv/bin/python tools/extract_mii_data.py "Mii Channel (World) (v6) (Channel).wad" --out data
   ```
2. Genera el C++ con el recompilador (en Linux, o en Windows con `wiirecomp.exe`):
   ```bash
   mkdir -p generated
   ./build-linux/Release/wiirecomp data/sys/main.dol generated/recompiled_game.cpp --split auto
   ```
   Con `--split auto` pueden salir varios `recompiled_game_N.cpp` más un
   `recompiled_game_shared.hpp`: la carpeta `generated/` contiene todos.

## Paso 2: construir el APK

Requisitos: JDK 17, Android SDK (plataforma 34), NDK `26.3.11579264`, CMake `3.22.1`, y Gradle 8.9
o compatible.

```bash
gradle :app:assembleDebug -PwiiGameDir=/ruta/absoluta/a/generated
```

Sin `-PwiiGameDir` el APK se construye sin juego: `libmain.so` es un stub que escribe en logcat que
falta el juego. Así es como lo construye la CI de este repositorio.

### CI (`.github/workflows/android-build.yml`)

- Job `apk`: construye el APK sin juego (`libmain.so` es el stub) y lo sube como artefacto. No
  necesita secretos.
- Job `apk-full`: si existe el secreto `MII_WAD_URL`, extrae el DOL, lo recompila con `wiirecomp`,
  construye el APK con `-PwiiGameDir` y comprueba que `libmain.so` no sea el stub. En ejecuciones
  manuales (`workflow_dispatch`) sube el APK completo como artefacto `mii-channel-full-debug-apk`
  con retención de 3 días. Ese APK contiene código derivado del juego: el repo debe seguir
  privado y el artefacto no debe compartirse. En pushes normales no se sube nada.

Para ejecutarlo: Actions → "Android build" → Run workflow. Hace falta el secreto `MII_WAD_URL`
(Settings → Secrets and variables → Actions) con una URL directa a tu propio WAD.

## Paso 3: importar el juego en el teléfono

La app de inicio (`SetupActivity`) importa los datos sin usar `adb`. Abre la app, elige:

- **Importar WAD**: tu WAD del Canal Mii. Escribe la *common key* (32 caracteres hex) en el campo de
  arriba. Es necesaria porque el WAD está cifrado. La clave no se guarda ni se incluye en la app:
  pertenece a tu consola y tienes que aportarla tú.
- **Importar ZIP**: un ZIP que contenga el WAD (la clave hace falta igual), o `boot.dol` y
  `nand/shared2/menu/FaceLib/RFL_Res.dat` ya extraídos (no necesita clave).

El importador comprueba el título, la versión y el SHA-1 del DOL antes de escribir nada. Los datos
quedan en `/sdcard/Android/data/com.miichannel.android/files/`:

```
boot.dol
nand/shared2/menu/FaceLib/RFL_Res.dat
```

Cuando el juego está importado se activa "Abrir juego". Alternativa sin la app: copiar esos mismos
archivos con `adb push`.

Pruebas del importador (sin Android, con un WAD sintético generado en `tests/android-importer/`):

```bash
tests/android-importer/run_tests.sh
```

Si la app se cierra, guarda estos dos archivos (en este orden de utilidad):

```bash
# 1. Log del runtime: lo escribe el propio runtime en el directorio de datos.
adb pull /sdcard/Android/data/com.miichannel.android/files/native_runtime.log

# 2. Todo el logcat del arranque. NO uses solo "-s WiiRecomp": el crash de la JVM,
#    de la carga de libmain.so (UnsatisfiedLinkError) o los SIGSEGV salen con otras etiquetas.
adb logcat -c && adb shell am start -n com.miichannel.android/.MainActivity && sleep 15
adb logcat -d > crash.txt
```

En `crash.txt` busca `FATAL EXCEPTION`, `UnsatisfiedLinkError`, `SIGSEGV`, `SIGABRT` y `WiiRecomp`.

## Estado: qué está verificado y qué no

**Verificado en este repositorio (host Linux, sin NDK):**

- `src/runtime/native_main_linux.cpp` compila en sintaxis con `-DWII_NO_OPENSSL` y los headers de
  SDL 2.30.9. El cambio no altera el build de escritorio.
- La lógica de `android_bootstrap.hpp` (cambio de directorio y redirección a logcat) se probó con un
  stub de `android/log.h`.
- `WII_NO_OPENSSL` sustituye OpenSSL por stubs que fallan. Solo lo usa el lector de WBFS cifrado; el
  Mii Channel se carga desde su `.dol` y no pasa por ahí.

**No verificado (requiere el NDK, Gradle y un dispositivo; el build lo ejecuta CI, no este entorno):**

- Compilación de `libmain.so` para `arm64-v8a`: el job `apk` (sin juego) ya compila y enlaza `libSDL2.so`
  con el NDK r26d en CI. El job `apk-full` falló por las fibras ucontext (corregido, pendiente de CI).
- Las fibras LWP (`platform_compat.hpp`) usaban `ucontext`, que el NDK no expone (`getcontext`,
  `makecontext`, `swapcontext` no existen en bionic para API 29). En Android ahora cada fibra es un
  hilo POSIX con handoff por mutex y condition variable, con la misma API. Probado en el host con
  `WII_FIBERS_THREADS` (ping-pong entre fibras y retorno al hilo principal). La ruta ucontext del
  escritorio no cambia y también pasa la prueba.
- Arranque real en un dispositivo, audio a 48 kHz y presentación del XFB con SDL2 GLES.

**Pendiente de diseño:**

- **El Mii Channel no funciona todavía ni en PC.** `TRACKING.md` (05.037) indica que "el titolo Mii
  Channel non è emulato", y la única ficha ejecutada hasta el gameplay es FIFA 15. Lo que sí está
  implementado es la base de datos Mii (RFL_DB) y los datos de sistema. Espera fallos en el
  arranque del canal.
- **Rendimiento.** La GX se rasteriza en la CPU (`gx_fifo.hpp`), y es el cuello de botella según el
  README. En un móvil probablemente sea insuficiente sin trabajo en el rasterizador.
- **Controles.** No hay overlay táctil. SDL convierte el toque en ratón, así que el puntero IR del
  Wiimote responde al dedo, y los botones izquierdo y derecho del ratón hacen A y B. Faltan los demás
  botones del Wiimote y el mando (Nunchuk, D-pad).
- **Mezcla de bases en el repo.** El camino es WiiRecomp (confirmado). Pero el repo conserva
  workflows de otro runtime, Zontex/wii-recomp (`zontex-translate.yml`, `android-probe.yml`), y
  `tools/make_channel_storage.py` habla de su traductor. Esos archivos no forman parte de este port:
  no se han tocado, pero conviene retirarlos o aislarlos para que no confundan al CI.

## Distribución

El APK con `libmain.so` contiene código traducido del `main.dol` del Mii Channel, que es de
Nintendo. Úsalo solo para tu propia copia y no lo publiques. El repositorio no incluye datos del
juego, y el workflow tampoco los sube como artefacto.

## Solución de problemas

- **`Nessun gioco caricato` / `impossibile aprire il file boot.dol`**: falta `boot.dol` en la carpeta de
  datos (`files/boot.dol`). Es el `main.dol` extraído, renombrado. Comprueba con
  `adb shell ls /sdcard/Android/data/com.miichannel.android/files/`.
- **`EntryPoint non valido: 0x00000000`** con una ruta de directorio: el runtime estaba leyendo la
  carpeta como si fuera el DOL. Lo corrige el bootstrap de Android (`argc` se reduce a 1 tras el
  `chdir`), así que hace falta un APK generado después de ese cambio.
- **La app se cierra sin error**: mira `native_runtime.log` (ver arriba). Si el log termina con
  `[PHASE 9/9] Chiusura completata`, el runtime salió limpiamente y el motivo está en las líneas
  anteriores.

## Si el teléfono va lento o se bloquea

El rasterizador GX se ejecuta en la CPU y usa hilos. Por defecto Android fija `WII_GX_WORKERS=2`
(ver `android_bootstrap.hpp`). Un valor menor baja la carga; `0` usa un solo hilo, más lento pero
más suave con el resto del sistema. Ese valor está fijado en el APK: para cambiarlo hay que
recompilar.

Antes de volver a probar, mira qué quedó escrito en el teléfono, porque `native_runtime.log` se
vacía con cada arranque, pero la última versión queda en disco:

```bash
adb pull /sdcard/Android/data/com.miichannel.android/files/native_runtime.log
tail -n 60 native_runtime.log
```

Si necesitas medir el consumo mientras corre (solo si el teléfono aguanta):

```bash
adb shell top -n 1 -m 10          # procesos con más CPU
adb shell dumpsys meminfo com.miichannel.android | head -40
```
