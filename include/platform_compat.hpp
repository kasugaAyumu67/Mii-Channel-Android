#pragma once
// Shim minimale per compilare il runtime ricompilato su Linux senza Win32.
#ifndef _WIN32
#include <atomic>
#include <array>
#include <chrono>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <thread>
#include <vector>
#if !defined(__ANDROID__) && !defined(WII_FIBERS_THREADS)
#include <ucontext.h>
#else
#include <condition_variable>
#include <mutex>
#include <pthread.h>
#endif

using LPVOID = void*;
using SIZE_T = size_t;
using DWORD = uint32_t;
using WORD = uint16_t;
using SHORT = int16_t;
using UINT = unsigned int;
using BOOL = int;
using LONG = long;
using ULONG = unsigned long;
using ULONGLONG = unsigned long long;
#ifndef CALLBACK
#define CALLBACK
#endif
#ifndef WINAPI
#define WINAPI
#endif
#ifndef __stdcall
#define __stdcall
#endif
#ifndef TRUE
#define TRUE 1
#endif
#ifndef FALSE
#define FALSE 0
#endif
#ifndef INFINITE
#define INFINITE 0xFFFFFFFFu
#endif
#ifndef ERROR_SUCCESS
#define ERROR_SUCCESS 0u
#endif

// Argv globale usato dal codice generato (su Windows lo fornisce il CRT).
inline int __argc = 0;
inline char** __argv = nullptr;

inline void OutputDebugStringA(const char*) {}

inline void Sleep(DWORD ms) {
    if (ms == 0) {
        std::this_thread::yield();
        return;
    }
    std::this_thread::sleep_for(std::chrono::milliseconds(ms));
}

inline ULONGLONG GetTickCount64() {
    using namespace std::chrono;
    static const auto start = steady_clock::now();
    return (ULONGLONG)duration_cast<milliseconds>(steady_clock::now() - start).count();
}

// Stato tastiera host aggiornato dal backend input (SDL) e letto dagli hook generati.
inline std::array<std::atomic<bool>, 256> g_HostKeyState{};
inline void WiiHostSetKeyState(int vk, bool down) {
    if (vk >= 0 && vk < 256) g_HostKeyState[vk].store(down, std::memory_order_relaxed);
}
inline bool WiiHostGetKeyState(int vk) {
    return vk >= 0 && vk < 256 && g_HostKeyState[vk].load(std::memory_order_relaxed);
}
inline SHORT GetAsyncKeyState(int vk) {
    return WiiHostGetKeyState(vk) ? (SHORT)0x8000 : 0;
}

// Costanti VK usate dal codice generato.
enum : int {
    VK_LBUTTON = 0x01, VK_RBUTTON = 0x02, VK_MBUTTON = 0x04, VK_XBUTTON1 = 0x05, VK_XBUTTON2 = 0x06,
    VK_BACK = 0x08, VK_TAB = 0x09, VK_RETURN = 0x0D, VK_SHIFT = 0x10, VK_CONTROL = 0x11, VK_MENU = 0x12,
    VK_ESCAPE = 0x1B, VK_SPACE = 0x20, VK_PRIOR = 0x21, VK_NEXT = 0x22, VK_END = 0x23, VK_HOME = 0x24,
    VK_LEFT = 0x25, VK_UP = 0x26, VK_RIGHT = 0x27, VK_DOWN = 0x28, VK_INSERT = 0x2D, VK_DELETE = 0x2E,
    VK_LWIN = 0x5B, VK_NUMPAD0 = 0x60, VK_NUMPAD1 = 0x61, VK_NUMPAD2 = 0x62, VK_NUMPAD3 = 0x63,
    VK_NUMPAD4 = 0x64, VK_NUMPAD5 = 0x65, VK_NUMPAD6 = 0x66, VK_NUMPAD7 = 0x67, VK_NUMPAD8 = 0x68,
    VK_NUMPAD9 = 0x69, VK_F1 = 0x70, VK_F2 = 0x71, VK_F3 = 0x72, VK_F4 = 0x73, VK_F5 = 0x74,
    VK_F6 = 0x75, VK_F7 = 0x76, VK_F8 = 0x77, VK_F9 = 0x78, VK_F10 = 0x79, VK_F11 = 0x7A, VK_F12 = 0x7B,
    VK_LSHIFT = 0xA0, VK_RSHIFT = 0xA1, VK_LCONTROL = 0xA2, VK_RCONTROL = 0xA3, VK_LMENU = 0xA4,
    VK_RMENU = 0xA5, VK_OEM_PLUS = 0xBB, VK_OEM_MINUS = 0xBD
};

// Fibers Win32-compatibili. Due implementazioni con la stessa API:
//  - ucontext (Linux desktop): context switch in user space.
//  - thread (Android, o WII_FIBERS_THREADS per i test su host): bionic non espone getcontext/
//    makecontext/swapcontext nell'NDK, quindi ogni fibra e' un thread POSIX. Una sola fibra gira
//    alla volta: il passaggio di controllo e' un handoff con mutex e condition variable.
#if !defined(__ANDROID__) && !defined(WII_FIBERS_THREADS)

struct WiiFiber {
    ucontext_t ctx{};
    std::vector<uint8_t> stack;
    void (*entry)(void*) = nullptr;
    void* arg = nullptr;
    WiiFiber* switcher = nullptr;
    bool threadFiber = false;
};

inline thread_local WiiFiber* t_WiiCurrentFiber = nullptr;
inline thread_local char t_WiiFiberSentinel = 0;

inline void WiiFiberTrampoline(uintptr_t bits) {
    WiiFiber* f = reinterpret_cast<WiiFiber*>(bits);
    f->entry(f->arg);
    if (f->switcher) {
        WiiFiber* back = f->switcher;
        t_WiiCurrentFiber = back;
        setcontext(&back->ctx);
    }
    std::_Exit(0);
}

