// SPDX-License-Identifier: GPL-3.0-or-later
// Optional ZeroFG GPU interpolation backend for the Peanuts Vulkan hook (PoC).
#pragma once

#include <cstdint>
#include <memory>

#include <vulkan/vulkan.h>

#include "lsfg/lsfg_common.hpp"
#include "lsfg/lsfg_pacer.hpp"
#include "zerofg/zerofg.h"

class ZeroFgBackend {
public:
    ZeroFgBackend();
    ~ZeroFgBackend();

    ZeroFgBackend(const ZeroFgBackend&) = delete;
    ZeroFgBackend& operator=(const ZeroFgBackend&) = delete;

    bool init(VkInstance instance, VkPhysicalDevice phys, VkDevice device,
              PFN_vkGetInstanceProcAddr gipa, const zerofg::Capabilities& caps,
              uint32_t multiplier, uint32_t targetRate, float refreshRate);
    bool valid() const { return interp_ != nullptr; }

    bool prepare(uint32_t width, uint32_t height, VkFormat format);
    uint32_t plan(uint32_t capacity, uint64_t serial);
    uint32_t frame(VkCommandBuffer cmd, VkImage source, uint32_t planned,
                   const VkImage* targetImages, const VkImageView* targetViews,
                   uint32_t capacity, uint64_t serial);

private:
    void destroyInputs();
    bool makeInputs(uint32_t width, uint32_t height, VkFormat format);

    std::unique_ptr<zerofg::Interpolator> interp_;
    VkInstance instance_{VK_NULL_HANDLE};
    VkPhysicalDevice phys_{VK_NULL_HANDLE};
    VkDevice device_{VK_NULL_HANDLE};
    PFN_vkGetInstanceProcAddr gipa_{};
    zerofg::Capabilities caps_{};
    lsfg::Device ldev_{};
    lsfg::LsfgImage in_[2];
    lsfg::LsfgPacer pacer_;

    VkExtent2D extent_{};
    VkFormat format_{VK_FORMAT_UNDEFINED};
    uint64_t frameCount_{};
    uint32_t ctx_{};
    bool resized_{};
    uint32_t failLog_{};
    uint64_t lastPairPrev_{};
    uint64_t lastPairCur_{};
};
