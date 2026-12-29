// SPDX-License-Identifier: GPL-3.0-or-later
#include "lsfg_bacteria_vk.hpp"

#include <android/log.h>
#include <cstdarg>

#include "bacteria_spv.h"
#include "lsfg_chain.hpp"
#include "lsfg_vkd.h"

namespace lsfg {

namespace {

constexpr const char* kTag = "LsfgBacteria";

inline void logi(const char* fmt, ...) __attribute__((format(printf, 1, 2)));
inline void logi(const char* fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    __android_log_vprint(ANDROID_LOG_INFO, kTag, fmt, ap);
    va_end(ap);
}

VkImageMemoryBarrier generalBarrier(VkImage image, VkAccessFlags src, VkAccessFlags dst) {
    VkImageMemoryBarrier b{};
    b.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    b.srcAccessMask = src;
    b.dstAccessMask = dst;
    b.oldLayout = VK_IMAGE_LAYOUT_GENERAL;
    b.newLayout = VK_IMAGE_LAYOUT_GENERAL;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = image;
    b.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    b.subresourceRange.levelCount = 1;
    b.subresourceRange.layerCount = 1;
    return b;
}

}  // namespace

bool LsfgBacteriaVk::formatSupported(VkExtent2D extent, VkFormat format, uint64_t) {
    return format == VK_FORMAT_R8G8B8A8_UNORM &&
           extent.width >= 4 && extent.height >= 4 &&
           (extent.width & 3u) == 0u && (extent.height & 3u) == 0u;
}

uint64_t LsfgBacteriaVk::packedInputBytes(VkExtent2D extent) {
    const uint64_t qw = extent.width >> 2;
    const uint64_t qh = extent.height >> 2;
    return qw * qh * 5u;
}

VkDeviceSize LsfgBacteriaVk::packBufferBytes(VkExtent2D extent) {
    const uint64_t qcount = (uint64_t)(extent.width >> 2) * (uint64_t)(extent.height >> 2);
    // plane 0: qcount RGBA8 words; plane 1: qcount R8 bytes packed into ceil(qcount/4) words.
    return (VkDeviceSize)(qcount + (qcount + 3u) / 4u) * 4u;
}

VkDeviceSize LsfgBacteriaVk::w4BufferBytes(VkExtent2D extent) {
    const uint64_t qcount = (uint64_t)(extent.width >> 2) * (uint64_t)(extent.height >> 2);
    return (VkDeviceSize)((qcount + 3u) & ~3ull);
}

VkShaderModule LsfgBacteriaVk::makeModule(VkDevice device, const uint32_t* code, size_t bytes) {
    VkShaderModuleCreateInfo ci{};
    ci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    ci.codeSize = bytes;
    ci.pCode = code;
    VkShaderModule m = VK_NULL_HANDLE;
    if (vkd.CreateShaderModule(device, &ci, nullptr, &m) != VK_SUCCESS) return VK_NULL_HANDLE;
    return m;
}

VkDescriptorSetLayout LsfgBacteriaVk::makeLayout(bool pack) const {
    VkDescriptorSetLayoutBinding binds[4]{};
    binds[0].binding = 0; binds[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    binds[0].descriptorCount = 1; binds[0].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    binds[1].binding = 1; binds[1].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    binds[1].descriptorCount = 1; binds[1].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    binds[2].binding = 2;
    binds[2].descriptorType = pack ? VK_DESCRIPTOR_TYPE_STORAGE_BUFFER : VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
    binds[2].descriptorCount = 1; binds[2].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    binds[3].binding = 3; binds[3].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    binds[3].descriptorCount = 1; binds[3].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    VkDescriptorSetLayoutCreateInfo ci{};
    ci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    ci.bindingCount = 4;
    ci.pBindings = binds;
    VkDescriptorSetLayout layout = VK_NULL_HANDLE;
    if (vkd.CreateDescriptorSetLayout(dev_, &ci, nullptr, &layout) != VK_SUCCESS) return VK_NULL_HANDLE;
    return layout;
}

bool LsfgBacteriaVk::makePipeline(VkDevice device, VkShaderModule module, VkDescriptorSetLayout layout,
                                  uint32_t pushBytes, VkPipelineLayout* outLayout,
                                  VkPipeline* outPipeline) const {
    VkPushConstantRange pcr{};
    pcr.stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    pcr.offset = 0;
    pcr.size = pushBytes;
    VkPipelineLayoutCreateInfo plci{};
    plci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    plci.setLayoutCount = 1;
    plci.pSetLayouts = &layout;
    plci.pushConstantRangeCount = pushBytes ? 1u : 0u;
    plci.pPushConstantRanges = pushBytes ? &pcr : nullptr;
    if (vkd.CreatePipelineLayout(device, &plci, nullptr, outLayout) != VK_SUCCESS) return false;

    VkComputePipelineCreateInfo cpci{};
    cpci.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
    cpci.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    cpci.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
    cpci.stage.module = module;
    cpci.stage.pName = "main";
    cpci.layout = *outLayout;
    if (vkd.CreateComputePipelines(device, VK_NULL_HANDLE, 1, &cpci, nullptr, outPipeline) != VK_SUCCESS) {
        return false;
    }
    return *outPipeline != VK_NULL_HANDLE;
}

bool LsfgBacteriaVk::init(const Device& device, VkExtent2D extent, VkFormat format, uint64_t) {
    if (initialized_) return true;
    if (!formatSupported(extent, format, 0)) return false;
    device_ = &device;
    dev_ = device.Handle();
    extent_ = extent;
    format_ = format;

    packModule_ = makeModule(dev_, bacteria_pack_spv, bacteria_pack_spv_size);
    packPlanesModule_ = makeModule(dev_, bacteria_pack_planes_spv, bacteria_pack_planes_spv_size);
    blendModule_ = makeModule(dev_, bacteria_blend_spv, bacteria_blend_spv_size);
    if (!packModule_ || !packPlanesModule_ || !blendModule_) {
        logi("shader module creation failed");
        destroy();
        return false;
    }
    packLayout_ = makeLayout(true);
    blendLayout_ = makeLayout(false);
    if (!packLayout_ || !blendLayout_) {
        logi("descriptor layout creation failed");
        destroy();
        return false;
    }
    if (!makePipeline(dev_, packModule_, packLayout_, 0, &packPipeLayout_, &packPipe_) ||
        !makePipeline(dev_, packPlanesModule_, packLayout_, 4, &packPlanesLayout_, &packPlanesPipe_) ||
        !makePipeline(dev_, blendModule_, blendLayout_, 0, &blendPipeLayout_, &blendPipe_)) {
        logi("compute pipeline creation failed");
        destroy();
        return false;
    }

    VkSamplerCreateInfo sci{};
    sci.sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO;
    sci.magFilter = VK_FILTER_NEAREST;
    sci.minFilter = VK_FILTER_NEAREST;
    sci.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
    sci.addressModeU = sci.addressModeV = sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    if (vkd.CreateSampler(dev_, &sci, nullptr, &sampler_) != VK_SUCCESS) {
        logi("sampler creation failed");
        destroy();
        return false;
    }

    const VkDeviceSize qcount = (VkDeviceSize)(extent.width >> 2) * (VkDeviceSize)(extent.height >> 2);
    VkBufferCreateInfo bci{};
    bci.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
    bci.size = qcount * sizeof(uint32_t);
    bci.usage = VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
    bci.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    if (vkd.CreateBuffer(dev_, &bci, nullptr, &tempBuf_) != VK_SUCCESS) {
        logi("temp buffer creation failed");
        destroy();
        return false;
    }
    VkMemoryRequirements req{};
    vkd.GetBufferMemoryRequirements(dev_, tempBuf_, &req);
    uint32_t mt = device_->FindMemoryType(req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (mt == UINT32_MAX) mt = device_->FindMemoryType(req.memoryTypeBits, 0);
    VkMemoryAllocateInfo mai{};
    mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    mai.allocationSize = req.size;
    mai.memoryTypeIndex = mt;
    if (mt == UINT32_MAX || vkd.AllocateMemory(dev_, &mai, nullptr, &tempMem_) != VK_SUCCESS ||
        vkd.BindBufferMemory(dev_, tempBuf_, tempMem_, 0) != VK_SUCCESS) {
        logi("temp buffer memory failed");
        destroy();
        return false;
    }

    VkDescriptorPoolSize sizes[3]{};
    sizes[0].type = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    sizes[0].descriptorCount = 24;
    sizes[1].type = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
    sizes[1].descriptorCount = 8;
    sizes[2].type = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    sizes[2].descriptorCount = 20;
    VkDescriptorPoolCreateInfo pci{};
    pci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
    pci.maxSets = 12;
    pci.poolSizeCount = 3;
    pci.pPoolSizes = sizes;
    if (vkd.CreateDescriptorPool(dev_, &pci, nullptr, &pool_) != VK_SUCCESS) {
        logi("descriptor pool creation failed");
        destroy();
        return false;
    }

    auto alloc = [&](VkDescriptorSetLayout layout, VkDescriptorSet* out, uint32_t count) -> bool {
        VkDescriptorSetLayout layouts[6]{};
        for (uint32_t i = 0; i < count; ++i) layouts[i] = layout;
        VkDescriptorSetAllocateInfo ai{};
        ai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
        ai.descriptorPool = pool_;
        ai.descriptorSetCount = count;
        ai.pSetLayouts = layouts;
        return vkd.AllocateDescriptorSets(dev_, &ai, out) == VK_SUCCESS;
    };
    if (!alloc(packLayout_, packSets_, 4) || !alloc(blendLayout_, blendSets_, 6)) {
        logi("descriptor set allocation failed");
        destroy();
        return false;
    }

    initialized_ = true;
    logi("initialized %ux%u fmt=%d", extent.width, extent.height, (int)format);
    return true;
}

void LsfgBacteriaVk::writePackSet(VkDescriptorSet set, VkImageView cur, VkImageView prev, VkBuffer buf) {
    VkDescriptorImageInfo ci{}, pi{};
    ci.sampler = sampler_;
    ci.imageView = cur;
    ci.imageLayout = VK_IMAGE_LAYOUT_GENERAL;
    pi.sampler = sampler_;
    pi.imageView = prev;
    pi.imageLayout = VK_IMAGE_LAYOUT_GENERAL;
    VkDescriptorBufferInfo bi{}, ti{};
    bi.buffer = buf;
    bi.offset = 0;
    bi.range = VK_WHOLE_SIZE;
    ti.buffer = tempBuf_;
    ti.offset = 0;
    ti.range = VK_WHOLE_SIZE;
    VkWriteDescriptorSet w[4]{};
    for (int i = 0; i < 4; ++i) w[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    w[0].dstSet = set; w[0].dstBinding = 0; w[0].descriptorCount = 1;
    w[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER; w[0].pImageInfo = &ci;
    w[1].dstSet = set; w[1].dstBinding = 1; w[1].descriptorCount = 1;
    w[1].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER; w[1].pImageInfo = &pi;
    w[2].dstSet = set; w[2].dstBinding = 2; w[2].descriptorCount = 1;
    w[2].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER; w[2].pBufferInfo = &bi;
    w[3].dstSet = set; w[3].dstBinding = 3; w[3].descriptorCount = 1;
    w[3].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER; w[3].pBufferInfo = &ti;
    vkd.UpdateDescriptorSets(dev_, 4, w, 0, nullptr);
}

void LsfgBacteriaVk::writeBlendBase(VkDescriptorSet set, VkImageView prev, VkImageView cur, VkBuffer w4) {
    VkDescriptorImageInfo pi{}, ci{}, gi{};
    pi.sampler = sampler_;
    pi.imageView = prev;
    pi.imageLayout = VK_IMAGE_LAYOUT_GENERAL;
    ci.sampler = sampler_;
    ci.imageView = cur;
    ci.imageLayout = VK_IMAGE_LAYOUT_GENERAL;
    gi.sampler = VK_NULL_HANDLE;
    gi.imageView = cur;  // placeholder; overwritten per target before dispatch
    gi.imageLayout = VK_IMAGE_LAYOUT_GENERAL;
    VkDescriptorBufferInfo bi{};
    bi.buffer = w4;
    bi.offset = 0;
    bi.range = VK_WHOLE_SIZE;
    VkWriteDescriptorSet w[4]{};
    for (int i = 0; i < 4; ++i) w[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    w[0].dstSet = set; w[0].dstBinding = 0; w[0].descriptorCount = 1;
    w[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER; w[0].pImageInfo = &pi;
    w[1].dstSet = set; w[1].dstBinding = 1; w[1].descriptorCount = 1;
    w[1].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER; w[1].pImageInfo = &ci;
    w[2].dstSet = set; w[2].dstBinding = 2; w[2].descriptorCount = 1;
    w[2].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE; w[2].pImageInfo = &gi;
    w[3].dstSet = set; w[3].dstBinding = 3; w[3].descriptorCount = 1;
    w[3].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER; w[3].pBufferInfo = &bi;
    vkd.UpdateDescriptorSets(dev_, 4, w, 0, nullptr);
}

void LsfgBacteriaVk::bindNonQueued(LsfgChain& chain, VkBuffer inBuf, VkBuffer outBuf) {
    if (!initialized_) return;
    chain_ = &chain;
    inBuf_ = inBuf;
    outBuf_ = outBuf;
    const VkImageView v0 = chain.Input(0).View();
    const VkImageView v1 = chain.Input(1).View();
    // Pack: parity even (cur=v0, prev=v1), odd (cur=v1, prev=v0); non-consecutive binds prev=cur.
    writePackSet(packSets_[0], v0, v1, inBuf);
    writePackSet(packSets_[1], v1, v0, inBuf);
    writePackSet(packSets_[2], v0, v0, inBuf);
    writePackSet(packSets_[3], v1, v1, inBuf);
    // Blend: parity even cur=v0 prev=v1; parity odd cur=v1 prev=v0.
    for (int i = 0; i < 3; ++i) {
        writeBlendBase(blendSets_[i], v1, v0, outBuf);
        writeBlendBase(blendSets_[3 + i], v0, v1, outBuf);
    }
    bound_ = true;
    logi("bound");
}

bool LsfgBacteriaVk::dispatchPackNonQueued(VkCommandBuffer cmd, uint64_t count, bool consecutive) {
    if (!initialized_ || !bound_ || !chain_) return false;
    LsfgImage& cur = chain_->Input(count);
    LsfgImage& prev = chain_->Input(count > 0 ? count - 1 : count);
    const VkAccessFlags src = VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT;
    if (&prev == &cur) {
        VkImageMemoryBarrier b = generalBarrier(cur.Handle(), src, VK_ACCESS_SHADER_READ_BIT);
        vkd.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                               VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, nullptr, 0, nullptr, 1, &b);
    } else {
        VkImageMemoryBarrier bars[2] = {
            generalBarrier(cur.Handle(), src, VK_ACCESS_SHADER_READ_BIT),
            generalBarrier(prev.Handle(), src, VK_ACCESS_SHADER_READ_BIT),
        };
        vkd.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                               VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, nullptr, 0, nullptr, 2, bars);
    }
    cur.SetLayout(VK_IMAGE_LAYOUT_GENERAL);
    prev.SetLayout(VK_IMAGE_LAYOUT_GENERAL);

    const uint32_t setIdx = (uint32_t)(count & 1u) | (consecutive ? 0u : 2u);
    VkDescriptorSet set = packSets_[setIdx];
    const uint32_t qw = extent_.width >> 2;
    const uint32_t qh = extent_.height >> 2;
    const uint32_t qcount = qw * qh;
    vkd.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, packPipe_);
    vkd.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, packPipeLayout_, 0, 1, &set, 0, nullptr);
    vkd.CmdDispatch(cmd, (qw + 7u) / 8u, (qh + 7u) / 8u, 1);

    VkMemoryBarrier mb{};
    mb.sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
    mb.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
    mb.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    vkd.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                           0, 1, &mb, 0, nullptr, 0, nullptr);

    vkd.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, packPlanesPipe_);
    vkd.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, packPlanesLayout_, 0, 1, &set, 0, nullptr);
    vkd.CmdPushConstants(cmd, packPlanesLayout_, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(qcount), &qcount);
    const uint32_t planeGroups = (uint32_t)(((qcount + 3u) / 4u + 63u) / 64u);
    if (planeGroups > 0) vkd.CmdDispatch(cmd, planeGroups, 1, 1);
    return true;
}

