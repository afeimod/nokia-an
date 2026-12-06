#include <jni.h>

#include <android/state.h>
#include <kernel/kernel.h>
#include <services/window/window.h>
#include <services/window/screen.h>

#include <atomic>
#include <cstdint>
#include <limits>
#include <memory>
#include <mutex>

// Defined by native-lib.cpp in the existing EKA core. The bridge is loaded only
// after libnative-lib.so and uses the same public ABI declarations as that core.
extern std::unique_ptr<eka2l1::android::emulator> state;

namespace {
using eka2l1::android::emulator;
using eka2l1::epoc::screen;

constexpr int kMinRenderScale = 1;
constexpr int kMaxRenderScale = 4;

std::atomic<int> requested_render_scale{kMinRenderScale};
std::mutex callback_registration_mutex;
std::atomic<screen *> active_screen{nullptr};
std::atomic<emulator *> active_emulator{nullptr};
std::atomic<std::uint64_t> active_session_generation{0};
std::atomic<std::uint64_t> active_callback_id{0};
std::atomic<std::uint64_t> next_callback_id{1};
emulator *registered_emulator = nullptr;
std::uint64_t registered_session_generation = 0;
screen *registered_screen = nullptr;
std::atomic<bool> original_lock_captured{false};
std::atomic<bool> original_shader_lock{false};
std::atomic<bool> lock_override_active{false};

void apply_render_scale_on_redraw(emulator *expected_emulator, std::uint64_t expected_generation,
    screen *expected_screen, std::uint64_t expected_callback_id, screen *drawn_screen) {
    if (!drawn_screen || drawn_screen != expected_screen
        || active_callback_id.load(std::memory_order_acquire) != expected_callback_id
        || active_screen.load(std::memory_order_acquire) != drawn_screen
        || active_emulator.load(std::memory_order_acquire) != expected_emulator
        || active_session_generation.load(std::memory_order_acquire) != expected_generation
        || state.get() != expected_emulator) {
        return;
    }

    // Core redraw callbacks are invoked with kernel_system::lock() and
    // screen_mutex held (both the scheduler and DSA presentation paths). Do not
    // re-acquire either non-recursive core lock here. The try-locked lifecycle
    // guard prevents close/reset from freeing the screen or system while applying.
    std::unique_lock<std::recursive_mutex> lifecycle_guard(expected_emulator->debug_mutex, std::try_to_lock);
    if (!lifecycle_guard.owns_lock() || state.get() != expected_emulator
        || expected_emulator->session_generation != expected_generation
        || active_callback_id.load(std::memory_order_acquire) != expected_callback_id) {
        return;
    }

    eka2l1::system *sys = expected_emulator->symsys.get();
    eka2l1::drivers::graphics_driver *driver = sys ? sys->get_graphics_driver() : nullptr;
    const int scale = requested_render_scale.load(std::memory_order_acquire);
    if (!driver || scale < kMinRenderScale || scale > kMaxRenderScale) {
        return;
    }

    const std::uint32_t shader_lock = screen::FLAG_SCREEN_UPSCALE_FACTOR_LOCK;
    bool expected = false;
    if (original_lock_captured.compare_exchange_strong(expected, true, std::memory_order_acq_rel)) {
        original_shader_lock.store((drawn_screen->flags_ & shader_lock) != 0, std::memory_order_release);
    }

    if (scale > 1) {
        // The legacy set_native_scale_factor() forces 1x while this shader lock is
        // set. Explicit high-resolution requests opt into real render scaling.
        drawn_screen->flags_ &= ~shader_lock;
        lock_override_active.store(true, std::memory_order_release);
    } else if (lock_override_active.exchange(false, std::memory_order_acq_rel)) {
        // Restore the lock's pre-request value when the user returns to 1x; do not
        // otherwise disturb shader-upscale settings made by the running core.
        if (original_shader_lock.load(std::memory_order_acquire)) {
            drawn_screen->flags_ |= shader_lock;
        } else {
            drawn_screen->flags_ &= ~shader_lock;
        }
    }

    // This call is intentionally on the native redraw thread, never the Android UI
    // thread. The normal launcher draw path then derives scale_x/y from the Surface.
    drawn_screen->try_change_display_rescale(driver, static_cast<float>(scale));
}

bool register_redraw_callback(emulator *emu, std::uint64_t generation, screen *guest_screen) {
    if (!emu || !guest_screen) {
        return false;
    }

    std::lock_guard<std::mutex> guard(callback_registration_mutex);
    if (registered_emulator == emu && registered_session_generation == generation
        && registered_screen == guest_screen) {
        return true;
    }

    // Invalidate callbacks belonging to a prior screen/session before installing
    // the new registration. A per-registration id also protects against an old
    // callback already in flight if allocator addresses are reused.
    active_callback_id.store(0, std::memory_order_release);
    original_lock_captured.store(false, std::memory_order_release);
    original_shader_lock.store(false, std::memory_order_release);
    lock_override_active.store(false, std::memory_order_release);

    std::uint64_t callback_id = next_callback_id.fetch_add(1, std::memory_order_acq_rel);
    if (callback_id == 0) {
        callback_id = next_callback_id.fetch_add(1, std::memory_order_acq_rel);
    }

    const auto callback = [emu, generation, guest_screen, callback_id](void *, screen *drawn_screen, bool) {
        apply_render_scale_on_redraw(emu, generation, guest_screen, callback_id, drawn_screen);
    };
    const std::size_t handle = guest_screen->add_screen_redraw_callback(nullptr, callback);
    if (handle == 0) {
        return false;
    }

    registered_emulator = emu;
    registered_session_generation = generation;
    registered_screen = guest_screen;
    active_emulator.store(emu, std::memory_order_release);
    active_session_generation.store(generation, std::memory_order_release);
    active_screen.store(guest_screen, std::memory_order_release);
    active_callback_id.store(callback_id, std::memory_order_release);
    return true;
}

bool acquire_guest_state(emulator *&emu, std::unique_lock<std::recursive_mutex> &lifecycle_guard,
    std::unique_lock<eka2l1::kernel_system> &kernel_guard) {
    emu = state.get();
    if (!emu) {
        return false;
    }

    lifecycle_guard = std::unique_lock<std::recursive_mutex>(emu->debug_mutex, std::try_to_lock);
    if (!lifecycle_guard.owns_lock() || state.get() != emu || !emu->symsys || !emu->winserv) {
        return false;
    }

    eka2l1::kernel_system *kernel = emu->symsys->get_kernel_system();
    if (!kernel) {
        return false;
    }
    kernel_guard = std::unique_lock<eka2l1::kernel_system>(*kernel, std::try_to_lock);
    return kernel_guard.owns_lock();
}

bool current_guest_mode_size(int &width, int &height) {
    emulator *emu = nullptr;
    std::unique_lock<std::recursive_mutex> lifecycle_guard;
    std::unique_lock<eka2l1::kernel_system> kernel_guard;
    if (!acquire_guest_state(emu, lifecycle_guard, kernel_guard)) {
        return false;
    }

    screen *guest_screen = emu->winserv->get_screens();
    const std::uint64_t generation = emu->session_generation;
    if (!guest_screen || !register_redraw_callback(emu, generation, guest_screen)) {
        return false;
    }

    // current_mode()/crr_mode are protected by the kernel lock; screen_mutex alone
    // does not serialize set_screen_mode(). The try-lock above keeps JNI responsive.
    const eka2l1::vec2 size = guest_screen->current_mode().size;
    if (size.x <= 0 || size.y <= 0) {
        return false;
    }

    width = size.x;
    height = size.y;
    return true;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_github_eka2l1_emu_Emulator_setRenderScaleNative(JNIEnv *, jclass, jint scale) {
    if (scale < kMinRenderScale || scale > kMaxRenderScale) {
        return JNI_FALSE;
    }

    // Remember every valid request even if startup has not created the guest
    // screen yet. A later size query will register the redraw callback; the
    // requested scale then applies on the next native redraw.
    requested_render_scale.store(scale, std::memory_order_release);

    emulator *emu = nullptr;
    std::unique_lock<std::recursive_mutex> lifecycle_guard;
    std::unique_lock<eka2l1::kernel_system> kernel_guard;
    if (!acquire_guest_state(emu, lifecycle_guard, kernel_guard)) {
        // The request is accepted and queued; a busy kernel is not an unsupported core.
        return JNI_TRUE;
    }

    screen *guest_screen = emu->winserv->get_screens();
    if (!guest_screen || !register_redraw_callback(emu, emu->session_generation, guest_screen)) {
        return JNI_FALSE;
    }

    // This acknowledges an accepted request, not completion of GPU allocation.
    // The redraw callback applies it away from the Android UI thread.
    return JNI_TRUE;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_github_eka2l1_emu_Emulator_getRenderBufferSizeNative(JNIEnv *env, jclass) {
    int width = 0;
    int height = 0;
    if (!current_guest_mode_size(width, height)) {
        return nullptr;
    }

    const int scale = requested_render_scale.load(std::memory_order_acquire);
    if (scale < kMinRenderScale || scale > kMaxRenderScale
        || width > std::numeric_limits<jint>::max() / scale
        || height > std::numeric_limits<jint>::max() / scale) {
        return nullptr;
    }

    const jint values[2] = {static_cast<jint>(width * scale), static_cast<jint>(height * scale)};
    jintArray result = env->NewIntArray(2);
    if (!result) {
        return nullptr;
    }
    env->SetIntArrayRegion(result, 0, 2, values);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        env->DeleteLocalRef(result);
        return nullptr;
    }
    return result;
}
