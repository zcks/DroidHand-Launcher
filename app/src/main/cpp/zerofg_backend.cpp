// SPDX-License-Identifier: GPL-3.0-or-later
// Optional ZeroFG GPU interpolation backend for the Peanuts Vulkan hook (PoC).
#include "zerofg_backend.hpp"

#include <android/log.h>

#include <algorithm>

#include "lsfg/lsfg_vkd.h"

#define ZLOG(...) __android_log_print(ANDROID_LOG_INFO, "DHZeroFg", __VA_ARGS__)
#define ZLOGW(...) __android_log_print(ANDROID_LOG_WARN, "DHZeroFg", __VA_ARGS__)

namespace {

VkImageMemoryBarrier makeBar(VkImage image, VkImageLayout oldL, VkImageLayout newL,
                             VkAccessFlags srcA, VkAccessFlags dstA) {
    VkImageMemoryBarrier b{};
    b.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    b.srcAccessMask = srcA;
    b.dstAccessMask = dstA;
    b.oldLayout = oldL;
    b.newLayout = newL;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = image;
    b.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    b.subresourceRange.levelCount = 1;
    b.subresourceRange.layerCount = 1;
    return b;
}

void barrier(VkCommandBuffer cmd, const VkImageMemoryBarrier& b,
             VkPipelineStageFlags srcS, VkPipelineStageFlags dstS) {
    vkd.CmdPipelineBarrier(cmd, srcS, dstS, 0, 0, nullptr, 0, nullptr, 1, &b);
}

constexpr VkAccessFlags kHostReadAccess = VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_SHADER_READ_BIT |
                                          VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
constexpr VkAccessFlags kRingUsage = VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT |
                                     VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
constexpr VkAccessFlags kTargetUsage = VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT |
                                       VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;

zerofg::Image zfImage(VkImage image, VkImageView view, VkImageLayout layout, VkFormat format,
                      uint32_t w, uint32_t h, VkImageUsageFlags usage, uint64_t sequence) {
    zerofg::Image out{};
    out.image = image;
    out.view = view;
    out.layout = layout;
    out.format = format;
    out.width = w;
    out.height = h;
    out.usage = usage;
    out.tiling = VK_IMAGE_TILING_OPTIMAL;
    out.create_flags = 0;
    out.view_type = VK_IMAGE_VIEW_TYPE_2D;
    out.creation_facts_known = true;
    out.sequence = sequence;
    return out;
}

}  // namespace

ZeroFgBackend::ZeroFgBackend() = default;
ZeroFgBackend::~ZeroFgBackend() = default;

bool ZeroFgBackend::init(VkInstance instance, VkPhysicalDevice phys, VkDevice device,
                         PFN_vkGetInstanceProcAddr gipa, const zerofg::Capabilities& caps,
                         uint32_t multiplier, uint32_t targetRate, float refreshRate) {
    instance_ = instance;
    phys_ = phys;
    device_ = device;
    gipa_ = gipa;
    caps_ = caps;
    ldev_ = lsfg::Device(device, phys);
    pacer_.SetConfig(lsfg::LsfgPacerConfig{multiplier, targetRate, refreshRate});
    if (!interp_) {
        zerofg::CreateInfo ci{};
        ci.vulkan.instance = instance;
        ci.vulkan.physical_device = phys;
        ci.vulkan.device = device;
        ci.vulkan.get_instance_proc_addr = gipa;
        ci.mode = zerofg::Mode::kReallyZero;
        ci.backend = zerofg::Backend::kAuto;
        ci.capabilities = caps;
        ci.frame_context_count = 2;
        zerofg::Status st = zerofg::Status::kSuccess;
        interp_ = zerofg::Interpolator::Create(ci, &st);
        ZLOG("create status=%d ok=%d api=%u.%u.%u sync2=%d sSIEF=%d subgroup=%u",
             (int)st, interp_ ? 1 : 0,
             (unsigned)VK_VERSION_MAJOR(caps.effective_api_version),
             (unsigned)VK_VERSION_MINOR(caps.effective_api_version),
             (unsigned)VK_VERSION_PATCH(caps.effective_api_version),
             caps.synchronization2_enabled ? 1 : 0,
             caps.shader_storage_image_extended_formats_enabled ? 1 : 0,
             caps.subgroup_size);
    }
    return interp_ != nullptr;
}

void ZeroFgBackend::destroyInputs() {
    in_[0] = lsfg::LsfgImage();
    in_[1] = lsfg::LsfgImage();
}

bool ZeroFgBackend::makeInputs(uint32_t width, uint32_t height, VkFormat format) {
    destroyInputs();
    for (int i = 0; i < 2; i++) {
        in_[i] = lsfg::LsfgImage(ldev_, VkExtent2D{width, height}, format);
        if (!in_[i].Valid()) {
            ZLOGW("input ring image %d creation failed (%ux%u fmt=%d)", i, width, height, (int)format);
            destroyInputs();
            return false;
        }
    }
    return true;
}

