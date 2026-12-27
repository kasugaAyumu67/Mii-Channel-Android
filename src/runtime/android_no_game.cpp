// Used only when the APK is built without recompiled game code (WII_GAME_DIR not set, as in CI).
// It keeps libmain.so present so SDLActivity can load it, and says why the app has nothing to run.
#include <SDL.h>
#include <SDL_main.h>
#include <android/log.h>

int main(int, char**) {
    __android_log_print(ANDROID_LOG_ERROR, "WiiRecomp",
                        "Questo APK non contiene il codice del gioco: ricompila main.dol con WII_GAME_DIR (vedi docs/ANDROID.md).");
    return 1;
}
