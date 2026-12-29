#include <vulkan/vulkan.h>
#include <stdarg.h>
#include <stdio.h>
#include <android/log.h>
extern "C" {
void droiddeck_log(const char* tag, const char* fmt, ...) __attribute__((format(printf, 2, 3)));
void vkp_framegen_set_lsfg_game(unsigned generation) { (void)generation; }
unsigned vkp_framegen_applied_lsfg_game(void) { return 0; }
int vkp_queue_supported(void) { return 0; }
int vkp_pass_can_queue(void) { return 0; }
VkFence vkp_pass_queue(void) { return VK_NULL_HANDLE; }
void vkp_queue_settle(void) {}
int vkp_completion_unknown(void) { return 0; }
void vkp_effects_forget_image(VkImage img) { (void)img; }
void droiddeck_log(const char* tag, const char* fmt, ...) {
  va_list ap; va_start(ap, fmt);
  __android_log_vprint(ANDROID_LOG_INFO, tag, fmt, ap);
  va_end(ap);
}
}