inline LPVOID CreateFiber(SIZE_T stackSize, void (*start)(void*), LPVOID param) {
    if (!start) return nullptr;
    auto* f = new WiiFiber();
    f->entry = start;
    f->arg = param;
    if (stackSize < 64 * 1024) stackSize = 64 * 1024;
    f->stack.resize(stackSize);
    if (getcontext(&f->ctx) != 0) { delete f; return nullptr; }
    f->ctx.uc_stack.ss_sp = f->stack.data();
    f->ctx.uc_stack.ss_size = f->stack.size();
    f->ctx.uc_link = nullptr;
    makecontext(&f->ctx, reinterpret_cast<void (*)()>(WiiFiberTrampoline), 1,
                reinterpret_cast<uintptr_t>(f));
    return f;
}

inline LPVOID ConvertThreadToFiber(LPVOID) {
    if (t_WiiCurrentFiber) return nullptr;
    auto* f = new WiiFiber();
    f->threadFiber = true;
    if (getcontext(&f->ctx) != 0) { delete f; return nullptr; }
    t_WiiCurrentFiber = f;
    return f;
}

inline bool IsThreadAFiber() { return t_WiiCurrentFiber != nullptr; }

inline LPVOID GetCurrentFiber() {
    return t_WiiCurrentFiber ? (LPVOID)t_WiiCurrentFiber : (LPVOID)&t_WiiFiberSentinel;
}

inline void SwitchToFiber(LPVOID targetPtr) {
    WiiFiber* target = static_cast<WiiFiber*>(targetPtr);
    if (!target || !t_WiiCurrentFiber || t_WiiCurrentFiber == target) return;
    WiiFiber* from = t_WiiCurrentFiber;
    target->switcher = from;
    t_WiiCurrentFiber = target;
    swapcontext(&from->ctx, &target->ctx);
}

inline void DeleteFiber(LPVOID fiberPtr) {
    WiiFiber* f = static_cast<WiiFiber*>(fiberPtr);
    if (!f || f->threadFiber || f == t_WiiCurrentFiber) return;
    delete f;
}

#else  // thread-backed fibers

struct WiiFiber {
    std::mutex m;
    std::condition_variable cv;
    bool resume = false;            // set by the thread that hands control to this fiber
    void (*entry)(void*) = nullptr;
    void* arg = nullptr;
    WiiFiber* switcher = nullptr;   // fiber to return to when entry() finishes
    bool threadFiber = false;       // the OS thread that called ConvertThreadToFiber
    bool suspended = false;         // its thread may still be blocked in Wait: never free it
};

inline thread_local WiiFiber* t_WiiCurrentFiber = nullptr;
inline thread_local char t_WiiFiberSentinel = 0;

inline void WiiFiberWake(WiiFiber* f) {
    {
        std::lock_guard<std::mutex> g(f->m);
        f->resume = true;
    }
    f->cv.notify_one();
}

inline void WiiFiberWait(WiiFiber* f) {
    std::unique_lock<std::mutex> l(f->m);
    f->cv.wait(l, [f] { return f->resume; });
    f->resume = false;
}

inline void* WiiFiberThreadMain(void* p) {
    WiiFiber* f = static_cast<WiiFiber*>(p);
    t_WiiCurrentFiber = f;
    WiiFiberWait(f);                // first switch to this fiber
    f->entry(f->arg);
    if (f->switcher) {
        WiiFiber* back = f->switcher;
        WiiFiberWake(back);         // f is never touched again after this
        return nullptr;
    }
    std::_Exit(0);
}

inline LPVOID CreateFiber(SIZE_T stackSize, void (*start)(void*), LPVOID param) {
    if (!start) return nullptr;
    auto* f = new WiiFiber();
    f->entry = start;
    f->arg = param;
    if (stackSize < 64 * 1024) stackSize = 64 * 1024;
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, stackSize);
    pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
    pthread_t th;
    const int rc = pthread_create(&th, &attr, WiiFiberThreadMain, f);
    pthread_attr_destroy(&attr);
    if (rc != 0) { delete f; return nullptr; }
    f->suspended = true;
    return f;
}

inline LPVOID ConvertThreadToFiber(LPVOID) {
    if (t_WiiCurrentFiber) return nullptr;
    auto* f = new WiiFiber();
    f->threadFiber = true;
    t_WiiCurrentFiber = f;
    return f;
}

inline bool IsThreadAFiber() { return t_WiiCurrentFiber != nullptr; }

inline LPVOID GetCurrentFiber() {
    return t_WiiCurrentFiber ? (LPVOID)t_WiiCurrentFiber : (LPVOID)&t_WiiFiberSentinel;
}

inline void SwitchToFiber(LPVOID targetPtr) {
    WiiFiber* target = static_cast<WiiFiber*>(targetPtr);
    if (!target || !t_WiiCurrentFiber || t_WiiCurrentFiber == target) return;
    WiiFiber* from = t_WiiCurrentFiber;
    target->switcher = from;
    target->suspended = false;
    from->suspended = true;
    WiiFiberWake(target);
    WiiFiberWait(from);             // blocks until someone switches back to this fiber
    from->suspended = false;
    t_WiiCurrentFiber = from;
}

inline void DeleteFiber(LPVOID fiberPtr) {
    WiiFiber* f = static_cast<WiiFiber*>(fiberPtr);
    if (!f || f->threadFiber || f == t_WiiCurrentFiber) return;
    // A suspended fiber has a thread blocked on its condition variable: freeing it would be UB.
    // Leak it instead; a deleted fiber is rare and the process exits with _Exit anyway.
    if (f->suspended) return;
    delete f;
}

#endif
#endif
