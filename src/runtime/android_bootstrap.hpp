#pragma once
// Start-up glue for Android. Every file the runtime uses is opened relative to the working
// directory: config.ini, boot.dol, nand/, game_path.txt, native_runtime.log. Android gives the
// app no such directory, so MainActivity passes the app's data directory as argv[1] and this
// moves into it. stdout and stderr go to logcat, because logcat is the only console Android has.
// On every other platform this file does nothing.
#include <string>
#include <thread>
#include <chrono>
#include <cstdio>

#if defined(__ANDROID__)
#include <android/log.h>
#include <unistd.h>
#include <cstdio>
#include <cstdlib>

namespace WiiPort::Android {

inline void RedirectStdioToLogcat() {
    int fds[2];
    if (pipe(fds) != 0) return;
    dup2(fds[1], STDOUT_FILENO);
    dup2(fds[1], STDERR_FILENO);
    setvbuf(stdout, nullptr, _IOLBF, 0);
    setvbuf(stderr, nullptr, _IONBF, 0);
    std::thread([readFd = fds[0]]() {
        char buf[1024];
        std::string line;
        ssize_t n;
        while ((n = read(readFd, buf, sizeof buf)) > 0) {
            for (ssize_t i = 0; i < n; ++i) {
                if (buf[i] == '\n') {
                    __android_log_write(ANDROID_LOG_INFO, "WiiRecomp", line.c_str());
                    line.clear();
                } else {
                    line += buf[i];
                }
            }
        }
        if (!line.empty()) __android_log_write(ANDROID_LOG_INFO, "WiiRecomp", line.c_str());
    }).detach();
}

// argv[1] is the data directory. It is consumed here: the generated code reads argv[1] as the
// path of the game, so argc is cut back to argv[0] and the runtime then finds boot.dol in the
// working directory, as it does on the desktop.
inline void EnterDataDirectory(int& argc, char**& argv) {
    RedirectStdioToLogcat();
    // Two rasterizer threads: a phone has to keep the rest of the system responsive.
    setenv("WII_GX_WORKERS", "2", 0);  // 0: keep a value already set by the user
    if (argc > 1 && argv[1] && argv[1][0] != '\0') {
        if (chdir(argv[1]) != 0) {
            __android_log_print(ANDROID_LOG_ERROR, "WiiRecomp",
                                "chdir fallita verso %s: la cartella dati non esiste", argv[1]);
        }
    }
    if (argc > 1) argc = 1;
}

// std::_Exit skips stdio and the logcat reader thread: flush, then give the reader time to drain.
inline void FlushLogs() {
    std::fflush(stdout);
    std::fflush(stderr);
    std::this_thread::sleep_for(std::chrono::milliseconds(150));
}

} // namespace WiiPort::Android

#else

namespace WiiPort::Android {
inline void EnterDataDirectory(int&, char**&) {}
inline void FlushLogs() {}
} // namespace WiiPort::Android

#endif
