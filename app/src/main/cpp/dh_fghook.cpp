// Stage 1 prototype: inject LSFG NPU engine into the host's Vulkan device and prepare it.
// Frame insertion is added after this stage is verified.
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <dlfcn.h>
#include <android/log.h>
#include <vulkan/vulkan.h>
#include <memory>
#include <string>
#include <vector>
#include <time.h>
#include <pthread.h>

#include "VkDispatchTable.h"
#include "linkerns/android_linker_ns.h"
#include "lsfg/lsfg_engine.h"
#include "lsfg/lsfg_vkd.h"
#include "lsfg/lsfg_dll.h"
#include "zerofg_backend.hpp"

#define TAG "DHVkHook"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

extern void* dlvsym(void* handle, const char* symbol, const char* version);

static void* (*g_real_dlsym)(void*, const char*);
static void* g_vk_handle;
static PFN_vkGetInstanceProcAddr g_real_vkGIPA;
static PFN_vkGetDeviceProcAddr g_real_vkGDPA;
static PFN_vkCreateInstance g_real_vkCreateInstance;
static PFN_vkCreateDevice g_real_vkCreateDevice;
static PFN_vkCreateSwapchainKHR g_real_vkCreateSwapchainKHR;
static PFN_vkDestroySwapchainKHR g_real_vkDestroySwapchainKHR;
static PFN_vkQueuePresentKHR g_real_vkQueuePresentKHR;
static PFN_vkAcquireNextImageKHR g_real_vkAcquireNextImageKHR;
static PFN_vkGetSwapchainImagesKHR g_real_vkGetSwapchainImagesKHR;

static VkInstance g_instance = VK_NULL_HANDLE;

struct DeviceInfo {
    VkDevice dev = VK_NULL_HANDLE;
    VkPhysicalDevice phys = VK_NULL_HANDLE;
    uint32_t queueFamily = 0;
    bool sync2 = false;
    bool sSIEF = false;
    bool float16 = false;
};
static DeviceInfo g_devices[8];
static int g_deviceCount;
static uint32_t g_instanceApi = VK_API_VERSION_1_0;

static VkDevice g_fgDevice = VK_NULL_HANDLE;
static VkPhysicalDevice g_fgPhys = VK_NULL_HANDLE;
static uint32_t g_fgQueueFamily;
static std::unique_ptr<lsfg::Engine> g_engine;
static std::unique_ptr<ZeroFgBackend> g_zf;
static bool g_useZeroFg;
static bool g_engineTried;
static VkSwapchainKHR g_swapchain = VK_NULL_HANDLE;
static VkExtent2D g_extent{};
static VkFormat g_format = VK_FORMAT_UNDEFINED;
static uint32_t g_swapImageCount;
static int g_presentCount;
static int g_acquireCount;
static uint64_t g_serial;
static VkTable g_table{};
static uint32_t g_fgMult = 2;
static std::vector<VkImage> g_swapImages;
static uint32_t g_swapImagesGot;

struct TargetImage { VkImage image = VK_NULL_HANDLE; VkDeviceMemory mem = VK_NULL_HANDLE; VkImageView view = VK_NULL_HANDLE; };
static TargetImage g_targets[3];
static int g_targetCount;
static VkExtent2D g_targetExtent{};
static VkFormat g_targetFormat = VK_FORMAT_UNDEFINED;
static VkCommandPool g_cmdPool = VK_NULL_HANDLE;
static VkCommandBuffer g_cmd = VK_NULL_HANDLE;
static VkFence g_fence = VK_NULL_HANDLE;
static VkSemaphore g_acqSems[64];
static VkSemaphore g_renSems[64];
static int g_semCursor;
static uint64_t g_fgSerial;
static int g_fgFrames;
static int g_fgShownTotal;
static std::string g_statsPath;
static std::string g_fgBaseDir;
static std::string g_cfgSig;
static int g_cfgPoll;
static std::string g_backend = "lsfg";
static uint32_t g_model = 3;
static bool g_targetMode;
static uint32_t g_targetRate;
static float g_refreshHz = 120.0f;
static struct timespec g_statLast{};
static int g_statLastPresent;
static int g_statLastShown;
static bool g_statInit;

// Tier 1 async submit: wait for our GPU fence + notify the NPU worker (frameDone) off the
// host's present thread, so vkQueuePresentKHR returns without stalling on our commands.
static pthread_mutex_t g_jobMu = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t g_jobCv = PTHREAD_COND_INITIALIZER;
static pthread_t g_jobThread;
static bool g_jobThreadStarted = false;
static bool g_jobActive = false;
static bool g_jobQuit = false;
static VkFence g_jobFence = VK_NULL_HANDLE;

static void* fg_job_main(void*) {
    for (;;) {
        pthread_mutex_lock(&g_jobMu);
        while (!g_jobActive && !g_jobQuit) pthread_cond_wait(&g_jobCv, &g_jobMu);
        if (g_jobQuit && !g_jobActive) {
            pthread_mutex_unlock(&g_jobMu);
            break;
        }
        VkFence fence = g_jobFence;
        pthread_mutex_unlock(&g_jobMu);
        VkResult wr = VK_ERROR_UNKNOWN;
        if (g_table.WaitForFences && fence != VK_NULL_HANDLE && g_fgDevice != VK_NULL_HANDLE)
            wr = g_table.WaitForFences(g_fgDevice, 1, &fence, VK_TRUE, 1000000000ULL);
        if (wr == VK_SUCCESS) {
            if (g_engine) g_engine->frameDone();
        } else {
            LOGW("FG async WaitForFences failed %d", (int)wr);
        }
        pthread_mutex_lock(&g_jobMu);
        g_jobActive = false;
        pthread_cond_broadcast(&g_jobCv);
        pthread_mutex_unlock(&g_jobMu);
    }
    return nullptr;
}

static void fg_wait_prev_job(void) {
    pthread_mutex_lock(&g_jobMu);
    while (g_jobActive) pthread_cond_wait(&g_jobCv, &g_jobMu);
    pthread_mutex_unlock(&g_jobMu);
}

static void fg_enqueue_job(VkFence fence) {
    pthread_mutex_lock(&g_jobMu);
    if (!g_jobThreadStarted) {
        pthread_attr_t attr;
        pthread_attr_init(&attr);
        pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
        if (pthread_create(&g_jobThread, &attr, fg_job_main, nullptr) == 0) g_jobThreadStarted = true;
        pthread_attr_destroy(&attr);
    }
    if (!g_jobThreadStarted) {
        pthread_mutex_unlock(&g_jobMu);
        VkResult wr = VK_ERROR_UNKNOWN;
        if (g_table.WaitForFences && fence != VK_NULL_HANDLE && g_fgDevice != VK_NULL_HANDLE)
            wr = g_table.WaitForFences(g_fgDevice, 1, &fence, VK_TRUE, 300000000ULL);
        if (wr == VK_SUCCESS && g_engine) g_engine->frameDone();
        else LOGW("FG WaitForFences failed %d", (int)wr);
        return;
    }
    g_jobFence = fence;
    g_jobActive = true;
    pthread_cond_broadcast(&g_jobCv);
    pthread_mutex_unlock(&g_jobMu);
}