bool LsfgBacteriaVk::dispatchBlendNonQueued(VkCommandBuffer cmd, uint64_t count, VkImage image,
                                            VkImageView view) {
    if (!initialized_ || !bound_ || view == VK_NULL_HANDLE) return false;
    const uint32_t parity = (uint32_t)(count & 1u);
    uint32_t slot;
    if (lastBlendCount_ == count) {
        blendSlot_ = (blendSlot_ + 1u) % 3u;
        slot = blendSlot_;
    } else {
        lastBlendCount_ = count;
        blendSlot_ = 0;
        slot = 0;
    }
    VkDescriptorSet set = blendSets_[parity * 3u + slot];

    VkDescriptorImageInfo gi{};
    gi.imageView = view;
    gi.imageLayout = VK_IMAGE_LAYOUT_GENERAL;
    VkWriteDescriptorSet w{};
    w.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    w.dstSet = set;
    w.dstBinding = 2;
    w.descriptorCount = 1;
    w.descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
    w.pImageInfo = &gi;
    vkd.UpdateDescriptorSets(dev_, 1, &w, 0, nullptr);

    // The mask buffer was written by the host worker; make it visible to the compute stage.
    VkMemoryBarrier mb{};
    mb.sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
    mb.srcAccessMask = VK_ACCESS_HOST_WRITE_BIT;
    mb.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    vkd.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_HOST_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                           0, 1, &mb, 0, nullptr, 0, nullptr);

    VkImageMemoryBarrier b = generalBarrier(image, VK_ACCESS_SHADER_WRITE_BIT,
                                            VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT);
    vkd.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                           0, 0, nullptr, 0, nullptr, 1, &b);

    vkd.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, blendPipe_);
    vkd.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, blendPipeLayout_, 0, 1, &set, 0, nullptr);
    const uint32_t gx = (extent_.width + 31u) / 32u;
    const uint32_t gy = (extent_.height + 31u) / 32u;
    vkd.CmdDispatch(cmd, gx, gy, 1);
    static uint64_t blendCalls = 0;
    const uint64_t bc = ++blendCalls;
    if (bc <= 2 || bc % 1200 == 0) logi("blend #%llu %ux%u", (unsigned long long)bc, extent_.width, extent_.height);
    return true;
}

