// JNI helpers for DroidHand's frame generation preparation:
//  - build the LSFG shader cache from the user's Lossless.dll
//  - pre-generate the NPU parameter file for the flow size
#include <jni.h>
#include <dlfcn.h>
#include <string>
#include <android/log.h>

#include "lsfg/lsfg_dll.h"
#include "npu/lsfg_npu_local.h"
#include "linkerns/android_linker_ns.h"

#define TAG "DhFgPrep"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

extern "C" void* dh_vendor_dlopen(const char* name) {
    static android_namespace_t* ns = nullptr;
    if (!linkernsbypass_load_status()) return nullptr;
    if (!ns) {
        ns = android_create_namespace_escape("dh_vendor", nullptr,
                                             "/vendor/lib64:/vendor/lib:/system/lib64:/system/lib",
                                             ANDROID_NAMESPACE_TYPE_SHARED, nullptr, nullptr);
        if (ns) linkernsbypass_link_namespace_to_default_all_libs(ns);
    }
    if (!ns) return nullptr;
    return linkernsbypass_namespace_dlopen(name, RTLD_NOW, ns);
}

static std::string jstr(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

static void npu_log(void*, const char* line) {
    LOGI("%s", line);
}

extern "C" JNIEXPORT jint JNICALL
Java_app_droidhand_launcher_data_FrameGenNative_nativeBuildCache(
        JNIEnv* env, jobject, jstring dllPath, jstring cachePath, jboolean preferFp16) {
    std::string dll = jstr(env, dllPath);
    std::string cache = jstr(env, cachePath);
    if (dll.empty() || cache.empty()) return -1;
    lsfg::DllStatus st = lsfg::buildCache(dll, cache, preferFp16 == JNI_TRUE);
    LOGI("buildCache: %s", lsfg::statusName(st));
    return (jint)st;
}

extern "C" JNIEXPORT jint JNICALL
Java_app_droidhand_launcher_data_FrameGenNative_nativePrepareNpu(
        JNIEnv* env, jobject, jstring dspDir, jstring paramsDir, jstring dllPath, jint w, jint h) {
    std::string dsp = jstr(env, dspDir);
    std::string params = jstr(env, paramsDir);
    std::string dll = jstr(env, dllPath);
    if (dsp.empty() || params.empty() || dll.empty() || w <= 0 || h <= 0) return -1;
    lsfg_npu_local_config cfg;
    lsfg_npu_local_config_init(&cfg);
    cfg.dsp_dir = dsp.c_str();
    cfg.params_dir = params.c_str();
    cfg.dll_path = dll.c_str();
    cfg.log = npu_log;
    char why[256] = {0};
    int ok = lsfg_npu_local_check_dll(&cfg, why, sizeof(why));
    LOGI("check_dll=%d why=%s", ok, why);
    if (!ok) return -1;
    char report[2048] = {0};
    int r = lsfg_npu_local_selftest(&cfg, (uint32_t)w, (uint32_t)h, 1, 1, 2, report, sizeof(report));
    LOGI("npu prep selftest=%d %s", r, report);
    return r == 0 ? 0 : 1;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_app_droidhand_launcher_data_FrameGenNative_nativeCacheHasLsfg4(
        JNIEnv* env, jobject, jstring cachePath) {
    std::string cache = jstr(env, cachePath);
    if (cache.empty()) return JNI_FALSE;
    return lsfg::cacheHasLsfg4(cache) ? JNI_TRUE : JNI_FALSE;
}
