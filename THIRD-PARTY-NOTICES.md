# Avisos de terceros / Third-party notices

Este repositorio contiene código de terceros y material de su proyecto base.
This repository contains third-party code and material from its base project.

## WiiRecomp (base del port)

- Origen: proyecto WiiRecomp (`src/`, `include/`, `tools/`, `docs/`, `tests/`, `assets/`, `installer/`, `CMakeLists.txt`, `config.ini`, `README.md`, `TRACKING.md`, `AGENTS.md`).
- Importado en el commit `21ee1e4` ("Import WiiRecomp base for Mii Channel port").
- Estado de la licencia: el proyecto original no incluye archivo LICENSE. El mantenedor del repo indicó que tiene permiso de los autores para usar esta base. Ese permiso no equivale a una licencia de código abierto para redistribuir el código.
- Hasta que los autores de WiiRecomp publiquen sus términos, el código importado conserva los derechos de sus autores y no debe considerarse bajo ninguna licencia open source.

## SDL 2.30.9 (Android)

- Clases Java `app/src/main/java/org/libsdl/app/*.java`, copiadas de `android-project` de SDL 2.30.9.
  Licencia zlib: `app/src/main/java/org/libsdl/app/LICENSE-SDL.txt`.
- `libSDL2.so` se descarga y compila al construir el APK (`app/src/main/cpp/CMakeLists.txt`, `FetchContent`,
  tag `release-2.30.9`). No se incluye binario en el repositorio.

## NWiiRecomp (solo referencia, no copiado)

- Se consultó como referencia de diseño. No se copió código de este proyecto.
- Su licencia es personalizada ("Modified MIT with Commercial Restrictions", Volodymyr Vovchok / BlackLine Interactive), con restricciones de uso comercial. Cualquier código copiado de allí estaría sujeto a esos términos.

## WiiCompiled y DriftDroid (solo referencia, no copiados)

- Se revisaron como referencia (runtime de NAND, servicios de red, empaquetado Android). No se copió código.
- Ambos usan GPL-3.0. Si en el futuro se copia código de cualquiera de los dos, el port tendría que cumplir GPL-3.0.

## Datos del juego

- El repositorio no contiene el DOL, WAD, NAND, RFL ni ningún otro recurso de Nintendo.
- El workflow descarga el WAD desde el secreto `MII_WAD_URL`, extrae el DOL y lo verifica por SHA-1. Ese material no se sube como artefacto.

## Licencia del proyecto

- La licencia del código propio de este repositorio (shell Android, workflows y scripts de extracción) todavía no está elegida. Se fijará en un archivo `LICENSE` cuando el titular del repositorio decida, y solo para el código que sea del titular.
