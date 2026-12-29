// SPDX-License-Identifier: GPL-3.0-or-later
// BacterIA Tier 1 HUD hold: GPU pack (5 B/qpx) + GPU blend of the DSP-produced quarter-res w4 mask.
// GPU blend follows the reference Tier 2 rule in lsfg-hexagon (BacterIA MIT, hy300leosquizz-ctrl / ZeroFG).
#pragma once

#include <vulkan/vulkan.h>
#include <cstdint>

#include "lsfg_common.hpp"

namespace lsfg {

class LsfgChain;

class LsfgBacteriaVk {
public:
    LsfgBacteriaVk() = default;
    ~LsfgBacteriaVk() { destroy(); }
    LsfgBacteriaVk(const LsfgBacteriaVk&) = delete;
    LsfgBacteriaVk& operator=(const LsfgBacteriaVk&) = delete;

    static bool formatSupported(VkExtent2D extent, VkFormat format, uint64_t cap);
    static uint64_t packedInputBytes(VkExtent2D extent);
    static VkDeviceSize packBufferBytes(VkExtent2D extent);
    static VkDeviceSize w4BufferBytes(VkExtent2D extent);

    bool init(const Device& device, VkExtent2D extent, VkFormat format, uint64_t cap);
    bool ready() const { return initialized_; }
    bool nonQueueReady() const { return initialized_ && bound_; }
    bool queueReady() const { return false; }

    // Queued path is not used by the injected hook (Tier 1 non-queued only).
    template <typename... A> bool dispatchPackQueued(A&&...) { return false; }
    template <typename... A> bool dispatchBlendQueued(A&&...) { return false; }
    template <typename... A> void bindQueued(A&&...) {}

    void bindNonQueued(LsfgChain& chain, VkBuffer inBuf, VkBuffer outBuf);
    bool dispatchPackNonQueued(VkCommandBuffer cmd, uint64_t count, bool consecutive);
    bool dispatchBlendNonQueued(VkCommandBuffer cmd, uint64_t count, VkImage image, VkImageView view);

    void abandon();
    void destroy();
    void forgetTargets();

private:
    static VkShaderModule makeModule(VkDevice device, const uint32_t* code, size_t bytes);
    VkDescriptorSetLayout makeLayout(bool pack) const;
    bool makePipeline(VkDevice device, VkShaderModule module, VkDescriptorSetLayout layout,
                      uint32_t pushBytes, VkPipelineLayout* outLayout, VkPipeline* outPipeline) const;
    void writePackSet(VkDescriptorSet set, VkImageView cur, VkImageView prev, VkBuffer buf);
    void writeBlendBase(VkDescriptorSet set, VkImageView prev, VkImageView cur, VkBuffer w4);

    const Device* device_{nullptr};
    VkDevice dev_{VK_NULL_HANDLE};
    VkExtent2D extent_{};
    VkFormat format_{VK_FORMAT_UNDEFINED};
    bool initialized_{false};
    bool bound_{false};

    VkSampler sampler_{VK_NULL_HANDLE};
    VkDescriptorSetLayout packLayout_{VK_NULL_HANDLE};
    VkDescriptorSetLayout blendLayout_{VK_NULL_HANDLE};
    VkPipelineLayout packPipeLayout_{VK_NULL_HANDLE};
    VkPipelineLayout packPlanesLayout_{VK_NULL_HANDLE};
    VkPipelineLayout blendPipeLayout_{VK_NULL_HANDLE};
    VkPipeline packPipe_{VK_NULL_HANDLE};
    VkPipeline packPlanesPipe_{VK_NULL_HANDLE};
    VkPipeline blendPipe_{VK_NULL_HANDLE};
    VkShaderModule packModule_{VK_NULL_HANDLE};
    VkShaderModule packPlanesModule_{VK_NULL_HANDLE};
    VkShaderModule blendModule_{VK_NULL_HANDLE};
    VkDescriptorPool pool_{VK_NULL_HANDLE};
    VkDescriptorSet packSets_[4]{};
    VkDescriptorSet blendSets_[6]{};
    VkBuffer tempBuf_{VK_NULL_HANDLE};
    VkDeviceMemory tempMem_{VK_NULL_HANDLE};

    LsfgChain* chain_{nullptr};
    VkBuffer inBuf_{VK_NULL_HANDLE};
    VkBuffer outBuf_{VK_NULL_HANDLE};
    uint64_t lastBlendCount_{~0ull};
    uint32_t blendSlot_{0};
};

}  // namespace lsfg