static void maybeWriteStats(void) {
    if (g_statsPath.empty()) return;
    struct timespec now{};
    clock_gettime(CLOCK_MONOTONIC, &now);
    const int present = __atomic_load_n(&g_presentCount, __ATOMIC_RELAXED);
    const int shown = __atomic_load_n(&g_fgShownTotal, __ATOMIC_RELAXED);
    if (!g_statInit) {
        g_statInit = true;
        g_statLast = now;
        g_statLastPresent = present;
        g_statLastShown = shown;
        return;
    }
    double dt = (double)(now.tv_sec - g_statLast.tv_sec) + (double)(now.tv_nsec - g_statLast.tv_nsec) / 1e9;
    if (dt < 0.5) return;
    double real = (double)(present - g_statLastPresent) / dt;
    double gen = (double)(shown - g_statLastShown) / dt;
    g_statLast = now;
    g_statLastPresent = present;
    g_statLastShown = shown;
    if (g_engine) g_engine->setPresentedRate((float)(real + gen));
    FILE* f = fopen(g_statsPath.c_str(), "w");
    if (f) {
        fprintf(f, "real=%.1f\ngen=%.1f\ntotal=%.1f\n", real, gen, real + gen);
        fclose(f);
    }
}

static void init_real_dlsym(void) {
    if (g_real_dlsym) return;
    void* libdl = dlopen("libdl.so", RTLD_NOW | RTLD_LOCAL);
    if (libdl) g_real_dlsym = (void* (*)(void*, const char*))dlvsym(libdl, "dlsym", "LIBC");
    if (!g_real_dlsym) {
        void* libc = dlopen("libc.so", RTLD_NOW | RTLD_LOCAL);
        if (libc) g_real_dlsym = (void* (*)(void*, const char*))dlvsym(libc, "dlsym", "LIBC");
    }
}

extern "C" void* dh_vendor_dlopen(const char* name) {
    static android_namespace_t* ns = nullptr;
    if (!linkernsbypass_load_status()) return nullptr;
    if (!ns) {
        ns = android_create_namespace_escape("dh_vendor", nullptr,
                                             "/vendor/lib64:/vendor/lib:/system/lib64:/system/lib",
                                             ANDROID_NAMESPACE_TYPE_SHARED, nullptr, nullptr);
        if (ns) linkernsbypass_link_namespace_to_default_all_libs(ns);
        LOGI("dh_vendor namespace=%p", (void*)ns);
    }
    if (!ns) return nullptr;
    void* h = linkernsbypass_namespace_dlopen(name, RTLD_NOW, ns);
    LOGI("dh_vendor_dlopen %s -> %p", name, h);
    return h;
}

__attribute__((constructor)) static void hook_init(void) {
    init_real_dlsym();
    LOGI("loaded pid=%d uid=%d real_dlsym=%p", getpid(), getuid(), (void*)g_real_dlsym);
}

static PFN_vkCreateInstance get_real_CreateInstance(void) {
    if (g_real_vkCreateInstance) return g_real_vkCreateInstance;
    if (g_real_vkGIPA) g_real_vkCreateInstance = (PFN_vkCreateInstance)g_real_vkGIPA(VK_NULL_HANDLE, "vkCreateInstance");
    return g_real_vkCreateInstance;
}

static PFN_vkCreateDevice get_real_CreateDevice(VkInstance instance) {
    if (g_real_vkCreateDevice) return g_real_vkCreateDevice;
    if (g_real_vkGIPA) g_real_vkCreateDevice = (PFN_vkCreateDevice)g_real_vkGIPA(instance, "vkCreateDevice");
    return g_real_vkCreateDevice;
}

static PFN_vkCreateSwapchainKHR get_real_CreateSwapchain(VkDevice device) {
    if (g_real_vkCreateSwapchainKHR) return g_real_vkCreateSwapchainKHR;
    if (g_real_vkGDPA) g_real_vkCreateSwapchainKHR = (PFN_vkCreateSwapchainKHR)g_real_vkGDPA(device, "vkCreateSwapchainKHR");
    return g_real_vkCreateSwapchainKHR;
}

static PFN_vkDestroySwapchainKHR get_real_DestroySwapchain(VkDevice device) {
    if (g_real_vkDestroySwapchainKHR) return g_real_vkDestroySwapchainKHR;
    if (g_real_vkGDPA) g_real_vkDestroySwapchainKHR = (PFN_vkDestroySwapchainKHR)g_real_vkGDPA(device, "vkDestroySwapchainKHR");
    return g_real_vkDestroySwapchainKHR;
}

static PFN_vkQueuePresentKHR get_real_QueuePresent(void) {
    if (g_real_vkQueuePresentKHR) return g_real_vkQueuePresentKHR;
    if (g_vk_handle && g_real_dlsym) g_real_vkQueuePresentKHR = (PFN_vkQueuePresentKHR)g_real_dlsym(g_vk_handle, "vkQueuePresentKHR");
    return g_real_vkQueuePresentKHR;
}

static PFN_vkAcquireNextImageKHR get_real_Acquire(VkDevice device) {
    if (g_real_vkAcquireNextImageKHR) return g_real_vkAcquireNextImageKHR;
    if (g_real_vkGDPA) g_real_vkAcquireNextImageKHR = (PFN_vkAcquireNextImageKHR)g_real_vkGDPA(device, "vkAcquireNextImageKHR");
    return g_real_vkAcquireNextImageKHR;
}

static PFN_vkGetSwapchainImagesKHR get_real_GetSwapchainImages(VkDevice device) {
    if (g_real_vkGetSwapchainImagesKHR) return g_real_vkGetSwapchainImagesKHR;
    if (g_real_vkGDPA) g_real_vkGetSwapchainImagesKHR = (PFN_vkGetSwapchainImagesKHR)g_real_vkGDPA(device, "vkGetSwapchainImagesKHR");
    return g_real_vkGetSwapchainImagesKHR;
}

template <typename T>
static T inst_fn(const char* name) {
    return g_real_vkGIPA ? (T)g_real_vkGIPA(g_instance, name) : nullptr;
}
template <typename T>
static T dev_fn(const char* name) {
    return g_real_vkGDPA ? (T)g_real_vkGDPA(g_fgDevice, name) : nullptr;
}

static bool load_table(void) {
    auto& t = g_table;
    memset(&t, 0, sizeof(t));
#define LI(n) t.n = inst_fn<PFN_vk##n>("vk" #n)
    LI(DestroyInstance); LI(EnumeratePhysicalDevices); LI(GetPhysicalDeviceProperties);
    LI(GetPhysicalDeviceMemoryProperties); LI(GetPhysicalDeviceFeatures2);
    LI(GetPhysicalDeviceFormatProperties); LI(GetPhysicalDeviceImageFormatProperties);
    LI(GetPhysicalDeviceQueueFamilyProperties); LI(GetPhysicalDeviceSurfaceCapabilitiesKHR);
    LI(GetPhysicalDeviceSurfaceFormatsKHR); LI(GetPhysicalDeviceSurfacePresentModesKHR);
    LI(GetPhysicalDeviceSurfaceSupportKHR); LI(CreateDevice); LI(DestroySurfaceKHR);
    LI(CreateAndroidSurfaceKHR); LI(GetDeviceProcAddr);
#undef LI
#define LD(n) t.n = dev_fn<PFN_vk##n>("vk" #n)
    LD(DestroyDevice); LD(GetDeviceQueue); LD(DeviceWaitIdle); LD(CreateSwapchainKHR);
    LD(DestroySwapchainKHR); LD(GetSwapchainImagesKHR); LD(AcquireNextImageKHR);
    LD(QueuePresentKHR); LD(QueueSubmit); LD(CreateQueryPool); LD(DestroyQueryPool);
    LD(CmdResetQueryPool); LD(CmdWriteTimestamp); LD(GetQueryPoolResults);
    LD(CreateRenderPass); LD(DestroyRenderPass); LD(CreateFramebuffer); LD(DestroyFramebuffer);
    LD(CreateImageView); LD(DestroyImageView); LD(CreateImage); LD(DestroyImage);
    LD(CreateBuffer); LD(DestroyBuffer); LD(AllocateMemory); LD(FreeMemory); LD(MapMemory);
    LD(FlushMappedMemoryRanges); LD(BindBufferMemory); LD(BindImageMemory);
    LD(GetBufferMemoryRequirements); LD(GetImageMemoryRequirements); LD(GetImageSubresourceLayout);
    LD(CreateDescriptorSetLayout); LD(DestroyDescriptorSetLayout); LD(CreateDescriptorPool);
    LD(DestroyDescriptorPool); LD(AllocateDescriptorSets); LD(FreeDescriptorSets);
    LD(UpdateDescriptorSets); LD(CreatePipelineLayout); LD(DestroyPipelineLayout);
    LD(CreateShaderModule); LD(DestroyShaderModule); LD(CreateGraphicsPipelines);
    LD(DestroyPipeline); LD(CreateCommandPool); LD(DestroyCommandPool);
    LD(AllocateCommandBuffers); LD(FreeCommandBuffers); LD(BeginCommandBuffer);
    LD(EndCommandBuffer); LD(ResetCommandBuffer); LD(CmdBeginRenderPass); LD(CmdEndRenderPass);
    LD(CmdBindPipeline); LD(CmdBindDescriptorSets); LD(CmdDraw); LD(CmdPushConstants);
    LD(CmdSetViewport); LD(CmdSetScissor); LD(CmdPipelineBarrier); LD(CmdCopyImage);
    LD(CmdBlitImage); LD(CmdDispatch); LD(CreateComputePipelines); LD(UnmapMemory);
    LD(CmdClearColorImage); LD(ResetDescriptorPool); LD(CmdCopyBufferToImage);
    LD(CmdCopyImageToBuffer); LD(CreateSampler); LD(DestroySampler); LD(CreateSemaphore);
    LD(DestroySemaphore); LD(CreateFence); LD(DestroyFence); LD(WaitForFences);
    LD(ResetFences); LD(GetFenceStatus); LD(GetAndroidHardwareBufferPropertiesANDROID);
    LD(GetMemoryFdPropertiesKHR);
#undef LD
    t.CreateInstance = g_real_vkCreateInstance;
    t.GetDeviceProcAddr = g_real_vkGDPA;
    return true;
}