bool ZeroFgBackend::prepare(uint32_t width, uint32_t height, VkFormat format) {
    if (!interp_) return false;
    if (resized_ && extent_.width == width && extent_.height == height && format_ == format)
        return true;
    if (width < 64 || height < 64) return false;
    zerofg::Status st = interp_->Resize(width, height, format, format);
    if (st != zerofg::Status::kSuccess) {
        ZLOGW("Resize %ux%u fmt=%d failed status=%d", width, height, (int)format, (int)st);
        resized_ = false;
        return false;
    }
    if (!makeInputs(width, height, format)) {
        resized_ = false;
        return false;
    }
    extent_ = VkExtent2D{width, height};
    format_ = format;
    frameCount_ = 0;
    ctx_ = 0;
    resized_ = true;
    pacer_.Reset();
    ZLOG("ready %ux%u fmt=%d", width, height, (int)format);
    return true;
}

uint32_t ZeroFgBackend::plan(uint32_t capacity, uint64_t serial) {
    if (!interp_ || !resized_) return 0;
    const lsfg::LsfgPlan p = pacer_.Plan(std::min<uint32_t>(capacity, 1u), serial);
    return p.warm ? (uint32_t)p.generations : 0u;
}

uint32_t ZeroFgBackend::frame(VkCommandBuffer cmd, VkImage source, uint32_t planned,
                              const VkImage* targetImages, const VkImageView* targetViews,
                              uint32_t capacity, uint64_t serial) {
    (void)serial;
    if (!interp_ || !resized_) return 0;
    const uint64_t count = frameCount_++;
    const uint32_t slot = (uint32_t)(count & 1u);
    const uint32_t prevSlot = slot ^ 1u;
    lsfg::LsfgImage& cur = in_[slot];
    lsfg::LsfgImage& prev = in_[prevSlot];

    // Host image (GENERAL) -> ring image (SHADER_READ_ONLY for ZeroFG).
    const VkImageMemoryBarrier before[2] = {
        makeBar(source, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                kHostReadAccess, VK_ACCESS_TRANSFER_READ_BIT),
        makeBar(cur.Handle(), cur.Layout(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                cur.Layout() == VK_IMAGE_LAYOUT_UNDEFINED ? 0 : VK_ACCESS_SHADER_READ_BIT,
                VK_ACCESS_TRANSFER_WRITE_BIT),
    };
    vkd.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                           0, 0, nullptr, 0, nullptr, 2, before);
    VkImageCopy region{};
    region.srcSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    region.srcSubresource.layerCount = 1;
    region.dstSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    region.dstSubresource.layerCount = 1;
    region.extent = {extent_.width, extent_.height, 1};
    vkd.CmdCopyImage(cmd, source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, cur.Handle(),
                     VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);
    const VkImageMemoryBarrier after[2] = {
        makeBar(source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
                VK_ACCESS_TRANSFER_READ_BIT, kHostReadAccess),
        makeBar(cur.Handle(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_ACCESS_TRANSFER_WRITE_BIT,
                VK_ACCESS_SHADER_READ_BIT),
    };
    vkd.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT,
                           VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 0, nullptr, 0, nullptr, 2, after);
    cur.SetLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

    const uint32_t want = std::min({planned, capacity, 1u});
    if (count < 1 || want == 0 || !targetImages || !targetViews || targetImages[0] == VK_NULL_HANDLE)
        return 0;

    // The hook's target images are recreated on resize; discard whatever layout they were in.
    const VkImageMemoryBarrier outBar = makeBar(
        targetImages[0], VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL, 0,
        VK_ACCESS_SHADER_WRITE_BIT);
    barrier(cmd, outBar, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);

    const uint64_t seqPrev = count;      // frame (count - 1) was sequence count
    const uint64_t seqCur = count + 1;   // this frame is sequence count + 1
    zerofg::Image ziPrev = zfImage(prev.Handle(), prev.View(), prev.Layout(), format_,
                                   extent_.width, extent_.height, kRingUsage, seqPrev);
    zerofg::Image ziCur = zfImage(cur.Handle(), cur.View(), cur.Layout(), format_,
                                  extent_.width, extent_.height, kRingUsage, seqCur);
    zerofg::Image ziOut = zfImage(targetImages[0], targetViews[0], VK_IMAGE_LAYOUT_GENERAL, format_,
                                  extent_.width, extent_.height, kTargetUsage, 0);

    const uint32_t ctx = ctx_++ % 2u;
    const zerofg::Status st = interp_->Interpolate(cmd, ctx, ziPrev, ziCur, 0.5f, ziOut);
    if (st != zerofg::Status::kSuccess) {
        if ((failLog_++ % 60u) == 0u)
            ZLOGW("Interpolate status=%d (frame %llu ctx=%u)", (int)st,
                  (unsigned long long)count, ctx);
        return 0;
    }
    return 1;
}
