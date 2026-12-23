#include <jni.h>
#include <cstdint>

#if defined(_MSC_VER) && (defined(_M_X64) || defined(_M_IX86))
#include <intrin.h>

static bool detect_avx2_fma() {
    int info[4] = {0, 0, 0, 0};
    __cpuid(info, 0);
    if (info[0] < 7) return false;

    int leaf1[4] = {0, 0, 0, 0};
    __cpuid(leaf1, 1);
    bool osxsave = (leaf1[2] & (1 << 27)) != 0;
    bool avx = (leaf1[2] & (1 << 28)) != 0;
    bool fma = (leaf1[2] & (1 << 12)) != 0;
    if (!osxsave || !avx || !fma) return false;

    unsigned long long xcr0 = _xgetbv(0);
    if ((xcr0 & 0x6) != 0x6) return false;

    int leaf7[4] = {0, 0, 0, 0};
    __cpuidex(leaf7, 7, 0);
    return (leaf7[1] & (1 << 5)) != 0;
}
#elif (defined(__GNUC__) || defined(__clang__)) && (defined(__x86_64__) || defined(__i386__))
#include <cpuid.h>

static uint64_t read_xcr0() {
    uint32_t eax = 0, edx = 0;
    __asm__ volatile("xgetbv" : "=a"(eax), "=d"(edx) : "c"(0));
    return ((uint64_t)edx << 32) | eax;
}

static bool detect_avx2_fma() {
    unsigned int max_leaf = __get_cpuid_max(0, nullptr);
    if (max_leaf < 7) return false;

    unsigned int eax = 0, ebx = 0, ecx = 0, edx = 0;
    if (!__get_cpuid(1, &eax, &ebx, &ecx, &edx)) return false;
    bool osxsave = (ecx & (1u << 27)) != 0;
    bool avx = (ecx & (1u << 28)) != 0;
    bool fma = (ecx & (1u << 12)) != 0;
    if (!osxsave || !avx || !fma) return false;

    if ((read_xcr0() & 0x6ULL) != 0x6ULL) return false;

    eax = ebx = ecx = edx = 0;
    __get_cpuid_count(7, 0, &eax, &ebx, &ecx, &edx);
    return (ebx & (1u << 5)) != 0;
}
#else
static bool detect_avx2_fma() {
    return false;
}
#endif

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_hasAvx2(JNIEnv*, jclass) {
    return detect_avx2_fma() ? JNI_TRUE : JNI_FALSE;
}