static uint32_t env_uint(const char* name, uint32_t def) {
    const char* v = getenv(name);
    if (!v || !*v) return def;
    return (uint32_t)strtoul(v, nullptr, 10);
}
static float env_float(const char* name, float def) {
    const char* v = getenv(name);
    if (!v || !*v) return def;
    return strtof(v, nullptr);
}

static std::string readFgTextFile(const std::string& path) {
    std::string out;
    if (FILE* f = fopen(path.c_str(), "rb")) {
        char buf[1024];
        size_t n;
        while ((n = fread(buf, 1, sizeof(buf), f)) > 0) out.append(buf, n);
        fclose(f);
    }
    return out;
}

static void init_engine(VkDevice device, VkPhysicalDevice phys, uint32_t queueFamily) {
    if (g_engineTried) return;
    g_engineTried = true;
    g_fgDevice = device;
    g_fgPhys = phys;
    g_fgQueueFamily = queueFamily;
    const char* dir = getenv("DH_FG_DIR");
    if (!dir || !*dir) {
        LOGW("DH_FG_DIR not set; frame generation disabled");
        return;
    }
    std::string base(dir);
    g_fgBaseDir = base;
    g_statsPath = base + "/stats";
    std::string cache = base + "/shaders.cache";
    std::string dspDir = base + "/npu";
    std::string paramsDir = base + "/npu/params";
    const bool npu = env_uint("DH_FG_NPU", 1) != 0;
    g_fgMult = env_uint("DH_FG_MULT", 2);
    g_targetMode = false;
    g_targetRate = 0;
    float flow = env_float("DH_FG_FLOW", 0.8f);
    bool hudHold = true;
    if (FILE* cf = fopen((base + "/config").c_str(), "r")) {
        char line[128];
        while (fgets(line, sizeof(line), cf)) {
            if (strncmp(line, "mode=", 5) == 0) g_targetMode = strncmp(line + 5, "target", 6) == 0;
            else if (strncmp(line, "target=", 7) == 0) g_targetRate = (uint32_t)strtoul(line + 7, nullptr, 10);
            else if (strncmp(line, "mult=", 5) == 0) g_fgMult = (uint32_t)strtoul(line + 5, nullptr, 10);
            else if (strncmp(line, "flow=", 5) == 0) flow = strtof(line + 5, nullptr);
            else if (strncmp(line, "refresh=", 8) == 0) g_refreshHz = strtof(line + 8, nullptr);
            else if (strncmp(line, "hud=", 4) == 0) hudHold = atoi(line + 4) != 0;
            else if (strncmp(line, "model=", 6) == 0) g_model = (uint32_t)strtoul(line + 6, nullptr, 10);
            else if (strncmp(line, "backend=", 8) == 0) {
                std::string b(line + 8);
                while (!b.empty() && (b.back() == '\n' || b.back() == '\r' || b.back() == ' ')) b.pop_back();
                if (!b.empty()) g_backend = b;
            }
        }
        fclose(cf);
    }
    g_cfgSig = readFgTextFile(base + "/config");
    if (g_targetMode && g_targetRate == 0) g_targetRate = 60;
    if (!(flow > 0.0f)) flow = 0.8f;
    if (!(g_refreshHz >= 30.0f && g_refreshHz <= 240.0f)) g_refreshHz = 120.0f;
    const uint32_t mult = g_fgMult;

    if (!load_table()) return;
    if (!::lsfgVkdInit(g_table)) {
        LOGE("lsfgVkdInit failed");
        return;
    }
    g_useZeroFg = false;
    if (g_backend == "zerofg") {
        const DeviceInfo* di = nullptr;
        for (int i = 0; i < g_deviceCount; i++) {
            if (g_devices[i].dev == device) { di = &g_devices[i]; break; }
        }
        zerofg::Capabilities caps{};
        VkPhysicalDeviceProperties props{};
        if (g_table.GetPhysicalDeviceProperties) g_table.GetPhysicalDeviceProperties(phys, &props);
        const uint32_t physApi = props.apiVersion ? props.apiVersion : g_instanceApi;
        caps.effective_api_version = (g_instanceApi < physApi) ? g_instanceApi : physApi;
        caps.synchronization2_enabled = di && di->sync2;
        caps.shader_storage_image_extended_formats_enabled = di && di->sSIEF;
        caps.shader_float16_enabled = di && di->float16;
        VkPhysicalDeviceVulkan12Features f12{};
        f12.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES;
        VkPhysicalDeviceFeatures2 f2{};
        f2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
        f2.pNext = &f12;
        if (g_table.GetPhysicalDeviceFeatures2) g_table.GetPhysicalDeviceFeatures2(phys, &f2);
        caps.shader_float16_supported = f12.shaderFloat16 == VK_TRUE;
        caps.shader_int8_supported = f12.shaderInt8 == VK_TRUE;
        auto getProps2 = inst_fn<PFN_vkGetPhysicalDeviceProperties2>("vkGetPhysicalDeviceProperties2");
        if (getProps2) {
            VkPhysicalDeviceSubgroupProperties sg{};
            sg.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_PROPERTIES;
            VkPhysicalDeviceProperties2 p2{};
            p2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
            p2.pNext = &sg;
            getProps2(phys, &p2);
            caps.subgroup_size = sg.subgroupSize;
            caps.subgroup_supported_stages = sg.supportedStages;
            caps.subgroup_supported_operations = sg.supportedOperations;
            LOGI("subgroup size=%u stages=0x%x ops=0x%x", sg.subgroupSize,
                 (unsigned)sg.supportedStages, (unsigned)sg.supportedOperations);
        } else {
            LOGW("vkGetPhysicalDeviceProperties2 unavailable");
        }
        g_zf = std::make_unique<ZeroFgBackend>();
        bool zok = g_zf->init(g_instance, phys, device, g_real_vkGIPA, caps, mult,
                              g_targetMode ? g_targetRate : 0u, g_refreshHz);
        LOGI("zerofg init=%d valid=%d npuReq=%d dir=%s mult=%u target=%u flow=%.2f backend=%s",
             zok, g_zf->valid(), npu, base.c_str(), mult, g_targetMode ? g_targetRate : 0u, flow,
             g_backend.c_str());
        if (zok) {
            g_useZeroFg = true;
            return;
        }
        LOGW("zerofg backend unavailable; falling back to lsfg");
        g_zf.reset();
    }
    g_engine = std::make_unique<lsfg::Engine>();
    g_engine->configureNpu(npu, dspDir.c_str(), paramsDir.c_str());
    bool ok = g_engine->init(device, phys, cache, lsfg::kSpirv16);
    LOGI("engine init=%d valid=%d npuReq=%d dir=%s mult=%u target=%u flow=%.2f backend=%s model=%u",
         ok, g_engine->valid(), npu, base.c_str(), mult, g_targetMode ? g_targetRate : 0u, flow,
         g_backend.c_str(), g_model);
    if (!ok) return;
    uint32_t model = g_model == 4 ? 4u : 3u;
    if (model == 4 && !g_engine->hasLsfg4()) {
        LOGW("LSFG 4 shaders not in Lossless.dll/cache; using LSFG 3.1 + NPU");
        model = 3;
    }
    g_engine->configure(mult, g_targetMode ? g_targetRate : 0, flow, g_refreshHz,
                        model == 4 ? lsfg::kModelLsfg4 : lsfg::kModelLsfg31);
    g_engine->npu().setHudHold(hudHold);
    LOGI("hud hold=%d refresh=%.2f", hudHold ? 1 : 0, (double)g_refreshHz);
}


