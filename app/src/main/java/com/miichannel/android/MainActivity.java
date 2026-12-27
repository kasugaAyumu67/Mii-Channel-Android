package com.miichannel.android;

import java.io.File;

import org.libsdl.app.SDLActivity;

/**
 * Entry point of the Mii Channel Android port.
 *
 * SDLActivity loads libSDL2.so and then libmain.so, which holds the WiiRecomp runtime and the
 * recompiled game (see app/src/main/cpp/CMakeLists.txt). SDL calls SDL_main() on a native thread
 * and passes the app's data directory as argv[1]: the runtime moves there, so config.ini, boot.dol
 * and nand/ are read from it (see docs/ANDROID.md for where to put them).
 */
public class MainActivity extends SDLActivity {

    @Override
    protected String[] getLibraries() {
        return new String[] { "SDL2", "main" };
    }

    @Override
    protected String[] getArguments() {
        File dir = getExternalFilesDir(null);
        if (dir == null) {
            dir = getFilesDir();
        }
        dir.mkdirs();
        return new String[] { dir.getAbsolutePath() };
    }
}