void LsfgBacteriaVk::forgetTargets() {
    // Blend target views are updated per dispatch; nothing cached.
}

void LsfgBacteriaVk::destroy() {
    if (dev_ == VK_NULL_HANDLE) {
        initialized_ = false;
        bound_ = false;
        return;
    }
    if (blendPipe_) vkd.DestroyPipeline(dev_, blendPipe_, nullptr);
    if (packPlanesPipe_) vkd.DestroyPipeline(dev_, packPlanesPipe_, nullptr);
    if (packPipe_) vkd.DestroyPipeline(dev_, packPipe_, nullptr);
    if (blendPipeLayout_) vkd.DestroyPipelineLayout(dev_, blendPipeLayout_, nullptr);
    if (packPlanesLayout_) vkd.DestroyPipelineLayout(dev_, packPlanesLayout_, nullptr);
    if (packPipeLayout_) vkd.DestroyPipelineLayout(dev_, packPipeLayout_, nullptr);
    if (pool_) vkd.DestroyDescriptorPool(dev_, pool_, nullptr);
    if (blendLayout_) vkd.DestroyDescriptorSetLayout(dev_, blendLayout_, nullptr);
    if (packLayout_) vkd.DestroyDescriptorSetLayout(dev_, packLayout_, nullptr);
    if (blendModule_) vkd.DestroyShaderModule(dev_, blendModule_, nullptr);
    if (packPlanesModule_) vkd.DestroyShaderModule(dev_, packPlanesModule_, nullptr);
    if (packModule_) vkd.DestroyShaderModule(dev_, packModule_, nullptr);
    if (tempBuf_) vkd.DestroyBuffer(dev_, tempBuf_, nullptr);
    if (tempMem_) vkd.FreeMemory(dev_, tempMem_, nullptr);
    if (sampler_) vkd.DestroySampler(dev_, sampler_, nullptr);
    blendPipe_ = packPlanesPipe_ = packPipe_ = VK_NULL_HANDLE;
    blendPipeLayout_ = packPlanesLayout_ = packPipeLayout_ = VK_NULL_HANDLE;
    pool_ = VK_NULL_HANDLE;
    blendLayout_ = packLayout_ = VK_NULL_HANDLE;
    blendModule_ = packPlanesModule_ = packModule_ = VK_NULL_HANDLE;
    tempBuf_ = VK_NULL_HANDLE;
    tempMem_ = VK_NULL_HANDLE;
    sampler_ = VK_NULL_HANDLE;
    dev_ = VK_NULL_HANDLE;
    device_ = nullptr;
    initialized_ = false;
    bound_ = false;
    chain_ = nullptr;
    inBuf_ = outBuf_ = VK_NULL_HANDLE;
}

void LsfgBacteriaVk::abandon() {
    // Device is going away with work still in flight: forget handles without destroying.
    blendPipe_ = packPlanesPipe_ = packPipe_ = VK_NULL_HANDLE;
    blendPipeLayout_ = packPlanesLayout_ = packPipeLayout_ = VK_NULL_HANDLE;
    pool_ = VK_NULL_HANDLE;
    blendLayout_ = packLayout_ = VK_NULL_HANDLE;
    blendModule_ = packPlanesModule_ = packModule_ = VK_NULL_HANDLE;
    tempBuf_ = VK_NULL_HANDLE;
    tempMem_ = VK_NULL_HANDLE;
    sampler_ = VK_NULL_HANDLE;
    dev_ = VK_NULL_HANDLE;
    device_ = nullptr;
    initialized_ = false;
    bound_ = false;
    chain_ = nullptr;
    inBuf_ = outBuf_ = VK_NULL_HANDLE;
}

}  // namespace lsfg