static uint32_t find_mem_type(uint32_t bits, VkMemoryPropertyFlags wanted) {
    VkPhysicalDeviceMemoryProperties mp{};
    g_table.GetPhysicalDeviceMemoryProperties(g_fgPhys, &mp);
    for (uint32_t i = 0; i < mp.memoryTypeCount; i++) {
        if ((bits & (1u << i)) && (mp.memoryTypes[i].propertyFlags & wanted) == wanted) return i;
    }
    for (uint32_t i = 0; i < mp.memoryTypeCount; i++) if (bits & (1u << i)) return i;
    return UINT32_MAX;
}

static void destroy_targets(void) {
    fg_wait_prev_job();
    if (!g_fgDevice) return;
    for (int i = 0; i < 3; i++) {
        if (g_targets[i].view) g_table.DestroyImageView(g_fgDevice, g_targets[i].view, nullptr);
        if (g_targets[i].image) g_table.DestroyImage(g_fgDevice, g_targets[i].image, nullptr);
        if (g_targets[i].mem) g_table.FreeMemory(g_fgDevice, g_targets[i].mem, nullptr);
        g_targets[i] = TargetImage{};
    }
    g_targetCount = 0;
    g_targetExtent = {};
    g_targetFormat = VK_FORMAT_UNDEFINED;
}

static bool create_targets(VkExtent2D extent, VkFormat format) {
    if (g_targetCount && g_targetExtent.width == extent.width && g_targetExtent.height == extent.height && g_targetFormat == format)
        return true;
    destroy_targets();
    for (int i = 0; i < 3; i++) {
        TargetImage t{};
        VkImageCreateInfo ci{};
        ci.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
        ci.imageType = VK_IMAGE_TYPE_2D;
        ci.format = format;
        ci.extent = {extent.width, extent.height, 1};
        ci.mipLevels = 1;
        ci.arrayLayers = 1;
        ci.samples = VK_SAMPLE_COUNT_1_BIT;
        ci.tiling = VK_IMAGE_TILING_OPTIMAL;
        ci.usage = VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT |
                   VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        ci.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (g_table.CreateImage(g_fgDevice, &ci, nullptr, &t.image) != VK_SUCCESS) { LOGE("target CreateImage failed"); destroy_targets(); return false; }
        VkMemoryRequirements req{};
        g_table.GetImageMemoryRequirements(g_fgDevice, t.image, &req);
        VkMemoryAllocateInfo ai{};
        ai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        ai.allocationSize = req.size;
        ai.memoryTypeIndex = find_mem_type(req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (ai.memoryTypeIndex == UINT32_MAX || g_table.AllocateMemory(g_fgDevice, &ai, nullptr, &t.mem) != VK_SUCCESS ||
            g_table.BindImageMemory(g_fgDevice, t.image, t.mem, 0) != VK_SUCCESS) {
            LOGE("target memory failed");
            if (t.mem) g_table.FreeMemory(g_fgDevice, t.mem, nullptr);
            if (t.image) g_table.DestroyImage(g_fgDevice, t.image, nullptr);
            destroy_targets();
            return false;
        }
        VkImageViewCreateInfo vi{};
        vi.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
        vi.image = t.image;
        vi.viewType = VK_IMAGE_VIEW_TYPE_2D;
        vi.format = format;
        vi.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
        vi.subresourceRange.levelCount = 1;
        vi.subresourceRange.layerCount = 1;
        if (g_table.CreateImageView(g_fgDevice, &vi, nullptr, &t.view) != VK_SUCCESS) {
            if (t.mem) g_table.FreeMemory(g_fgDevice, t.mem, nullptr);
            if (t.image) g_table.DestroyImage(g_fgDevice, t.image, nullptr);
            destroy_targets();
            return false;
        }
        g_targets[i] = t;
        g_targetCount = i + 1;
    }
    g_targetExtent = extent;
    g_targetFormat = format;
    LOGI("targets created %ux%u fmt=%d", extent.width, extent.height, (int)format);
    return true;
}

static bool ensure_resources(void) {
    if (!g_fgDevice || !g_table.CreateCommandPool) return false;
    if (!g_cmdPool) {
        VkCommandPoolCreateInfo ci{};
        ci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        ci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        ci.queueFamilyIndex = g_fgQueueFamily;
        if (g_table.CreateCommandPool(g_fgDevice, &ci, nullptr, &g_cmdPool) != VK_SUCCESS) { LOGE("CreateCommandPool failed"); return false; }
        VkCommandBufferAllocateInfo ai{};
        ai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        ai.commandPool = g_cmdPool;
        ai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        ai.commandBufferCount = 1;
        if (g_table.AllocateCommandBuffers(g_fgDevice, &ai, &g_cmd) != VK_SUCCESS) { LOGE("AllocateCommandBuffers failed"); return false; }
        VkFenceCreateInfo fi{};
        fi.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        if (g_table.CreateFence(g_fgDevice, &fi, nullptr, &g_fence) != VK_SUCCESS) { LOGE("CreateFence failed"); return false; }
        VkSemaphoreCreateInfo si{};
        si.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        for (int i = 0; i < 64; i++) {
            if (g_table.CreateSemaphore(g_fgDevice, &si, nullptr, &g_acqSems[i]) != VK_SUCCESS ||
                g_table.CreateSemaphore(g_fgDevice, &si, nullptr, &g_renSems[i]) != VK_SUCCESS) {
                LOGE("CreateSemaphore failed"); return false;
            }
        }
        LOGI("command pool/fence/semaphores ready");
    }
    return true;
}

static VkImageMemoryBarrier make_bar(VkImage image, VkImageLayout oldL, VkImageLayout newL,
                                     VkAccessFlags srcA, VkAccessFlags dstA,
                                     VkPipelineStageFlags srcS, VkPipelineStageFlags dstS) {
    VkImageMemoryBarrier b{};
    b.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    b.srcAccessMask = srcA; b.dstAccessMask = dstA;
    b.oldLayout = oldL; b.newLayout = newL;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = image;
    b.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    b.subresourceRange.levelCount = 1;
    b.subresourceRange.layerCount = 1;
    b.srcAccessMask = srcA; b.dstAccessMask = dstA;
    (void)srcS; (void)dstS;
    return b;
}

static void cmd_barrier(VkCommandBuffer cmd, VkImageMemoryBarrier b,
                        VkPipelineStageFlags srcS, VkPipelineStageFlags dstS) {
    g_table.CmdPipelineBarrier(cmd, srcS, dstS, 0, 0, nullptr, 0, nullptr, 1, &b);
}

static void prepare_engine(uint32_t w, uint32_t h, VkFormat format) {
    fg_wait_prev_job();
    if (g_useZeroFg && g_zf) {
        const bool ok = g_zf->prepare(w, h, format);
        LOGI("zerofg prepare %ux%u fmt=%d valid=%d", w, h, (int)format, ok ? 1 : 0);
        if (ok) {
            if (!ensure_resources()) LOGE("resources not ready");
            if (!create_targets(g_extent, g_format)) LOGE("targets not ready");
        }
        return;
    }
    if (!g_engine) return;
    if (!g_engine->needsRebuild(w, h, format) && g_engine->valid()) {
        g_engine->prepare(w, h, format);
    } else {
        g_engine->prepare(w, h, format);
    }
    LOGI("engine prepare %ux%u fmt=%d valid=%d npuActive=%d", w, h, (int)format,
         g_engine->valid(), g_engine->npuActive());
    if (g_engine->valid() && (g_engine->npuActive() || g_engine->lsfg4Active())) {
        if (!ensure_resources()) LOGE("resources not ready");
        if (!create_targets(g_extent, g_format)) LOGE("targets not ready");
    }
}

// 局内热重载：/data/local/tmp/dhfg/config 变化（快速设置/设置页切换插帧模式或引擎）时重配并重建引擎。
static void maybeReloadConfig() {
    if (g_fgBaseDir.empty() || !g_engine || g_useZeroFg) return;
    if ((g_cfgPoll++ % 20) != 0) return;
    const std::string txt = readFgTextFile(g_fgBaseDir + "/config");
    if (txt.empty() || txt == g_cfgSig) return;
    bool targetMode = false, hudHold = true;
    uint32_t mult = g_fgMult, targetRate = 0, model = g_model;
    float flow = 0.8f, refresh = g_refreshHz;
    size_t pos = 0;
    while (pos < txt.size()) {
        size_t end = txt.find('\n', pos);
        if (end == std::string::npos) end = txt.size();
        std::string line = txt.substr(pos, end - pos);
        while (!line.empty() && (line.back() == '\r' || line.back() == ' ')) line.pop_back();
        if (line.rfind("mode=", 0) == 0) targetMode = line.compare(5, 6, "target") == 0;
        else if (line.rfind("target=", 0) == 0) targetRate = (uint32_t)strtoul(line.c_str() + 7, nullptr, 10);
        else if (line.rfind("mult=", 0) == 0) mult = (uint32_t)strtoul(line.c_str() + 5, nullptr, 10);
        else if (line.rfind("flow=", 0) == 0) flow = strtof(line.c_str() + 5, nullptr);
        else if (line.rfind("refresh=", 0) == 0) refresh = strtof(line.c_str() + 8, nullptr);
        else if (line.rfind("hud=", 0) == 0) hudHold = atoi(line.c_str() + 4) != 0;
        else if (line.rfind("model=", 0) == 0) model = (uint32_t)strtoul(line.c_str() + 6, nullptr, 10);
        pos = end + 1;
    }
    if (targetMode && targetRate == 0) targetRate = 60;
    if (!(flow > 0.0f)) flow = 0.8f;
    if (!(refresh >= 30.0f && refresh <= 240.0f)) refresh = g_refreshHz;
    if (model != 4) model = 3;
    if (model == 4 && !g_engine->hasLsfg4()) {
        LOGW("config reload: LSFG 4 shaders unavailable; using LSFG 3.1 + NPU");
        model = 3;
    }
    g_targetMode = targetMode;
    g_targetRate = targetRate;
    g_fgMult = mult;
    g_refreshHz = refresh;
    g_model = model;
    g_engine->configure(mult, targetMode ? targetRate : 0, flow, refresh,
                        model == 4 ? lsfg::kModelLsfg4 : lsfg::kModelLsfg31);
    g_engine->npu().setHudHold(hudHold);
    g_cfgSig = txt;
    LOGI("config reloaded mode=%s mult=%u target=%u flow=%.4f refresh=%.1f model=%u hud=%d",
         targetMode ? "target" : "fixed", mult, targetRate, (double)flow, (double)refresh, model,
         hudHold ? 1 : 0);
    if (!(!g_targetMode && g_fgMult <= 1) &&
        g_extent.width && g_extent.height && g_format != VK_FORMAT_UNDEFINED) {
        prepare_engine(g_extent.width, g_extent.height, g_format);
    }
}

static VKAPI_ATTR VkResult VKAPI_CALL hook_vkCreateInstance(
        const VkInstanceCreateInfo* ci, const VkAllocationCallbacks* alloc, VkInstance* instance) {
    PFN_vkCreateInstance real = get_real_CreateInstance();
    if (!real) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult r = real(ci, alloc, instance);
    if (r == VK_SUCCESS && instance) g_instance = *instance;
    if (g_instanceApi == VK_API_VERSION_1_0) {
        g_instanceApi = (ci && ci->pApplicationInfo && ci->pApplicationInfo->apiVersion)
                            ? ci->pApplicationInfo->apiVersion
                            : VK_API_VERSION_1_0;
    }
    const uint32_t appApi = (ci && ci->pApplicationInfo) ? ci->pApplicationInfo->apiVersion : 0;
    LOGI("vkCreateInstance -> %d instance=%p api=%u.%u.%u appApi=%u.%u.%u", (int)r,
         instance ? (void*)*instance : NULL,
         (unsigned)VK_VERSION_MAJOR(appApi), (unsigned)VK_VERSION_MINOR(appApi), (unsigned)VK_VERSION_PATCH(appApi),
         ci && ci->pApplicationInfo ? (unsigned)VK_VERSION_MAJOR(ci->pApplicationInfo->apiVersion) : 0u,
         ci && ci->pApplicationInfo ? (unsigned)VK_VERSION_MINOR(ci->pApplicationInfo->apiVersion) : 0u,
         ci && ci->pApplicationInfo ? (unsigned)VK_VERSION_PATCH(ci->pApplicationInfo->apiVersion) : 0u);
    return r;
}

static VKAPI_ATTR VkResult VKAPI_CALL hook_vkCreateDevice(
        VkPhysicalDevice phys, const VkDeviceCreateInfo* ci, const VkAllocationCallbacks* alloc, VkDevice* device) {
    PFN_vkCreateDevice real = get_real_CreateDevice(g_instance);
    if (!real) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult r = real(phys, ci, alloc, device);
    uint32_t qf = 0;
    if (ci && ci->queueCreateInfoCount > 0) qf = ci->pQueueCreateInfos[0].queueFamilyIndex;
    if (g_real_vkGIPA && g_instance) {
        VkPhysicalDeviceProperties props{};
        auto getProps = (PFN_vkGetPhysicalDeviceProperties)g_real_vkGIPA(g_instance, "vkGetPhysicalDeviceProperties");
        if (getProps) {
            getProps(phys, &props);
            VkPhysicalDeviceVulkan13Features f13{};
            f13.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES;
            VkPhysicalDeviceFeatures2 f2{};
            f2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
            f2.pNext = &f13;
            auto getFeat = (PFN_vkGetPhysicalDeviceFeatures2)g_real_vkGIPA(g_instance, "vkGetPhysicalDeviceFeatures2");
            bool sync2 = false;
            if (getFeat) { getFeat(phys, &f2); sync2 = f13.synchronization2 == VK_TRUE; }
            LOGI("phys api=%u.%u.%u sync2=%d storageImgExt=%d pEnabled=%p",
                 (unsigned)VK_VERSION_MAJOR(props.apiVersion), (unsigned)VK_VERSION_MINOR(props.apiVersion),
                 (unsigned)VK_VERSION_PATCH(props.apiVersion), sync2 ? 1 : 0,
                 f2.features.shaderStorageImageExtendedFormats == VK_TRUE ? 1 : 0,
                 ci ? (void*)ci->pEnabledFeatures : nullptr);
        }
    }
    bool sync2 = false, sSIEF = false, f16 = false;
    if (ci) {
        if (ci->pEnabledFeatures) sSIEF = ci->pEnabledFeatures->shaderStorageImageExtendedFormats == VK_TRUE;
        for (const VkBaseInStructure* p = (const VkBaseInStructure*)ci->pNext; p; p = p->pNext) {
            if (p->sType == VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2) {
                const auto* f = (const VkPhysicalDeviceFeatures2*)p;
                sSIEF = sSIEF || f->features.shaderStorageImageExtendedFormats == VK_TRUE;
            } else if (p->sType == VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES) {
                const auto* f = (const VkPhysicalDeviceVulkan13Features*)p;
                sync2 = sync2 || f->synchronization2 == VK_TRUE;
            } else if (p->sType == VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SYNCHRONIZATION_2_FEATURES) {
                const auto* f = (const VkPhysicalDeviceSynchronization2Features*)p;
                sync2 = sync2 || f->synchronization2 == VK_TRUE;
            } else if (p->sType == VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES) {
                const auto* f = (const VkPhysicalDeviceVulkan12Features*)p;
                f16 = f16 || f->shaderFloat16 == VK_TRUE;
            }
        }
    }
    LOGI("vkCreateDevice -> %d device=%p qfam=%u sync2=%d sSIEF=%d f16=%d",
         (int)r, device ? (void*)*device : NULL, qf, sync2 ? 1 : 0, sSIEF ? 1 : 0, f16 ? 1 : 0);
    if (r == VK_SUCCESS && device && g_deviceCount < 8) {
        g_devices[g_deviceCount++] = DeviceInfo{*device, phys, qf, sync2, sSIEF, f16};
    }
    return r;
}

static VKAPI_ATTR VkResult VKAPI_CALL hook_vkCreateSwapchainKHR(
        VkDevice device, const VkSwapchainCreateInfoKHR* ci, const VkAllocationCallbacks* alloc, VkSwapchainKHR* sc) {
    PFN_vkCreateSwapchainKHR real = get_real_CreateSwapchain(device);
    if (!real) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult r = real(device, ci, alloc, sc);
    LOGI("vkCreateSwapchainKHR -> %d sc=%p %ux%u fmt=%d images=%u mode=%d pre=%d",
         (int)r, sc ? (void*)*sc : NULL,
         ci ? ci->imageExtent.width : 0, ci ? ci->imageExtent.height : 0,
         ci ? (int)ci->imageFormat : 0, ci ? ci->minImageCount : 0,
         ci ? (int)ci->presentMode : 0, ci ? (int)ci->preTransform : 0);
    if (r == VK_SUCCESS && sc && ci) {
        g_swapchain = *sc;
        g_extent = ci->imageExtent;
        g_format = ci->imageFormat;
        VkPhysicalDevice phys = VK_NULL_HANDLE;
        uint32_t qf = 0;
        for (int i = 0; i < g_deviceCount; i++) {
            if (g_devices[i].dev == device) { phys = g_devices[i].phys; qf = g_devices[i].queueFamily; break; }
        }
        if (!phys) LOGW("device not in map");
        if (g_real_vkGIPA && g_instance && ci->surface) {
            auto getCaps = (PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR)g_real_vkGIPA(
                g_instance, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
            if (getCaps && phys) {
                VkSurfaceCapabilitiesKHR caps{};
                if (getCaps(phys, ci->surface, &caps) == VK_SUCCESS)
                    LOGI("swapchain usage=0x%x supportedUsage=0x%x composite=%u/%u",
                         (unsigned)ci->imageUsage, (unsigned)caps.supportedUsageFlags,
                         (unsigned)caps.minImageCount, (unsigned)caps.maxImageCount);
            }
        }
        init_engine(device, phys, qf);
        // 关闭态（mult=1 且非 target）只预加载 hook 透传，不初始化引擎/目标图；局内切到开启时再懒准备。
        const bool fgOff = !g_targetMode && g_fgMult <= 1;
        if (g_useZeroFg || (g_engine && !fgOff)) prepare_engine(g_extent.width, g_extent.height, g_format);
        auto getImgs = get_real_GetSwapchainImages(device);
        g_swapImagesGot = 0;
        g_swapImages.clear();
        if (getImgs) {
            uint32_t n = 0;
            if (getImgs(device, *sc, &n, nullptr) == VK_SUCCESS && n > 0) {
                g_swapImageCount = n;
                g_swapImages.assign(n, VK_NULL_HANDLE);
                uint32_t got = n;
                VkResult gr = getImgs(device, *sc, &got, g_swapImages.data());
                if (gr == VK_SUCCESS || gr == VK_INCOMPLETE) {
                    if (got > n) got = n;
                    g_swapImagesGot = got;
                } else {
                    g_swapImages.clear();
                }
            } else {
                g_swapImageCount = 0;
            }
            LOGI("swapchain actual images=%u got=%u", g_swapImageCount, g_swapImagesGot);
        }
    }
    return r;
}

static VKAPI_ATTR void VKAPI_CALL hook_vkDestroySwapchainKHR(VkDevice device, VkSwapchainKHR sc, const VkAllocationCallbacks* alloc) {
    LOGI("vkDestroySwapchainKHR sc=%p", (void*)sc);
    fg_wait_prev_job();
    if (sc == g_swapchain) {
        g_swapchain = VK_NULL_HANDLE;
        g_swapImageCount = 0;
        g_swapImagesGot = 0;
        g_swapImages.clear();
    }
    PFN_vkDestroySwapchainKHR real = get_real_DestroySwapchain(device);
    if (real) real(device, sc, alloc);
}

static VKAPI_ATTR VkResult VKAPI_CALL hook_vkQueuePresentKHR(VkQueue queue, const VkPresentInfoKHR* pi) {
    fg_wait_prev_job();
    maybeReloadConfig();
    int n = __atomic_add_fetch(&g_presentCount, 1, __ATOMIC_RELAXED);
    maybeWriteStats();
    PFN_vkQueuePresentKHR realPresent = get_real_QueuePresent();
    if (!realPresent) return VK_ERROR_OUT_OF_DATE_KHR;

    // 关闭态（预加载透传）：不生成帧、不提交额外命令，直接 present（stats 仍刷新，供继续游戏探测 hook 存活）。
    if (!g_targetMode && g_fgMult <= 1) {
        if (n <= 5 || (n % 300) == 0) LOGI("present #%d off passthrough", n);
        return realPresent(queue, pi);
    }

    const bool backendReady = g_useZeroFg
        ? (g_zf != nullptr && g_zf->valid())
        : (g_engine && g_engine->valid() && (g_engine->npuActive() || g_engine->lsfg4Active()));
    const bool canFg = backendReady && g_targetCount >= 1 && g_cmdPool != VK_NULL_HANDLE && pi &&
                       pi->swapchainCount == 1 && pi->pSwapchains && pi->pImageIndices &&
                       pi->pSwapchains[0] == g_swapchain && g_swapImagesGot >= 2 &&
                       pi->waitSemaphoreCount <= 8;
    if (!canFg) {
        if (n <= 5 || (n % 300) == 0)
            LOGI("present #%d passthrough backend=%s engine=%d npu=%d zf=%d", n,
                 g_useZeroFg ? "zerofg" : "lsfg",
                 g_engine ? (int)g_engine->valid() : 0,
                 (g_engine && g_engine->npuActive()) ? 1 : 0,
                 (g_zf && g_zf->valid()) ? 1 : 0);
        return realPresent(queue, pi);
    }

    VkDevice dev = g_fgDevice;
    const uint32_t hostIdx = pi->pImageIndices[0];
    if (hostIdx >= g_swapImagesGot || hostIdx >= g_swapImages.size()) return realPresent(queue, pi);
    const uint32_t capacity = g_useZeroFg ? 1u
                                          : (g_targetMode ? 2u : (g_fgMult >= 3 ? 2u : 1u));
    const uint64_t serial = g_fgSerial++;
    const uint32_t planned = g_useZeroFg ? g_zf->plan(capacity, serial)
                                         : g_engine->plan(capacity, serial);

    VkCommandBuffer cmd = g_cmd;
    g_table.ResetCommandBuffer(cmd, 0);
    VkCommandBufferBeginInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    if (g_table.BeginCommandBuffer(cmd, &bi) != VK_SUCCESS) {
        LOGW("BeginCommandBuffer failed");
        return realPresent(queue, pi);
    }

    VkImage hostImg = g_swapImages[hostIdx];
    // Host image: PRESENT_SRC -> GENERAL for the engine.
    cmd_barrier(cmd, make_bar(hostImg, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR, VK_IMAGE_LAYOUT_GENERAL,
                              0, VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT,
                              VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT),
                VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);

    VkImage tgtImgs[3]; VkImageView tgtViews[3];
    for (int i = 0; i < 3; i++) { tgtImgs[i] = g_targets[i].image; tgtViews[i] = g_targets[i].view; }
    uint32_t shown = 0;
    if (g_useZeroFg) {
        shown = g_zf->frame(cmd, hostImg, planned, tgtImgs, tgtViews, capacity, serial);
    } else if (g_engine->npuActive()) {
        shown = g_engine->npuFrame(cmd, hostImg, planned, tgtImgs, tgtViews, capacity, serial);
    } else if (g_engine->lsfg4Active()) {
        g_engine->process(cmd, hostImg, g_extent.width, g_extent.height, planned);
        for (uint32_t g = 0; g < planned && g < capacity && g < 3; g++) {
            if (!g_engine->generateInto(cmd, g, g, tgtImgs[g], tgtViews[g],
                                        g_extent.width, g_extent.height))
                break;
            shown++;
        }
    }
    if (shown > capacity) shown = capacity;

    // Acquire exactly the extra swapchain images we will use for generated frames.
    PFN_vkAcquireNextImageKHR realAcq = get_real_Acquire(dev);
    uint32_t extraIdx[3] = {0, 0, 0};
    VkSemaphore acqSem[3] = {VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE};
    uint32_t acquired = 0;
    int semBase = g_semCursor;
    g_semCursor = (g_semCursor + 8) % 64;
    if (realAcq && shown > 0) {
        for (uint32_t i = 0; i < shown && i < 3; i++) {
            VkSemaphore sem = g_acqSems[(semBase + i) % 64];
            VkResult ar = realAcq(dev, g_swapchain, 0, sem, VK_NULL_HANDLE, &extraIdx[i]);
            // VK_SUBOPTIMAL_KHR 也是成功：image 已获取、semaphore 已发出信号，必须继续消费。
            if (ar != VK_SUCCESS && ar != VK_SUBOPTIMAL_KHR) break;
            acqSem[i] = sem;
            acquired++;
        }
        if (acquired < shown) shown = acquired;
    } else if (shown > 0) {
        shown = 0;
    }

    // Copy generated targets to extra swapchain images (same extent/format: copy is cheaper than blit).
    const bool sameSizeFmt = g_targetExtent.width == g_extent.width &&
                             g_targetExtent.height == g_extent.height &&
                             g_targetFormat == g_format && g_table.CmdCopyImage != nullptr;
    for (uint32_t g = 0; g < shown; g++) {
        if (extraIdx[g] >= g_swapImagesGot || extraIdx[g] >= g_swapImages.size()) continue;
        VkImage dst = g_swapImages[extraIdx[g]];
        cmd_barrier(cmd, make_bar(g_targets[g].image, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                                  VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_TRANSFER_READ_BIT,
                                  VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT),
                    VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
        cmd_barrier(cmd, make_bar(dst, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                                  0, VK_ACCESS_TRANSFER_WRITE_BIT,
                                  VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT),
                    VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
        if (sameSizeFmt) {
            VkImageCopy region{};
            region.srcSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            region.srcSubresource.layerCount = 1;
            region.dstSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            region.dstSubresource.layerCount = 1;
            region.extent = {g_extent.width, g_extent.height, 1};
            g_table.CmdCopyImage(cmd, g_targets[g].image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, dst,
                                 VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);
        } else {
            VkImageBlit blit{};
            blit.srcSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            blit.srcSubresource.layerCount = 1;
            blit.srcOffsets[1] = {(int32_t)g_targetExtent.width, (int32_t)g_targetExtent.height, 1};
            blit.dstSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            blit.dstSubresource.layerCount = 1;
            blit.dstOffsets[1] = {(int32_t)g_extent.width, (int32_t)g_extent.height, 1};
            g_table.CmdBlitImage(cmd, g_targets[g].image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, dst,
                                 VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &blit, VK_FILTER_NEAREST);
        }
        cmd_barrier(cmd, make_bar(dst, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                                  VK_ACCESS_TRANSFER_WRITE_BIT, 0,
                                  VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT),
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT);
    }
    // Host image to present.
    cmd_barrier(cmd, make_bar(hostImg, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                              VK_ACCESS_TRANSFER_WRITE_BIT | VK_ACCESS_SHADER_WRITE_BIT, 0,
                              VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT),
                VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT);
    if (g_table.EndCommandBuffer(cmd) != VK_SUCCESS) {
        LOGW("EndCommandBuffer failed");
        return realPresent(queue, pi);
    }

    // Wait host's present wait semaphores + our acquire semaphores; signal one semaphore per presented image.
    VkSemaphore waitSems[12]; VkPipelineStageFlags waitStages[12];
    uint32_t waitCount = 0;
    for (uint32_t i = 0; i < pi->waitSemaphoreCount && i < 8; i++) {
        waitSems[waitCount] = pi->pWaitSemaphores[i];
        waitStages[waitCount] = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
        waitCount++;
    }
    for (uint32_t i = 0; i < acquired; i++) {
        waitSems[waitCount] = acqSem[i];
        waitStages[waitCount] = VK_PIPELINE_STAGE_TRANSFER_BIT;
        waitCount++;
    }
    VkSemaphore sigSems[4];
    for (uint32_t i = 0; i <= shown; i++) sigSems[i] = g_renSems[(semBase + 4 + i) % 64];

    VkSubmitInfo si{};
    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    si.waitSemaphoreCount = waitCount;
    si.pWaitSemaphores = waitSems;
    si.pWaitDstStageMask = waitStages;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &cmd;
    si.signalSemaphoreCount = shown + 1;
    si.pSignalSemaphores = sigSems;

    g_table.ResetFences(dev, 1, &g_fence);
    VkResult sr = g_table.QueueSubmit(queue, 1, &si, g_fence);
    if (sr != VK_SUCCESS) {
        LOGW("FG QueueSubmit failed %d", (int)sr);
        return realPresent(queue, pi);
    }
    // Keep the host's present thread off our fence: a worker waits for our commands and
    // notifies the NPU worker (frameDone) before the next game frame is recorded.
    fg_enqueue_job(g_fence);

    // Present generated frames first, then the host's frame.
    VkResult last = VK_SUCCESS;
    for (uint32_t g = 0; g < shown; g++) {
        VkPresentInfoKHR gp{};
        gp.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
        gp.waitSemaphoreCount = 1;
        gp.pWaitSemaphores = &sigSems[g];
        gp.swapchainCount = 1;
        gp.pSwapchains = &g_swapchain;
        gp.pImageIndices = &extraIdx[g];
        VkResult pr = realPresent(queue, &gp);
        if (pr != VK_SUCCESS && last == VK_SUCCESS) last = pr;
    }
    VkPresentInfoKHR hp{};
    hp.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    hp.waitSemaphoreCount = 1;
    hp.pWaitSemaphores = &sigSems[shown];
    hp.swapchainCount = 1;
    hp.pSwapchains = &g_swapchain;
    hp.pImageIndices = &hostIdx;
    VkResult hr = realPresent(queue, &hp);
    if (hr != VK_SUCCESS) last = hr;

    g_fgFrames++;
    g_fgShownTotal += shown;
    if (g_fgFrames <= 8 || (g_fgFrames % 120) == 0) {
        LOGI("FG present #%d planned=%u shown=%u acquired=%u host=%u waits=%u last=%d totalShown=%d",
             g_fgFrames, planned, shown, acquired, hostIdx, pi->waitSemaphoreCount, (int)last, g_fgShownTotal);
    }
    return last;
}

static VKAPI_ATTR VkResult VKAPI_CALL hook_vkAcquireNextImageKHR(
        VkDevice device, VkSwapchainKHR sc, uint64_t timeout, VkSemaphore sem, VkFence fence, uint32_t* index) {
    int n = __atomic_add_fetch(&g_acquireCount, 1, __ATOMIC_RELAXED);
    PFN_vkAcquireNextImageKHR real = get_real_Acquire(device);
    if (!real) return VK_ERROR_OUT_OF_DATE_KHR;
    VkResult r = real(device, sc, timeout, sem, fence, index);
    if (n <= 5 || (n % 300) == 0) LOGI("vkAcquireNextImageKHR #%d -> %d idx=%u", n, (int)r, index ? *index : 0);
    return r;
}

static VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL hook_vkGetDeviceProcAddr(VkDevice device, const char* name);
static VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL hook_vkGetInstanceProcAddr(VkInstance instance, const char* name) {
    if (!name) return NULL;
    if (strcmp(name, "vkGetInstanceProcAddr") == 0) return (PFN_vkVoidFunction)hook_vkGetInstanceProcAddr;
    if (strcmp(name, "vkGetDeviceProcAddr") == 0) return (PFN_vkVoidFunction)hook_vkGetDeviceProcAddr;
    if (strcmp(name, "vkCreateInstance") == 0) return (PFN_vkVoidFunction)hook_vkCreateInstance;
    if (strcmp(name, "vkCreateDevice") == 0) return (PFN_vkVoidFunction)hook_vkCreateDevice;
    if (strcmp(name, "vkCreateSwapchainKHR") == 0) return (PFN_vkVoidFunction)hook_vkCreateSwapchainKHR;
    if (strcmp(name, "vkDestroySwapchainKHR") == 0) return (PFN_vkVoidFunction)hook_vkDestroySwapchainKHR;
    if (strcmp(name, "vkQueuePresentKHR") == 0) return (PFN_vkVoidFunction)hook_vkQueuePresentKHR;
    if (strcmp(name, "vkAcquireNextImageKHR") == 0) return (PFN_vkVoidFunction)hook_vkAcquireNextImageKHR;
    if (!g_real_vkGIPA) {
        if (g_vk_handle && g_real_dlsym) g_real_vkGIPA = (PFN_vkGetInstanceProcAddr)g_real_dlsym(g_vk_handle, "vkGetInstanceProcAddr");
    }
    return g_real_vkGIPA ? g_real_vkGIPA(instance, name) : NULL;
}

static VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL hook_vkGetDeviceProcAddr(VkDevice device, const char* name) {
    if (!name) return NULL;
    if (strcmp(name, "vkGetDeviceProcAddr") == 0) return (PFN_vkVoidFunction)hook_vkGetDeviceProcAddr;
    if (strcmp(name, "vkCreateSwapchainKHR") == 0) return (PFN_vkVoidFunction)hook_vkCreateSwapchainKHR;
    if (strcmp(name, "vkDestroySwapchainKHR") == 0) return (PFN_vkVoidFunction)hook_vkDestroySwapchainKHR;
    if (strcmp(name, "vkQueuePresentKHR") == 0) return (PFN_vkVoidFunction)hook_vkQueuePresentKHR;
    if (strcmp(name, "vkAcquireNextImageKHR") == 0) return (PFN_vkVoidFunction)hook_vkAcquireNextImageKHR;
    if (!g_real_vkGDPA) {
        if (g_vk_handle && g_real_dlsym) g_real_vkGDPA = (PFN_vkGetDeviceProcAddr)g_real_dlsym(g_vk_handle, "vkGetDeviceProcAddr");
    }
    return g_real_vkGDPA ? g_real_vkGDPA(device, name) : NULL;
}

__attribute__((visibility("default"))) void* dlsym(void* handle, const char* symbol) {
    init_real_dlsym();
    void* p = g_real_dlsym ? g_real_dlsym(handle, symbol) : NULL;
    if (symbol && symbol[0] == 'v' && symbol[1] == 'k') {
        if (!g_vk_handle && p) g_vk_handle = handle;
        if (strcmp(symbol, "vkGetInstanceProcAddr") == 0) {
            if (p) g_real_vkGIPA = (PFN_vkGetInstanceProcAddr)p;
            return (void*)hook_vkGetInstanceProcAddr;
        }
        if (strcmp(symbol, "vkGetDeviceProcAddr") == 0) {
            if (p) g_real_vkGDPA = (PFN_vkGetDeviceProcAddr)p;
            return (void*)hook_vkGetDeviceProcAddr;
        }
        if (strcmp(symbol, "vkCreateInstance") == 0) {
            if (p) g_real_vkCreateInstance = (PFN_vkCreateInstance)p;
            return (void*)hook_vkCreateInstance;
        }
        if (strcmp(symbol, "vkCreateDevice") == 0) {
            if (p) g_real_vkCreateDevice = (PFN_vkCreateDevice)p;
            return (void*)hook_vkCreateDevice;
        }
        if (strcmp(symbol, "vkCreateSwapchainKHR") == 0) {
            if (p) g_real_vkCreateSwapchainKHR = (PFN_vkCreateSwapchainKHR)p;
            return (void*)hook_vkCreateSwapchainKHR;
        }
        if (strcmp(symbol, "vkDestroySwapchainKHR") == 0) {
            if (p) g_real_vkDestroySwapchainKHR = (PFN_vkDestroySwapchainKHR)p;
            return (void*)hook_vkDestroySwapchainKHR;
        }
        if (strcmp(symbol, "vkQueuePresentKHR") == 0) {
            if (p) g_real_vkQueuePresentKHR = (PFN_vkQueuePresentKHR)p;
            return (void*)hook_vkQueuePresentKHR;
        }
        if (strcmp(symbol, "vkAcquireNextImageKHR") == 0) {
            if (p) g_real_vkAcquireNextImageKHR = (PFN_vkAcquireNextImageKHR)p;
            return (void*)hook_vkAcquireNextImageKHR;
        }
    }
    return p;
}
