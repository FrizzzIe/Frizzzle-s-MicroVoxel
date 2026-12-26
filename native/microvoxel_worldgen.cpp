#include <jni.h>
#include <immintrin.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <vector>

namespace {

constexpr double TAU = 6.283185307179586;

static inline double fast_hypot(double a, double b) {
    return std::sqrt(a * a + b * b);
}

static inline uint64_t cliff_hash(int64_t a, int64_t b, int64_t c, int64_t salt) {
    uint64_t h = (uint64_t)a * 0x9E3779B97F4A7C15ULL
               ^ (uint64_t)b * 0xC2B2AE3D27D4EB4FULL
               ^ (uint64_t)c * 0x165667B19E3779F9ULL
               ^ (uint64_t)salt * 0x27D4EB2F165667C5ULL;
    h ^= h >> 32;
    h *= 0xD6E8FEB86659FD93ULL;
    h ^= h >> 32;
    h *= 0xD6E8FEB86659FD93ULL;
    return h ^ (h >> 32);
}

static inline double unit_u64(uint64_t v) {
    return (double)(v >> 11) * 0x1.0p-53;
}

static inline double unit_seed(int64_t seed, int64_t salt) {
    return unit_u64(cliff_hash(0, 0, seed, salt));
}

static inline double geo_unit(int64_t seed, int64_t a, int64_t b, int64_t salt) {
    return unit_seed((int64_t)cliff_hash(a, b, seed, salt), 0);
}

static inline double clamp_d(double v, double lo, double hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

static inline double lerp_d(double a, double b, double t) {
    return a + (b - a) * t;
}

static inline double smooth_d(double t) {
    t = clamp_d(t, 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

static inline int64_t floor_l(double x) {
    return (int64_t)std::floor(x);
}

static inline int32_t floor_i(double x) {
    return (int32_t)std::floor(x);
}

static inline int64_t jround_d(double x) {
    return (int64_t)std::floor(x + 0.5);
}

static inline double cliff_unit(int64_t value, int64_t seed, int64_t salt) {
    return unit_u64(cliff_hash(value, seed, 0, salt));
}

static inline uint64_t mix64_fast(uint64_t key) {
    return (key ^ (key >> 33)) * 0xC2B2AE3D27D4EB4FULL;
}

static inline uint64_t grid_key(int32_t x, int32_t y, int32_t z) {
    return ((uint64_t)(int64_t)x & 0xFFFFFFULL)
         | (((uint64_t)(int64_t)z & 0xFFFFFFULL) << 24)
         | (((uint64_t)(int64_t)y & 0xFFFFULL) << 48);
}

static inline double relief_weight(double slope) {
    constexpr double GENTLE = 2.5, SHEER = 3.5;
    if (!(slope > GENTLE)) return 0.0;
    if (slope >= SHEER) return 1.0;
    double part = (slope - GENTLE) / (SHEER - GENTLE);
    return part * part * (3.0 - 2.0 * part);
}

static inline double wall_steep(double slope) {
    return smooth_d((slope - 4.5) / 2.5);
}

// ---------- MacroErosion ----------
static inline double bspline(double t, int i) {
    double u = 1.0 - t;
    switch (i) {
        case 0: return u * u * u / 6.0;
        case 1: return (3.0 * t * t * t - 6.0 * t * t + 4.0) / 6.0;
        case 2: return (-3.0 * t * t * t + 3.0 * t * t + 3.0 * t + 1.0) / 6.0;
        default: return t * t * t / 6.0;
    }
}

static inline double dbspline(double t, int i) {
    double u = 1.0 - t;
    switch (i) {
        case 0: return -u * u / 2.0;
        case 1: return (9.0 * t * t - 12.0 * t) / 6.0;
        case 2: return (-9.0 * t * t + 6.0 * t + 3.0) / 6.0;
        default: return t * t / 2.0;
    }
}

// 4-wide AVX2 double-precision sincos (Cody-Waite reduction + degree-15/14 FMA Horner, error < 1e-14).
static inline void avx2_sincos_pd(__m256d x, __m256d& out_sin, __m256d& out_cos) {
    const __m256d inv_pio2 = _mm256_set1_pd(0.63661977236758134307553505349006);
    const __m256d pio2_1   = _mm256_set1_pd(1.57079632673412561417e+00);
    const __m256d pio2_2   = _mm256_set1_pd(6.07710050650619224932e-11);
    const __m256d pio2_3   = _mm256_set1_pd(2.02226624879595063154e-21);

    __m256d q_d = _mm256_round_pd(_mm256_mul_pd(x, inv_pio2), _MM_FROUND_TO_NEAREST_INT | _MM_FROUND_NO_EXC);
    __m256d r = _mm256_fnmadd_pd(q_d, pio2_1, x);
    r = _mm256_fnmadd_pd(q_d, pio2_2, r);
    r = _mm256_fnmadd_pd(q_d, pio2_3, r);

    __m256d r2 = _mm256_mul_pd(r, r);

    // sin(r) = r + r * r2 * P_sin(r2)
    __m256d ps = _mm256_set1_pd(-7.64716373181981647590e-13);
    ps = _mm256_fmadd_pd(ps, r2, _mm256_set1_pd( 1.60590438368216145994e-10));
    ps = _mm256_fmadd_pd(ps, r2, _mm256_set1_pd(-2.50521083854417187751e-08));
    ps = _mm256_fmadd_pd(ps, r2, _mm256_set1_pd( 2.75573192239858906526e-06));
    ps = _mm256_fmadd_pd(ps, r2, _mm256_set1_pd(-1.98412698412698412698e-04));
    ps = _mm256_fmadd_pd(ps, r2, _mm256_set1_pd( 8.33333333333333333333e-03));
    ps = _mm256_fmadd_pd(ps, r2, _mm256_set1_pd(-1.66666666666666666667e-01));
    __m256d sin_r = _mm256_fmadd_pd(_mm256_mul_pd(r, r2), ps, r);

    // cos(r) = 1 + r2 * P_cos(r2)
    __m256d pc = _mm256_set1_pd(-1.14707455977297247139e-11);
    pc = _mm256_fmadd_pd(pc, r2, _mm256_set1_pd( 2.08767569878680989792e-09));
    pc = _mm256_fmadd_pd(pc, r2, _mm256_set1_pd(-2.75573192239858906526e-07));
    pc = _mm256_fmadd_pd(pc, r2, _mm256_set1_pd( 2.48015873015873015873e-05));
    pc = _mm256_fmadd_pd(pc, r2, _mm256_set1_pd(-1.38888888888888888889e-03));
    pc = _mm256_fmadd_pd(pc, r2, _mm256_set1_pd( 4.16666666666666666667e-02));
    pc = _mm256_fmadd_pd(pc, r2, _mm256_set1_pd(-5.00000000000000000000e-01));
    __m256d cos_r = _mm256_fmadd_pd(r2, pc, _mm256_set1_pd(1.0));

    __m256i qi = _mm256_cvtepi32_epi64(_mm256_cvtpd_epi32(q_d));
    __m256i one = _mm256_set1_epi64x(1);
    __m256i two = _mm256_set1_epi64x(2);
    __m256d swap_mask = _mm256_castsi256_pd(_mm256_cmpeq_epi64(_mm256_and_si256(qi, one), one));
    __m256d sin_sign  = _mm256_castsi256_pd(_mm256_slli_epi64(_mm256_and_si256(qi, two), 62));
    __m256d cos_sign  = _mm256_castsi256_pd(_mm256_slli_epi64(_mm256_and_si256(_mm256_add_epi64(qi, one), two), 62));

    out_sin = _mm256_xor_pd(_mm256_blendv_pd(sin_r, cos_r, swap_mask), sin_sign);
    out_cos = _mm256_xor_pd(_mm256_blendv_pd(cos_r, sin_r, swap_mask), cos_sign);
}

static inline double hsum256_pd(__m256d v) {
    __m128d lo = _mm256_castpd256_pd128(v);
    __m128d hi = _mm256_extractf128_pd(v, 1);
    __m128d s = _mm_add_pd(lo, hi);
    return _mm_cvtsd_f64(_mm_add_sd(s, _mm_unpackhi_pd(s, s)));
}

static inline void erosion_waves(int64_t seed, double px, double pz, double cx, double cz, int octave, double* wave) {
    int ix = (int)std::floor(px);
    int iz = (int)std::floor(pz);
    constexpr double INV_RADIUS2 = 1.0 / 2.25;
    constexpr double RADIUS2 = 2.25;
    const __m256d v_px = _mm256_set1_pd(px);
    const __m256d v_pz = _mm256_set1_pd(pz);
    const __m256d v_r2 = _mm256_set1_pd(RADIUS2);
    const __m256d v_inv_r2 = _mm256_set1_pd(INV_RADIUS2);
    const __m256d v_one = _mm256_set1_pd(1.0);
    const __m256d v_zero = _mm256_setzero_pd();
    const __m256d v_tcx = _mm256_set1_pd(TAU * cx);
    const __m256d v_tcz = _mm256_set1_pd(TAU * cz);

    __m256d acc_val = v_zero;
    __m256d acc_ws  = v_zero;
    __m256d acc_tot = v_zero;

    for (int oz = -1; oz <= 2; oz++) {
        alignas(32) double qx_arr[4], qz_arr[4];
        int64_t zz = (int64_t)iz + oz;
        for (int ox = -1; ox <= 2; ox++) {
            int64_t xx = (int64_t)ix + ox;
            uint64_t h = cliff_hash(xx, zz, seed, 300 + octave);
            qx_arr[ox + 1] = (double)xx + 0.25 + 0.5 * ((double)(h >> 40) * 0x1.0p-24);
            qz_arr[ox + 1] = (double)zz + 0.25 + 0.5 * ((double)((h >> 16) & 0xFFFFFFULL) * 0x1.0p-24);
        }
        __m256d v_qx = _mm256_load_pd(qx_arr);
        __m256d v_qz = _mm256_load_pd(qz_arr);
        __m256d v_rx = _mm256_sub_pd(v_px, v_qx);
        __m256d v_rz = _mm256_sub_pd(v_pz, v_qz);
        __m256d v_d2 = _mm256_fmadd_pd(v_rx, v_rx, _mm256_mul_pd(v_rz, v_rz));
        __m256d cmp = _mm256_cmp_pd(v_d2, v_r2, _CMP_LT_OQ);
        if (!_mm256_movemask_pd(cmp)) continue;

        __m256d v_t = _mm256_fnmadd_pd(v_d2, v_inv_r2, v_one);
        __m256d v_w = _mm256_and_pd(_mm256_mul_pd(_mm256_mul_pd(v_t, v_t), v_t), cmp);
        __m256d v_phase = _mm256_fmadd_pd(v_rx, v_tcx, _mm256_mul_pd(v_rz, v_tcz));
        __m256d v_sin, v_cos;
        avx2_sincos_pd(v_phase, v_sin, v_cos);

        acc_val = _mm256_fmadd_pd(v_w, v_cos, acc_val);
        acc_ws  = _mm256_fmadd_pd(v_w, v_sin, acc_ws);
        acc_tot = _mm256_fmadd_pd(v_w, v_w, acc_tot);
    }
    double total = std::sqrt(hsum256_pd(acc_tot));
    double inv_total = 1.0 / total;
    double ws_sum = hsum256_pd(acc_ws);
    wave[0] = hsum256_pd(acc_val) * inv_total;
    wave[1] = -ws_sum * (TAU * cx) * inv_total;
    wave[2] = -ws_sum * (TAU * cz) * inv_total;
}

// ---------- Passages ----------
static inline double facet_d(double t, int64_t salt) {
    int i = (int)std::floor(t);
    double f = t - i;
    double a = unit_u64(cliff_hash(i, 0, 0, salt)) * 2.0 - 1.0;
    double b = unit_u64(cliff_hash(i + 1, 0, 0, salt)) * 2.0 - 1.0;
    return lerp_d(a, b, f);
}

static inline bool passage_core(double px, double py, double pz, double dx, double dy, double dz,
                                double ex, double ey, double ez) {
    double lo = 0.0, hi = 1.0;
    double vs[3] = {px, py, pz};
    double ds[3] = {dx, dy, dz};
    double es[3] = {ex, ey, ez};
    for (int axis = 0; axis < 3; axis++) {
        double v = vs[axis], d = ds[axis], e = es[axis];
        if (std::abs(d) < 1e-10) {
            if (std::abs(v) > e) return false;
        } else {
            double a = (v - e) / d, b = (v + e) / d;
            double mn = a < b ? a : b;
            double mx = a > b ? a : b;
            if (mn > lo) lo = mn;
            if (mx < hi) hi = mx;
            if (lo > hi) return false;
        }
    }
    return true;
}

static inline int terrain_fine_index(int ex, int ez) {
    return ex + 8 * ez;
}

// Submerged segment stride = 48:
// 0..2: aCenterX/Y/Z, 3..5: lineX/Y/Z, 6..8: minX/Y/Z, 9..11: maxX/Y/Z,
// 12..14: aUp, 15..17: bUp, 18..20: aRight, 21..23: bRight, 24..26: aForward,
// 27: length2, 28..30: cx/cy/cz, 31: cornerReachSq, 32: reach, 33: reachSq,
// 34: sqrtCornerPlusEighths, 35: withinBlockSq, 36: thick, 37: wide, 38: turnUp, 39: turnRight,
// 40: aAlong, 41: bAlong, 42: aWidth, 43: bWidth, 44: aAperture, 45: bAperture
static inline bool submerged_reaches(const double* g, double qx, double qy, double qz) {
    constexpr double EIGHTHS = 0.10825317547305485 + 1e-6; // sqrt(3)/16 + 1e-6
    double t = clamp_d(((qx - g[0]) * g[3] + (qy - g[1]) * g[4] + (qz - g[2]) * g[5]) / g[27], 0.0, 1.0);
    double s = 1.0 - t;
    double dx = qx - (g[0] + g[3] * t);
    double dy = qy - (g[1] + g[4] * t);
    double dz = qz - (g[2] + g[5] * t);
    double far = std::sqrt(dx * dx + dy * dy + dz * dz);
    if (far <= g[34]) return true;
    if (far > g[32] + EIGHTHS) return false;
    double upDot = std::abs(dx * (g[12] * s + g[15] * t) + dy * (g[13] * s + g[16] * t) + dz * (g[14] * s + g[17] * t));
    if (upDot > g[36] + EIGHTHS * (1.0 + far * g[38])) return false;
    double rightDot = std::abs(dx * (g[18] * s + g[21] * t) + dy * (g[19] * s + g[22] * t) + dz * (g[20] * s + g[23] * t));
    if (rightDot > g[37] + EIGHTHS * (1.0 + far * g[39])) return false;
    double fwdDot = std::abs(dx * g[24] + dy * g[25] + dz * g[26]);
    return fwdDot <= 0.85 + EIGHTHS;
}

static inline bool submerged_opens(const double* g, int64_t salt, double x, double y, double z) {
    if (x < g[6] - 2.8 || x > g[9] + 2.8 || y < g[7] - 2.8 || y > g[10] + 2.8 || z < g[8] - 2.8 || z > g[11] + 2.8) {
        return false;
    }
    double t = clamp_d(((x - g[0]) * g[3] + (y - g[1]) * g[4] + (z - g[2]) * g[5]) / g[27], 0.0, 1.0);
    double dx = x - (g[0] + g[3] * t);
    double dy = y - (g[1] + g[4] * t);
    double dz = z - (g[2] + g[5] * t);
    double d2 = dx * dx + dy * dy + dz * dz;
    if (d2 <= g[31] && passage_core(x - g[0], y - g[1], z - g[2], g[3], g[4], g[5], g[28], g[29], g[30])) {
        return true;
    }
    if (d2 > g[33]) return false;
    double fwd = dx * g[24] + dy * g[25] + dz * g[26];
    if (std::abs(fwd) > 0.85) return false;
    double s = 1.0 - t;
    double ux = g[12] * s + g[15] * t, uy = g[13] * s + g[16] * t, uz = g[14] * s + g[17] * t;
    if (std::abs(dx * ux + dy * uy + dz * uz) >= g[36]) return false;
    double rx = g[18] * s + g[21] * t, ry = g[19] * s + g[22] * t, rz = g[20] * s + g[23] * t;
    if (std::abs(dx * rx + dy * ry + dz * rz) > g[37]) return false;
    double invR = 1.0 / std::sqrt(rx * rx + ry * ry + rz * rz);
    double invU = 1.0 / std::sqrt(ux * ux + uy * uy + uz * uz);
    double r = dx * (rx * invR) + dy * (ry * invR) + dz * (rz * invR);
    double u = dx * (ux * invU) + dy * (uy * invU) + dz * (uz * invU);
    double along = lerp_d(g[40], g[41], t);
    double w = lerp_d(g[42], g[43], t) + 0.16 * facet_d(along / 3.1, salt + 6);
    if (std::abs(r) > w) return false;
    double offset = 0.11 * facet_d(along / 2.7 + r / 2.2, salt + 8);
    double h = lerp_d(g[44], g[45], t) * (1.0 - 0.46 * std::pow(std::abs(r) / w, 1.3));
    h += 0.08 * facet_d(along / 1.9 - r / 1.7, salt + 9);
    return std::abs(u - offset) < h;
}

// Squeeze segment stride = 32:
// 0..2: afx/y/z, 3..5: lx/y/z, 6: lxz2, 7: l3d2,
// 8..10: minX/Y/Z, 11..13: maxX/Y/Z, 14: reach,
// 15..17: arx/y/z, 18..20: brx/y/z,
// 21: aAlong, 22: bAlong, 23: aWidth, 24: bWidth, 25: aHeight, 26: bHeight
static inline bool squeeze_opens(const double* g, int64_t salt, double px, double py, double pz) {
    double reach = g[14];
    if (px < g[8] - reach || px > g[11] + reach
            || py < g[9] - reach || py > g[12] + reach
            || pz < g[10] - reach || pz > g[13] + reach) {
        return false;
    }
    constexpr double SIDE = 0.425 + 0.1875 + 0.0125;
    constexpr double HALF_HEADROOM = (0.69 + 0.1875 + 0.1875 + 0.0625) / 2.0;
    if (passage_core(px - g[0], py - g[1] - HALF_HEADROOM, pz - g[2], g[3], g[4], g[5], SIDE, HALF_HEADROOM, SIDE)) {
        return true;
    }
    double dx = px - g[0], dz = pz - g[2];
    double t = clamp_d((dx * g[3] + dz * g[5]) / g[6], 0.0, 1.0);
    double qy = g[1] + g[4] * t;
    double v = py - qy;
    if (v < 0.0) return false;
    double qx = g[0] + g[3] * t, qz = g[2] + g[5] * t;
    double s = 1.0 - t;
    double rrx = g[15] * s + g[18] * t, rry = g[16] * s + g[19] * t, rrz = g[17] * s + g[20] * t;
    double invR = 1.0 / std::sqrt(rrx * rrx + rry * rry + rrz * rrz);
    double rx = rrx * invR, rz = rrz * invR;
    double hx = px - qx, hz = pz - qz;
    double r = hx * rx + hz * rz, f = hx * rz - hz * rx;
    double along = lerp_d(g[21], g[22], t);
    double off = 0.28 * facet_d(along / 2.6, salt + 6);
    double w = lerp_d(g[23], g[24], t) * (1.0 + 0.12 * facet_d(along / 1.3 + v / 1.1, salt + 7));
    double h = lerp_d(g[25], g[26], t) + 0.22 * facet_d(along / 1.7 - r / 1.4, salt + 8);
    double across = fast_hypot(r - off, f) / w, up = (v - h / 2.0) / (h / 2.0);
    if (across > 1.0 || up > 1.0) return false;
    double upTerm = up < 0.0 ? (up * up) * (up * up) : std::pow(up, 2.2);
    return std::pow(across, 2.4) + upTerm <= 1.0;
}

// ---------- CliffGeology ----------
struct Band {
    int64_t index;
    int64_t boundary;
    double above;
    double width;
    double fraction;
    double distance;
};

static inline double geo_boundary(int64_t seed, int64_t index, double spacing, int64_t salt) {
    return (index + (geo_unit(seed, index, 0, salt) - 0.5) * 0.55) * spacing;
}

static inline Band geo_band(int64_t seed, double coordinate, double spacing, int64_t salt) {
    int64_t index = floor_l(coordinate / spacing);
    double low = geo_boundary(seed, index, spacing, salt);
    if (coordinate < low) { index--; low = geo_boundary(seed, index, spacing, salt); }
    double high = geo_boundary(seed, index + 1, spacing, salt);
    if (coordinate >= high) { index++; low = high; high = geo_boundary(seed, index + 1, spacing, salt); }
    double above = coordinate - low, width = high - low;
    bool lower = above < high - coordinate;
    double d_hi = high - coordinate;
    return {index, lower ? index : index + 1, above, width, above / width, above < d_hi ? above : d_hi};
}

struct GeoProvince {
    int64_t seed;
    int kind;
    double x, z, cosine, sine, dipU, dipV, bed, joint;
    int64_t nIx[6], nIy[6];
    bool nValid[6];
    double nCorners[24];
    int64_t basaltCol = 0, basaltRow = 0;
    bool basaltValid = false;
    double basaltSpacing = 0.0, basaltBrokenBed = 0.0;
    double basaltCx[9] = {}, basaltCz[9] = {};

    void init(int64_t s, int k, double px, double pz) {
        seed = s; kind = k; x = px; z = pz;
        double angle = unit_seed(s, 3) * TAU;
        cosine = std::cos(angle);
        sine = std::sin(angle);
        dipU = (unit_seed(s, 4) - 0.5) * 0.36;
        dipV = (unit_seed(s, 5) - 0.5) * 0.22;
        bed = 3.5 + 3.0 * unit_seed(s, 6);
        joint = 6.0 + 5.0 * unit_seed(s, 7);
        basaltSpacing = 2.6 + 1.2 * unit_seed(s, 60);
        basaltBrokenBed = 8.0 + 3.0 * unit_seed(s, 64);
        basaltValid = false;
        std::memset(nValid, 0, sizeof(nValid));
    }

    double cached_noise(int slot, double nx, double ny, int64_t salt) {
        int64_t ix = floor_l(nx), iy = floor_l(ny);
        int base = slot * 4;
        if (!nValid[slot] || nIx[slot] != ix || nIy[slot] != iy) {
            nCorners[base]     = geo_unit(seed, ix, iy, salt);
            nCorners[base + 1] = geo_unit(seed, ix + 1, iy, salt);
            nCorners[base + 2] = geo_unit(seed, ix, iy + 1, salt);
            nCorners[base + 3] = geo_unit(seed, ix + 1, iy + 1, salt);
            nIx[slot] = ix;
            nIy[slot] = iy;
            nValid[slot] = true;
        }
        double fx = smooth_d(nx - ix), fy = smooth_d(ny - iy);
        return lerp_d(lerp_d(nCorners[base], nCorners[base + 1], fx),
                      lerp_d(nCorners[base + 2], nCorners[base + 3], fx), fy);
    }

    double crack(const Band& b, double width, double depth, int64_t layer, int64_t salt) const {
        if (geo_unit(seed, b.boundary, layer, salt) > 0.5) return 0.0;
        return depth * (1.0 - smooth_d(b.distance / width));
    }

    double sandstone(double u, double y, double v, double broad) {
        double height = y + dipU * u + dipV * v + 0.45 * cached_noise(2, u / 48.0, v / 48.0, 22);
        Band layer = geo_band(seed, height, bed, 30);
        double resistance = geo_unit(seed, layer.index, 0, 31);
        double face = resistance < 0.28 ? -1.65 : resistance < 0.58 ? -0.75 : 0.35;
        face -= 0.4 * broad;
        face -= 0.45 * (1.0 - smooth_d(layer.above / 0.65));
        Band jointA = geo_band(seed, u + 0.08 * y + 0.45 * cached_noise(3, v * 0.03125, y * 0.03125, 32), joint, 33);
        Band jointB = geo_band(seed, v - 0.12 * y, joint * 1.35, 34);
        face -= crack(jointA, 0.3, 0.4, layer.index, 35);
        face -= crack(jointB, 0.25, 0.3, layer.index, 36);
        return face;
    }

    double granite(double u, double y, double v, double broad) {
        Band a = geo_band(seed, u + 0.17 * y + 0.6 * cached_noise(4, v / 40.0, y / 40.0, 40), joint * 1.8, 41);
        Band b = geo_band(seed, v - 0.13 * y, joint * 2.15, 42);
        Band sheet = geo_band(seed, y + 0.18 * u - 0.08 * v, bed * 2.8, 43);
        int64_t panel = (int64_t)cliff_hash(a.index, b.index, seed, sheet.index ^ 44);
        double face = 0.18 - 1.65 * unit_seed(panel, 0) - 0.5 * broad;
        face += (a.fraction - 0.5) * 0.28 + (sheet.fraction - 0.5) * 0.2;
        face -= crack(a, 0.3, 0.55, 0, 45);
        face -= crack(b, 0.25, 0.35, 0, 46);
        face -= crack(sheet, 0.25, 0.25, 0, 47);
        return face;
    }

    double limestone(double u, double y, double v, double broad) {
        Band layer = geo_band(seed, y + dipU * u * 0.6 + dipV * v * 0.6, bed * 1.6, 50);
        Band channel = geo_band(seed, u + 0.07 * v + 0.3 * cached_noise(5, y / 48.0, v / 48.0, 51), joint * 1.5, 52);
        double channelWidth = 0.9 + 0.8 * geo_unit(seed, channel.boundary, 0, 53);
        double active = geo_unit(seed, channel.boundary, 0, 57) < 0.65 ? 1.0 : 0.65;
        double face = -0.15 - 0.7 * broad - 0.25 * geo_unit(seed, layer.index, 0, 54);
        double s = 1.0 - smooth_d(channel.distance / channelWidth);
        face -= 1.6 * active * (s * s);
        face -= 0.1 * (1.0 - smooth_d(layer.distance / 0.4));
        Band cavern = geo_band(seed, y + dipU * u * 0.4, 13.0, 55);
        int64_t pocket = (int64_t)cliff_hash(channel.boundary, cavern.index, seed, 56);
        if (active == 1.0 && unit_seed(pocket, 0) < 0.18) {
            double vertical = (cavern.fraction - (0.35 + 0.3 * unit_seed(pocket, 1))) * cavern.width;
            double horizontal = channel.distance - (0.6 + unit_seed(pocket, 2));
            double ellipse = horizontal * horizontal / 5.0 + vertical * vertical / 6.0;
            face -= 0.9 * (1.0 - smooth_d(ellipse));
        }
        return face;
    }

    double basalt(double u, double y, double v, double broad) {
        double spacing = basaltSpacing;
        double px = (u + y * 0.025) / spacing, pz = (v - y * 0.018) / spacing;
        int64_t row = floor_l(pz / 0.8660254037844386), column = floor_l(px);
        if (!basaltValid || column != basaltCol || row != basaltRow) {
            int bi = 0;
            for (int64_t dz = -1; dz <= 1; dz++) {
                for (int64_t dx = -1; dx <= 1; dx++, bi++) {
                    int64_t iz = row + dz, ix = column + dx;
                    basaltCx[bi] = ix + (iz & 1) * 0.5 + 0.14 * (geo_unit(seed, ix, iz, 61) - 0.5);
                    basaltCz[bi] = iz * 0.8660254037844386 + 0.14 * (geo_unit(seed, ix, iz, 62) - 0.5);
                }
            }
            basaltCol = column; basaltRow = row; basaltValid = true;
        }
        double best = HUGE_VAL, sx = 0.0, sz = 0.0;
        int64_t chosenX = 0, chosenZ = 0;
        double bd[9];
        int bi = 0;
        for (int64_t dz = -1; dz <= 1; dz++) {
            for (int64_t dx = -1; dx <= 1; dx++, bi++) {
                double cx = basaltCx[bi], cz = basaltCz[bi];
                double distance = (cx - px) * (cx - px) + (cz - pz) * (cz - pz);
                bd[bi] = distance;
                if (distance < best) { best = distance; sx = cx; sz = cz; chosenX = column + dx; chosenZ = row + dz; }
            }
        }
        double edge = HUGE_VAL;
        for (int64_t dz = -1; dz <= 1; dz++) {
            for (int64_t dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0) continue;
                int64_t iz = chosenZ + dz, ix = chosenX + dx;
                int64_t ox = ix - column + 1, oz = iz - row + 1;
                double cx, cz, distance;
                if (ox >= 0 && ox <= 2 && oz >= 0 && oz <= 2) {
                    int k = (int)(oz * 3 + ox);
                    cx = basaltCx[k]; cz = basaltCz[k]; distance = bd[k];
                } else {
                    cx = ix + (iz & 1) * 0.5 + 0.14 * (geo_unit(seed, ix, iz, 61) - 0.5);
                    cz = iz * 0.8660254037844386 + 0.14 * (geo_unit(seed, ix, iz, 62) - 0.5);
                    distance = (cx - px) * (cx - px) + (cz - pz) * (cz - pz);
                }
                double cand = (distance - best) / (2.0 * fast_hypot(cx - sx, cz - sz)) * spacing;
                if (cand < edge) edge = cand;
            }
        }
        int64_t columnSeed = (int64_t)cliff_hash(chosenX, chosenZ, seed, 63);
        double face = 0.15 - 0.6 * unit_seed(columnSeed, 0) - 0.55 * broad;
        face -= 0.65 * (1.0 - smooth_d(edge / 0.22));
        Band broken = geo_band(seed, y + 0.05 * u, basaltBrokenBed, 65);
        face -= 0.22 * (1.0 - smooth_d(broken.distance / 0.16));
        if (geo_unit(columnSeed, broken.index, 0, 66) < 0.13) face -= 1.1;
        return face;
    }

    double relief(double wx, double wy, double wz) {
        double u = cosine * wx + sine * wz, v = -sine * wx + cosine * wz;
        double broad = 0.65 * cached_noise(0, u / 30.0, wy / 24.0, 20) + 0.35 * cached_noise(1, v / 36.0, wy / 28.0, 21);
        switch (kind) {
            case 0: return sandstone(u, wy, v, broad);
            case 1: return granite(u, wy, v, broad);
            case 2: return limestone(u, wy, v, broad);
            default: return basalt(u, wy, v, broad);
        }
    }
};

struct GeoState {
    int64_t seed = 0;
    int forcedKind = -999;
    bool hasRegion = false;
    int64_t regionX = 0, regionZ = 0;
    GeoProvince forced;
    GeoProvince neighbors[9];
    double lastX = NAN, lastZ = NAN;
    int lastCount = 0;
    int lastFirstIdx = 0;
    double lastTotal = 1.0;
    double lastWeights[9] = {};
    bool hasSafeSingle = false;
    double safeMinX = 0.0, safeMaxX = 0.0, safeMinZ = 0.0, safeMaxZ = 0.0;

    void ensure(int64_t s, int fk) {
        if (seed == s && forcedKind == fk) return;
        seed = s;
        forcedKind = fk;
        hasRegion = false;
        hasSafeSingle = false;
        lastX = NAN; lastZ = NAN;
        if (fk >= 0) forced.init(s, fk, 0.0, 0.0);
    }

    void updateBlend(int64_t s, int fk, double x, double z) {
        ensure(s, fk);
        if (fk >= 0) return;
        if (hasSafeSingle && x >= safeMinX && x <= safeMaxX && z >= safeMinZ && z <= safeMaxZ) return;
        if (x == lastX && z == lastZ) return;
        constexpr double REGION = 256.0, TRANSITION = 32.0;
        int64_t rx = floor_l(x * (1.0 / REGION)), rz = floor_l(z * (1.0 / REGION));
        if (!hasRegion || rx != regionX || rz != regionZ) {
            int idx = 0;
            for (int64_t dz = -1; dz <= 1; dz++) {
                for (int64_t dx = -1; dx <= 1; dx++, idx++) {
                    int64_t px = rx + dx, pz = rz + dz;
                    uint64_t local = cliff_hash(px, pz, s, 10);
                    int k = (int)((local >> 32) & 3ULL);
                    neighbors[idx].init((int64_t)local, k,
                        (px + 0.25 + 0.5 * unit_seed((int64_t)local, 1)) * REGION,
                        (pz + 0.25 + 0.5 * unit_seed((int64_t)local, 2)) * REGION);
                }
            }
            regionX = rx; regionZ = rz; hasRegion = true;
            hasSafeSingle = false;
        }
        double dist2[9];
        double estimate = HUGE_VAL, secondEst = HUGE_VAL;
        for (int i = 0; i < 9; i++) {
            double dx = x - neighbors[i].x, dz = z - neighbors[i].z;
            double d2 = dx * dx + dz * dz;
            dist2[i] = d2;
            if (d2 < estimate) { secondEst = estimate; estimate = d2; }
            else if (d2 < secondEst) { secondEst = d2; }
        }
        double d1 = std::sqrt(estimate);
        double reach = d1 * (1.0 + 1E-9) + TRANSITION * (1.0 + 1E-9) + 1E-6;
        reach *= reach;
        int active = 0, onlyIdx = 0;
        for (int i = 0; i < 9; i++) {
            if (dist2[i] <= reach) { active++; onlyIdx = i; }
            else dist2[i] = HUGE_VAL;
        }
        if (active == 1) {
            lastX = x; lastZ = z;
            lastFirstIdx = onlyIdx;
            lastCount = 0;
            lastTotal = 1.0;
            double margin = (std::sqrt(secondEst) - d1 - TRANSITION - 0.01) * 0.35;
            if (margin > 0.25) {
                double rMinX = rx * REGION, rMaxX = (rx + 1) * REGION - 1E-5;
                double rMinZ = rz * REGION, rMaxZ = (rz + 1) * REGION - 1E-5;
                safeMinX = std::max(rMinX, x - margin);
                safeMaxX = std::min(rMaxX, x + margin);
                safeMinZ = std::max(rMinZ, z - margin);
                safeMaxZ = std::min(rMaxZ, z + margin);
                hasSafeSingle = (safeMinX <= safeMaxX && safeMinZ <= safeMaxZ);
            } else {
                hasSafeSingle = false;
            }
        } else {
            hasSafeSingle = false;
            double closest = HUGE_VAL;
            int first = 0;
            double dist[9];
            for (int i = 0; i < 9; i++) {
                if (dist2[i] == HUGE_VAL) { dist[i] = HUGE_VAL; continue; }
                double d = std::sqrt(dist2[i]);
                dist[i] = d;
                if (d < closest) { closest = d; first = i; }
            }
            double total = 1.0;
            for (int i = 0; i < 9; i++) {
                lastWeights[i] = 0.0;
                if (i == first) continue;
                lastWeights[i] = 1.0 - smooth_d((dist[i] - closest) * (1.0 / TRANSITION));
                total += lastWeights[i];
            }
            lastX = x; lastZ = z;
            lastFirstIdx = first;
            lastCount = 9;
            lastTotal = total;
        }
    }

    double relief(int64_t s, int fk, double x, double y, double z) {
        updateBlend(s, fk, x, z);
        if (fk >= 0) return clamp_d(forced.relief(x, y, z), -3.0, 0.5);
        if (lastCount == 0) {
            return clamp_d(neighbors[lastFirstIdx].relief(x, y, z), -3.0, 0.5);
        }
        double value = neighbors[lastFirstIdx].relief(x, y, z);
        for (int i = 0; i < 9; i++) {
            if (lastWeights[i] > 0.0) value += lastWeights[i] * neighbors[i].relief(x, y, z);
        }
        return clamp_d(value / lastTotal, -3.0, 0.5);
    }

    double structureStrength(int64_t s, int fk, double x, double z) {
        static constexpr double KIND_STRENGTH[4] = { 1.0, 0.8, 0.95, 0.75 };
        updateBlend(s, fk, x, z);
        if (fk >= 0) return KIND_STRENGTH[fk & 3];
        if (lastCount == 0) return KIND_STRENGTH[neighbors[lastFirstIdx].kind];
        double value = KIND_STRENGTH[neighbors[lastFirstIdx].kind];
        for (int i = 0; i < 9; i++) {
            if (lastWeights[i] > 0.0) value += lastWeights[i] * KIND_STRENGTH[neighbors[i].kind];
        }
        return value / lastTotal;
    }
};

thread_local GeoState tl_geo;

// ---------- CliffEnvelope / CliffPanels / CliffWall / CliffStructure / CliffRelief ----------

std::once_flag g_cliff_cb_once;
jclass g_cliffReliefClass = nullptr;
jmethodID g_fillNodesMid = nullptr;
jmethodID g_fillHeightNodesMid = nullptr;

static inline void ensure_cliff_callbacks(JNIEnv* jni) {
    std::call_once(g_cliff_cb_once, [jni]() {
        jclass localCls = jni->FindClass("dev/microvoxel/worldgen/cliff/CliffRelief");
        if (localCls) {
            g_cliffReliefClass = (jclass)jni->NewGlobalRef(localCls);
            g_fillNodesMid = jni->GetStaticMethodID(
                g_cliffReliefClass,
                "fillEnvelopeNodes",
                "(Ldev/microvoxel/worldgen/cliff/CliffEnvelope;I[I[D)V");
            g_fillHeightNodesMid = jni->GetStaticMethodID(
                g_cliffReliefClass,
                "fillHeightNodes",
                "(Ldev/microvoxel/worldgen/cliff/CliffEnvelope;I[I[D)V");
            jni->DeleteLocalRef(localCls);
        }
    });
}

struct EnvCallCtx {
    JNIEnv* jni;
    jobject envObj;
    jintArray missCoordsArr;
    jdoubleArray missValuesArr;
    bool* aborted;
};

struct CliffHeightCache2D {
    static constexpr int SIZE = 65536, MASK = SIZE - 1, CLEAR = SIZE / 2;
    int64_t worldId = -1;
    uint64_t keys[SIZE] = {};
    double values[SIZE] = {};
    uint8_t present[SIZE] = {};
    int size = 0;

    void resetIfChanged(int64_t wid) {
        if (worldId == wid) return;
        worldId = wid;
        std::memset(present, 0, sizeof(present));
        size = 0;
    }

    static inline uint64_t key2d(int32_t x, int32_t z) {
        return ((uint64_t)(uint32_t)x << 32) | (uint32_t)z;
    }

    static inline int hash2d(uint64_t key) {
        uint64_t h = mix64_fast(key);
        return (int32_t)(h ^ (h >> 32));
    }

    void fetch4(const EnvCallCtx& ctx, int32_t wx0, int32_t wz0, int32_t step, double out[4]) {
        if (ctx.aborted && *ctx.aborted) {
            out[0] = out[1] = out[2] = out[3] = 0.0;
            return;
        }
        int32_t missCoords[8];
        uint64_t missKeys[4];
        int missCorners[4];
        int missCount = 0;

        for (int b = 0; b < 4; b++) {
            int32_t wx = wx0 + ((b & 1) ? step : 0);
            int32_t wz = wz0 + ((b & 2) ? step : 0);
            uint64_t k = key2d(wx, wz);
            int slot = hash2d(k) & MASK;
            bool found = false;
            while (present[slot]) {
                if (keys[slot] == k) {
                    out[b] = values[slot];
                    found = true;
                    break;
                }
                slot = (slot + 1) & MASK;
            }
            if (!found) {
                missCoords[missCount * 2] = wx;
                missCoords[missCount * 2 + 1] = wz;
                missKeys[missCount] = k;
                missCorners[missCount] = b;
                missCount++;
            }
        }

        if (missCount > 0) {
            if (ctx.aborted && *ctx.aborted) return;
            ensure_cliff_callbacks(ctx.jni);
            if (ctx.jni->ExceptionCheck()) {
                if (ctx.aborted) *ctx.aborted = true;
                return;
            }
            double missVals[4] = {};
            ctx.jni->SetIntArrayRegion(ctx.missCoordsArr, 0, missCount * 2, (const jint*)missCoords);
            if (ctx.jni->ExceptionCheck()) {
                if (ctx.aborted) *ctx.aborted = true;
                return;
            }
            ctx.jni->CallStaticVoidMethod(g_cliffReliefClass, g_fillHeightNodesMid, ctx.envObj, (jint)missCount, ctx.missCoordsArr, ctx.missValuesArr);
            if (ctx.jni->ExceptionCheck()) {
                if (ctx.aborted) *ctx.aborted = true;
                return;
            }
            ctx.jni->GetDoubleArrayRegion(ctx.missValuesArr, 0, missCount, missVals);
            if (ctx.jni->ExceptionCheck()) {
                if (ctx.aborted) *ctx.aborted = true;
                return;
            }

            for (int m = 0; m < missCount; m++) {
                uint64_t k = missKeys[m];
                double val = missVals[m];
                out[missCorners[m]] = val;
                if (size >= CLEAR) {
                    std::memset(present, 0, sizeof(present));
                    size = 0;
                }
                int slot = hash2d(k) & MASK;
                while (present[slot] && keys[slot] != k) {
                    slot = (slot + 1) & MASK;
                }
                if (!present[slot]) size++;
                keys[slot] = k;
                values[slot] = val;
                present[slot] = 1;
            }
        }
    }
};

thread_local CliffHeightCache2D tl_height2d;

struct CliffEnvCache {
    static constexpr int NODES = 8192, NODE_MASK = NODES - 1;
    static constexpr int CELL_CACHE = 2048, CELL_MASK = CELL_CACHE - 1;
    static constexpr double STEPS[9] = { 0.5, 1.0, 2.0, 4.0, 7.0, 10.0, 16.0, 24.0, 32.0 };

    int64_t id = -1;
    int width = 0, height = 0;
    bool dyadicW = false, dyadicH = false;
    double invW = 0.0, invH = 0.0;
    bool is2D = false;
    double yOffset2D = 0.0;

    uint64_t nodeKeys[NODES] = {};
    double nodeValues[NODES] = {};
    uint8_t nodePresent[NODES] = {};
    int nodeSize = 0;

    uint64_t cellKeys[CELL_CACHE] = {};
    double cellValues[CELL_CACHE * 8] = {};
    uint8_t cellPresent[CELL_CACHE] = {};
    uint64_t lastCellKey = 0;
    int lastCellSlot = -1;

    uint64_t cell2DKeys[CELL_CACHE] = {};
    double cell2DHeights[CELL_CACHE * 4] = {};
    uint8_t cell2DPresent[CELL_CACHE] = {};
    uint8_t cell2DFinite[CELL_CACHE] = {};
    uint64_t last2DKey = 0;
    int last2DSlot = -1;

    double lastRetreatX = NAN, lastRetreatY = 0.0, lastRetreatZ = 0.0, lastRetreatInX = 0.0, lastRetreatInZ = 0.0;
    double lastRetreatValue = 0.0, lastRetreatLimit = 0.0;
    bool lastRetreatExact = false;

    void resetIfChanged(int64_t newId, int w, int h) {
        if (!is2D && id == newId && width == w && height == h) return;
        is2D = false;
        yOffset2D = 0.0;
        id = newId;
        width = w;
        height = h;
        dyadicW = w > 0 && (w & (w - 1)) == 0;
        dyadicH = h > 0 && (h & (h - 1)) == 0;
        invW = w > 0 ? 1.0 / w : 0.0;
        invH = h > 0 ? 1.0 / h : 0.0;
        std::memset(nodePresent, 0, sizeof(nodePresent));
        nodeSize = 0;
        std::memset(cellPresent, 0, sizeof(cellPresent));
        lastCellSlot = -1;
        lastRetreatX = NAN;
    }

    void reset2DIfChanged(int64_t worldId, int w, int h, double yOff) {
        if (is2D && id == worldId && width == w && height == h && yOffset2D == yOff) return;
        is2D = true;
        yOffset2D = yOff;
        id = worldId;
        width = w;
        height = h;
        dyadicW = w > 0 && (w & (w - 1)) == 0;
        dyadicH = h > 0 && (h & (h - 1)) == 0;
        invW = w > 0 ? 1.0 / w : 0.0;
        invH = h > 0 ? 1.0 / h : 0.0;
        std::memset(nodePresent, 0, sizeof(nodePresent));
        nodeSize = 0;
        std::memset(cellPresent, 0, sizeof(cellPresent));
        lastCellSlot = -1;
        std::memset(cell2DPresent, 0, sizeof(cell2DPresent));
        last2DSlot = -1;
        lastRetreatX = NAN;
    }

    static inline int env_hash(uint64_t key) {
        uint64_t h = mix64_fast(key);
        return (int32_t)(h ^ (h >> 32));
    }

    void fillCell(const EnvCallCtx& ctx, int32_t ix, int32_t iy, int32_t iz, int cellSlot, uint64_t ckey) {
        if (ctx.aborted && *ctx.aborted) return;
        double* dst = &cellValues[cellSlot * 8];
        int32_t missCoords[24];
        uint64_t missKeys[8];
        int missCorners[8];
        int missCount = 0;

        for (int b = 0; b < 8; b++) {
            int32_t cx = ix + (b & 1);
            int32_t cy = iy + ((b >> 2) & 1);
            int32_t cz = iz + ((b >> 1) & 1);
            uint64_t nkey = grid_key(cx, cy, cz);
            int nfirst = env_hash(nkey) & NODE_MASK;
            int nslot = nfirst;
            bool found = false;
            while (nodePresent[nslot]) {
                if (nodeKeys[nslot] == nkey) {
                    dst[b] = nodeValues[nslot];
                    found = true;
                    break;
                }
                nslot = (nslot + 1) & NODE_MASK;
            }
            if (!found) {
                missCoords[missCount * 3] = cx;
                missCoords[missCount * 3 + 1] = cy;
                missCoords[missCount * 3 + 2] = cz;
                missKeys[missCount] = nkey;
                missCorners[missCount] = b;
                missCount++;
            }
        }

        if (missCount > 0) {
            if (ctx.aborted && *ctx.aborted) return;
            ensure_cliff_callbacks(ctx.jni);
            if (ctx.jni->ExceptionCheck()) {
                if (ctx.aborted) *ctx.aborted = true;
                return;
            }
            double missVals[8] = {};
            ctx.jni->SetIntArrayRegion(ctx.missCoordsArr, 0, missCount * 3, (const jint*)missCoords);
            if (ctx.jni->ExceptionCheck()) {
                if (ctx.aborted) *ctx.aborted = true;
                return;
            }
            ctx.jni->CallStaticVoidMethod(g_cliffReliefClass, g_fillNodesMid, ctx.envObj, (jint)missCount, ctx.missCoordsArr, ctx.missValuesArr);
            if (ctx.jni->ExceptionCheck()) {
                if (ctx.aborted) *ctx.aborted = true;
                return;
            }
            ctx.jni->GetDoubleArrayRegion(ctx.missValuesArr, 0, missCount, missVals);
            if (ctx.jni->ExceptionCheck()) {
                if (ctx.aborted) *ctx.aborted = true;
                return;
            }

            for (int m = 0; m < missCount; m++) {
                uint64_t nkey = missKeys[m];
                double val = missVals[m];
                dst[missCorners[m]] = val;
                if (nodeSize >= NODES / 2) {
                    std::memset(nodePresent, 0, sizeof(nodePresent));
                    nodeSize = 0;
                }
                int nfirst = env_hash(nkey) & NODE_MASK;
                int nslot = nfirst;
                while (nodePresent[nslot] && nodeKeys[nslot] != nkey) {
                    nslot = (nslot + 1) & NODE_MASK;
                }
                if (!nodePresent[nslot]) nodeSize++;
                nodeKeys[nslot] = nkey;
                nodeValues[nslot] = val;
                nodePresent[nslot] = 1;
            }
        }
        cellKeys[cellSlot] = ckey;
        cellPresent[cellSlot] = 1;
    }

    double sample(const EnvCallCtx& ctx, double x, double y, double z) {
        if (ctx.aborted && *ctx.aborted) return 0.0;
        double gx = (width == 1) ? x : (dyadicW ? x * invW : x / width);
        double gz = (width == 1) ? z : (dyadicW ? z * invW : z / width);
        int32_t ix = floor_i(gx), iz = floor_i(gz);
        double fx = gx - ix, fz = gz - iz;
        if (is2D) {
            uint64_t k2 = CliffHeightCache2D::key2d(ix, iz);
            int slot2;
            if (last2DSlot >= 0 && last2DKey == k2) {
                slot2 = last2DSlot;
            } else {
                slot2 = env_hash(k2) & CELL_MASK;
                if (!cell2DPresent[slot2] || cell2DKeys[slot2] != k2) {
                    double* dst4 = &cell2DHeights[slot2 * 4];
                    tl_height2d.fetch4(ctx, ix * width, iz * width, width, dst4);
                    if (ctx.aborted && *ctx.aborted) return 0.0;
                    cell2DKeys[slot2] = k2;
                    cell2DPresent[slot2] = 1;
                    cell2DFinite[slot2] = (std::isfinite(dst4[0]) && std::isfinite(dst4[1])
                                        && std::isfinite(dst4[2]) && std::isfinite(dst4[3])) ? 1 : 0;
                }
                last2DKey = k2;
                last2DSlot = slot2;
            }
            if (cell2DFinite[slot2]) {
                const double* hv = &cell2DHeights[slot2 * 4];
                double h = lerp_d(lerp_d(hv[0], hv[1], fx), lerp_d(hv[2], hv[3], fx), fz);
                return (h - (y - yOffset2D)) * 0.03125;
            }
        }
        double gy = dyadicH ? y * invH : y / height;
        int32_t iy = floor_i(gy);
        double fy = gy - iy;
        uint64_t key = grid_key(ix, iy, iz);
        int slot;
        if (lastCellSlot >= 0 && lastCellKey == key) {
            slot = lastCellSlot;
        } else {
            slot = env_hash(key) & CELL_MASK;
            if (!cellPresent[slot] || cellKeys[slot] != key) {
                fillCell(ctx, ix, iy, iz, slot, key);
                if (ctx.aborted && *ctx.aborted) return 0.0;
            }
            lastCellKey = key;
            lastCellSlot = slot;
        }
        const double* cv = &cellValues[slot * 8];
        double low = lerp_d(lerp_d(cv[0], cv[1], fx), lerp_d(cv[2], cv[3], fx), fz);
        double high = lerp_d(lerp_d(cv[4], cv[5], fx), lerp_d(cv[6], cv[7], fx), fz);
        return lerp_d(low, high, fy);
    }

    double retreat(const EnvCallCtx& ctx, double x, double y, double z, double inX, double inZ, double maximum) {
        if (x == lastRetreatX && y == lastRetreatY && z == lastRetreatZ && inX == lastRetreatInX && inZ == lastRetreatInZ) {
            if (lastRetreatExact) return clamp_d(lastRetreatValue, 0.0, maximum);
            if (maximum <= lastRetreatLimit) return maximum;
        }
        double previous = 0.0;
        double last = std::max(0.0, sample(ctx, x, y, z));
        for (double distance : STEPS) {
            double inside = sample(ctx, x + inX * distance, y, z + inZ * distance);
            if (!(inside > 0.0)) {
                double thickness = previous + (distance - previous) * last / (last - inside + 1.0E-12);
                double raw = std::max(0.0, (thickness - 6.0) * 0.25);
                lastRetreatX = x; lastRetreatY = y; lastRetreatZ = z;
                lastRetreatInX = inX; lastRetreatInZ = inZ;
                lastRetreatValue = raw;
                lastRetreatExact = true;
                return clamp_d(raw, 0.0, maximum);
            }
            previous = distance;
            last = inside;
            if (distance >= maximum * 4.0 + 6.0) {
                lastRetreatX = x; lastRetreatY = y; lastRetreatZ = z;
                lastRetreatInX = inX; lastRetreatInZ = inZ;
                lastRetreatLimit = maximum;
                lastRetreatExact = false;
                return maximum;
            }
        }
        lastRetreatX = x; lastRetreatY = y; lastRetreatZ = z;
        lastRetreatInX = inX; lastRetreatInZ = inZ;
        lastRetreatValue = HUGE_VAL;
        lastRetreatExact = true;
        return maximum;
    }

    double neighborRetreat(const EnvCallCtx& ctx, double x, double y, double z, double inX, double inZ, double maximum) {
        double value = sample(ctx, x, y, z);
        double gradient = (sample(ctx, x + inX, y, z + inZ) - sample(ctx, x - inX, y, z - inZ)) * 0.5;
        if (!(gradient > 1.0E-8) || std::abs(value) > gradient * 2.0) return 0.0;
        double shift = -value / gradient;
        return retreat(ctx, x + inX * shift, y, z + inZ * shift, inX, inZ, maximum);
    }

    double protectedRetreat(const EnvCallCtx& ctx, double x, double y, double z, double inX, double inZ, double maximum, double stopBelow = 0.0) {
        double limit = retreat(ctx, x, y, z, inX, inZ, maximum);
        if (limit == 0.0 || limit < stopBelow) return limit;
        limit = std::min(limit, neighborRetreat(ctx, x, y - 2.0, z, inX, inZ, maximum));
        if (limit == 0.0 || limit < stopBelow) return limit;
        limit = std::min(limit, neighborRetreat(ctx, x, y + 2.0, z, inX, inZ, maximum));
        if (limit == 0.0 || limit < stopBelow) return limit;
        limit = std::min(limit, neighborRetreat(ctx, x - inZ * 2.0, y, z + inX * 2.0, inX, inZ, maximum));
        if (limit == 0.0 || limit < stopBelow) return limit;
        return std::min(limit, neighborRetreat(ctx, x + inZ * 2.0, y, z - inX * 2.0, inX, inZ, maximum));
    }
};

struct CliffPanelsState {
    static constexpr double WIDTH = 48.0, HEIGHT = 48.0, CUT = 1.5;
    int64_t seed = 0;
    double cosine = 1.0, sine = 0.0, phaseX = 0.0, phaseY = 0.0, phaseZ = 0.0;
    uint64_t keys[1024] = {};
    double values[1024] = {};
    uint8_t present[1024] = {};
    int size = 0;
    double cell[8] = {};
    uint64_t cellKey = 0;
    bool cellKnown = false;
    double fieldValue = 0.0, fieldX = 0.0, fieldY = 0.0, fieldZ = 0.0;

    void init(int64_t s) {
        seed = s;
        double angle = cliff_unit(s, s, 100) * TAU;
        cosine = std::cos(angle); sine = std::sin(angle);
        phaseX = WIDTH * cliff_unit(s, s, 101);
        phaseY = HEIGHT * cliff_unit(s, s, 102);
        phaseZ = WIDTH * cliff_unit(s, s, 103);
        std::memset(present, 0, sizeof(present));
        size = 0;
        cellKnown = false;
    }

    double node(const EnvCallCtx& ctx, CliffEnvCache& env, int32_t x, int32_t y, int32_t z, int bits) {
        x += bits & 1; y += (bits >> 1) & 1; z += (bits >> 2) & 1;
        uint64_t key = grid_key(x, y, z);
        int first = (int32_t)cliff_hash((int64_t)key, 0, 0, 104) & 1023, slot = first;
        while (present[slot]) {
            if (keys[slot] == key) return values[slot];
            slot = (slot + 1) & 1023;
        }
        if (size == 512) { std::memset(present, 0, sizeof(present)); size = 0; slot = first; }
        keys[slot] = key; present[slot] = 1; size++;
        double u = x * WIDTH - phaseX, v = z * WIDTH - phaseZ;
        return values[slot] = env.sample(ctx, cosine * u - sine * v, y * HEIGHT - phaseY, sine * u + cosine * v);
    }

    void computeField(const EnvCallCtx& ctx, CliffEnvCache& env, double x, double y, double z) {
        double gx = (cosine * x + sine * z + phaseX) / WIDTH;
        double gy = (y + phaseY) / HEIGHT;
        double gz = (-sine * x + cosine * z + phaseZ) / WIDTH;
        int32_t ix = floor_i(gx), iy = floor_i(gy), iz = floor_i(gz);
        double fx = gx - ix, fy = gy - iy, fz = gz - iz;
        uint64_t key = grid_key(ix, iy, iz);
        if (!cellKnown || key != cellKey) {
            for (int bits = 0; bits < 8; bits++) cell[bits] = node(ctx, env, ix, iy, iz, bits);
            cellKey = key; cellKnown = true;
        }
        double v000 = cell[0], v100 = cell[1], v010 = cell[2], v110 = cell[3];
        double v001 = cell[4], v101 = cell[5], v011 = cell[6], v111 = cell[7];
        double low = lerp_d(lerp_d(v000, v100, fx), lerp_d(v001, v101, fx), fz);
        double high = lerp_d(lerp_d(v010, v110, fx), lerp_d(v011, v111, fx), fz);
        double du = lerp_d(lerp_d(v100 - v000, v110 - v010, fy), lerp_d(v101 - v001, v111 - v011, fy), fz) / WIDTH;
        double dy = (high - low) / HEIGHT;
        double dv = lerp_d(lerp_d(v001 - v000, v101 - v100, fx), lerp_d(v011 - v010, v111 - v110, fx), fy) / WIDTH;
        fieldValue = lerp_d(low, high, fy);
        fieldX = cosine * du - sine * dv;
        fieldY = dy;
        fieldZ = sine * du + cosine * dv;
    }

    double seam(double coordinate, double spacing, int64_t salt) {
        int64_t boundary = jround_d(coordinate / spacing);
        if (cliff_unit(boundary, seed, salt) > 0.4) return 0.0;
        double distance = std::abs(coordinate - boundary * spacing);
        return 0.35 * (1.0 - smooth_d(distance / 0.7));
    }

    double joint(double x, double y, double z) {
        double u = cosine * x + sine * z + 0.11 * y + phaseX;
        double v = -sine * x + cosine * z - 0.07 * y + phaseZ;
        return std::max(seam(u, 48.0, 105), seam(v, 63.0, 106));
    }

    double retreat(const EnvCallCtx& ctx, CliffEnvCache& env, int64_t fk, double x, double y, double z, double inX, double inZ, double slope) {
        if (relief_weight(slope) == 0.0) return 0.0;
        computeField(ctx, env, x, y, z);
        double horizontal = fast_hypot(fieldX, fieldZ);
        double inward = fieldX * inX + fieldZ * inZ;
        if (!(horizontal > 1.0E-8 && inward > horizontal * 0.65)) return 0.0;
        double steepness = relief_weight(slope) * relief_weight(horizontal / std::max(1.0E-8, std::abs(fieldY)));
        double error = -fieldValue / inward;
        double fit = smooth_d((3.0 - std::abs(error)) / 1.5);
        if (steepness == 0.0 || fit == 0.0) return 0.0;
        double setback = (0.45 + joint(x, y, z)) * tl_geo.structureStrength(seed, fk, x, z);
        double cut = clamp_d(error + setback * horizontal / inward, 0.0, CUT) * steepness * fit;
        if (!(cut > 0.0)) return 0.0;
        double roof = env.sample(ctx, x + inX * (cut + 3.0), y + 6.0, z + inZ * (cut + 3.0));
        cut *= smooth_d(roof / (horizontal * 2.0));
        if (!(cut > 0.0)) return 0.0;
        return std::min(cut, env.retreat(ctx, x, y, z, inX, inZ, cut));
    }
};

struct CliffWallCache {
    static constexpr int SIZE = 32768, MASK = SIZE - 1, CLEAR = SIZE / 2;
    uint64_t keys[SIZE] = {};
    double values[SIZE] = {};
    uint8_t present[SIZE] = {};
    int size = 0;
    int lastSlot = -1;

    void clear() {
        std::memset(present, 0, sizeof(present));
        size = 0;
        lastSlot = -1;
    }

    int find(uint64_t key) {
        int last = lastSlot;
        if (last >= 0 && present[last] && keys[last] == key) return last;
        uint64_t hash = mix64_fast(key);
        int first = (int32_t)(hash ^ (hash >> 32)) & MASK, slot = first;
        while (present[slot] && keys[slot] != key) slot = (slot + 1) & MASK;
        if (!present[slot] && size == CLEAR) {
            std::memset(present, 0, sizeof(present));
            size = 0; lastSlot = -1; slot = first;
        } else if (present[slot]) {
            lastSlot = slot;
        }
        return slot;
    }

    void put(int slot, uint64_t key, double value) {
        keys[slot] = key; values[slot] = value; present[slot] = 1; size++; lastSlot = slot;
    }
};

struct CliffWallState {
    static constexpr double CUT = 6.0, WIDTH = 32.0, HEIGHT = 56.0;
    static constexpr int CELL_CACHE_SIZE = 512, CELL_CACHE_MASK = CELL_CACHE_SIZE - 1;
    static constexpr double DISTANCE_STEPS[5] = { 4.0, 8.0, 16.0, 32.0, 64.0 };

    int64_t seed = 0;
    double cosine = 1.0, sine = 0.0, phaseX = 0.0, phaseY = 0.0, phaseZ = 0.0;
    CliffWallCache nodes;
    CliffWallCache weights;
    double corners[8] = {};
    uint64_t cornersKey = 0;
    bool cornersKnown = false;
    bool cornersAllZero = false;
    uint64_t cellKeys[CELL_CACHE_SIZE] = {};
    uint8_t cellKnown[CELL_CACHE_SIZE] = {};
    uint8_t cellZero[CELL_CACHE_SIZE] = {};
    double cellCorners[CELL_CACHE_SIZE * 8] = {};
    double facet[8] = {};
    uint64_t facetKey = 0;
    int facetKnown = 0;
    double fieldValue = 0.0, fieldX = 0.0, fieldY = 0.0, fieldZ = 0.0;

    void init(int64_t s) {
        seed = s;
        double angle = cliff_unit(0, s, 110) * TAU;
        cosine = std::cos(angle); sine = std::sin(angle);
        phaseX = WIDTH * cliff_unit(0, s, 111);
        phaseY = HEIGHT * cliff_unit(0, s, 112);
        phaseZ = WIDTH * cliff_unit(0, s, 113);
        nodes.clear();
        weights.clear();
        cornersKnown = false;
        std::memset(cellKnown, 0, sizeof(cellKnown));
        facetKnown = 0;
    }

    double projection(const EnvCallCtx& ctx, CliffEnvCache& env, double x, double y, double z, double nx, double nz, double range) {
        double low = -range, high = range;
        double a = env.sample(ctx, x + nx * low, y, z + nz * low);
        if (!(a <= 0.0)) return NAN;
        double b = env.sample(ctx, x + nx * high, y, z + nz * high);
        if (!(b > 0.0)) return NAN;
        for (int i = 0; i < 7; i++) {
            double middle = (low + high) * 0.5;
            double value = env.sample(ctx, x + nx * middle, y, z + nz * middle);
            if (value > 0.0) { high = middle; b = value; }
            else { low = middle; a = value; }
        }
        return low - a * (high - low) / (b - a);
    }

    double probe(const EnvCallCtx& ctx, CliffEnvCache& env, double x, double y, double z, double nx, double nz, double dy) {
        y += dy;
        double shift = projection(ctx, env, x, y, z, nx, nz, 5.0);
        if (!std::isfinite(shift) || !(std::abs(shift) < 5.0)) return 0.0;
        x += nx * shift; z += nz * shift;
        double gx = (env.sample(ctx, x + 1.0, y, z) - env.sample(ctx, x - 1.0, y, z)) * 0.5;
        double gz = (env.sample(ctx, x, y, z + 1.0) - env.sample(ctx, x, y, z - 1.0)) * 0.5;
        double horizontal = fast_hypot(gx, gz);
        if (!(horizontal > 1E-8)) return 0.0;
        double alignment = (gx * nx + gz * nz) / horizontal;
        if (!(alignment > 0.75)) return 0.0;
        double backing4 = env.sample(ctx, x + nx * 4.0, y, z + nz * 4.0);
        if (!(backing4 > 0.0)) return 0.0;
        double backing8 = env.sample(ctx, x + nx * 8.0, y, z + nz * 8.0);
        if (!(backing8 > 0.0)) return 0.0;
        double backing12 = env.sample(ctx, x + nx * 12.0, y, z + nz * 12.0);
        if (!(backing12 > 0.0)) return 0.0;
        double backing = std::min(backing4, std::min(backing8, backing12));
        double open = -env.sample(ctx, x - nx * 3.0, y, z - nz * 3.0) / horizontal;
        return smooth_d((alignment - 0.75) / 0.2) * smooth_d((5.0 - std::abs(shift)) / 2.0)
             * smooth_d(backing / (horizontal * 4.0)) * smooth_d(open * 0.5);
    }

    double classify(const EnvCallCtx& ctx, CliffEnvCache& env, double x, double y, double z) {
        double gx = (env.sample(ctx, x + 1.0, y, z) - env.sample(ctx, x - 1.0, y, z)) * 0.5;
        double gz = (env.sample(ctx, x, y, z + 1.0) - env.sample(ctx, x, y, z - 1.0)) * 0.5;
        double horizontal = fast_hypot(gx, gz);
        if (!(horizontal > 1E-8)) return 0.0;
        double nx = gx / horizontal, nz = gz / horizontal;
        double shift = projection(ctx, env, x, y, z, nx, nz, 8.0);
        if (!std::isfinite(shift)) return 0.0;
        x += nx * shift; z += nz * shift;
        double w = probe(ctx, env, x, y, z, nx, nz, 0.0);
        if (w == 0.0) return 0.0;
        w = std::min(w, probe(ctx, env, x, y, z, nx, nz, -12.0));
        if (w == 0.0) return 0.0;
        return std::min(w, probe(ctx, env, x, y, z, nx, nz, 12.0));
    }

    double classified(const EnvCallCtx& ctx, CliffEnvCache& env, int32_t x, int32_t y, int32_t z) {
        uint64_t key = grid_key(x, y, z);
        int slot = weights.find(key);
        if (weights.present[slot]) return weights.values[slot];
        double value = classify(ctx, env, (double)x, y * 4.0, (double)z);
        weights.put(slot, key, value);
        return value;
    }

    double weight(const EnvCallCtx& ctx, CliffEnvCache& env, double x, double y, double z, double slope) {
        double steepness = wall_steep(slope);
        if (steepness == 0.0) return 0.0;
        int32_t ix = floor_i(x), iy = floor_i(y * 0.25), iz = floor_i(z);
        uint64_t key = grid_key(ix, iy, iz);
        if (!cornersKnown || key != cornersKey) {
            uint64_t hash = mix64_fast(key);
            int slot = (int32_t)(hash ^ (hash >> 32)) & CELL_CACHE_MASK;
            if (cellKnown[slot] && cellKeys[slot] == key) {
                cornersAllZero = cellZero[slot] != 0;
                if (!cornersAllZero) std::memcpy(corners, &cellCorners[slot << 3], sizeof(corners));
            } else {
                double c0 = classified(ctx, env, ix, iy, iz), c1 = classified(ctx, env, ix + 1, iy, iz);
                double c2 = classified(ctx, env, ix, iy, iz + 1), c3 = classified(ctx, env, ix + 1, iy, iz + 1);
                double c4 = classified(ctx, env, ix, iy + 1, iz), c5 = classified(ctx, env, ix + 1, iy + 1, iz);
                double c6 = classified(ctx, env, ix, iy + 1, iz + 1), c7 = classified(ctx, env, ix + 1, iy + 1, iz + 1);
                bool zero = (c0 == 0.0 && c1 == 0.0 && c2 == 0.0 && c3 == 0.0
                          && c4 == 0.0 && c5 == 0.0 && c6 == 0.0 && c7 == 0.0);
                cellKeys[slot] = key;
                cellKnown[slot] = 1;
                cellZero[slot] = zero ? 1 : 0;
                cornersAllZero = zero;
                int base = slot << 3;
                cellCorners[base] = corners[0] = c0;
                cellCorners[base + 1] = corners[1] = c1;
                cellCorners[base + 2] = corners[2] = c2;
                cellCorners[base + 3] = corners[3] = c3;
                cellCorners[base + 4] = corners[4] = c4;
                cellCorners[base + 5] = corners[5] = c5;
                cellCorners[base + 6] = corners[6] = c6;
                cellCorners[base + 7] = corners[7] = c7;
            }
            cornersKey = key;
            cornersKnown = true;
        }
        if (cornersAllZero) return 0.0;
        double fx = x - ix, fy = y / 4.0 - iy, fz = z - iz;
        double low = lerp_d(lerp_d(corners[0], corners[1], fx), lerp_d(corners[2], corners[3], fx), fz);
        double high = lerp_d(lerp_d(corners[4], corners[5], fx), lerp_d(corners[6], corners[7], fx), fz);
        return steepness * lerp_d(low, high, fy);
    }

    double distance(const EnvCallCtx& ctx, CliffEnvCache& env, double x, double y, double z) {
        double value = env.sample(ctx, x, y, z);
        if (std::abs(value) < 1E-10) return 0.0;
        double nearest = HUGE_VAL, result = 64.0;
        for (int axis = 0; axis <= 2; axis += 2) {
            for (int sign = -1; sign <= 1; sign += 2) {
                double previous = 0.0;
                double dx = axis == 0 ? (double)sign : 0.0;
                double dz = axis == 2 ? (double)sign : 0.0;
                for (double step : DISTANCE_STEPS) {
                    if (env.sample(ctx, x + dx * step, y, z + dz * step) * value <= 0.0) {
                        double low = previous, high = step;
                        for (int i = 0; i < 9; i++) {
                            double middle = (low + high) * 0.5;
                            if (env.sample(ctx, x + dx * middle, y, z + dz * middle) * value > 0.0) low = middle;
                            else high = middle;
                        }
                        double a = env.sample(ctx, x + dx * low, y, z + dz * low);
                        double b = env.sample(ctx, x + dx * high, y, z + dz * high);
                        double root = low - a * (high - low) / (b - a);
                        if (root < nearest) {
                            nearest = root;
                            double rx = x + dx * root, rz = z + dz * root;
                            double gx = (env.sample(ctx, rx + 1.0, y, rz) - env.sample(ctx, rx - 1.0, y, rz)) * 0.5;
                            double gz = (env.sample(ctx, rx, y, rz + 1.0) - env.sample(ctx, rx, y, rz - 1.0)) * 0.5;
                            double norm = fast_hypot(gx, gz);
                            result = norm > 1E-8 ? root * std::abs(gx * dx + gz * dz) / norm : root;
                        }
                        break;
                    }
                    previous = step;
                }
            }
        }
        return std::copysign(result, value);
    }

    double node(const EnvCallCtx& ctx, CliffEnvCache& env, int32_t x, int32_t y, int32_t z, int bits) {
        x += bits & 1; y += (bits >> 1) & 1; z += (bits >> 2) & 1;
        uint64_t key = grid_key(x, y, z);
        int slot = nodes.find(key);
        if (nodes.present[slot]) return nodes.values[slot];
        double u = x * WIDTH - phaseX, v = z * WIDTH - phaseZ;
        double val = distance(ctx, env, cosine * u - sine * v, y * HEIGHT - phaseY, sine * u + cosine * v);
        nodes.put(slot, key, val);
        return val;
    }

    double corner(const EnvCallCtx& ctx, CliffEnvCache& env, int32_t x, int32_t y, int32_t z, int bits) {
        if ((facetKnown & (1 << bits)) == 0) {
            facet[bits] = node(ctx, env, x, y, z, bits);
            facetKnown |= 1 << bits;
        }
        return facet[bits];
    }

    void computeField(const EnvCallCtx& ctx, CliffEnvCache& env, double x, double y, double z) {
        double u = (cosine * x + sine * z + phaseX) / WIDTH;
        double v = (y + phaseY) / HEIGHT;
        double w = (-sine * x + cosine * z + phaseZ) / WIDTH;
        int32_t ix = floor_i(u), iy = floor_i(v), iz = floor_i(w);
        double fx = u - ix, fy = v - iy, fz = w - iz;
        int a, b, c;
        if (fx >= fy) {
            if (fy >= fz) { a = 0; b = 1; c = 2; }
            else if (fx >= fz) { a = 0; b = 2; c = 1; }
            else { a = 2; b = 0; c = 1; }
        } else {
            if (fx >= fz) { a = 1; b = 0; c = 2; }
            else if (fy >= fz) { a = 1; b = 2; c = 0; }
            else { a = 2; b = 1; c = 0; }
        }
        (void)c;
        uint64_t key = grid_key(ix, iy, iz);
        if (key != facetKey) { facetKey = key; facetKnown = 0; }
        double n0 = corner(ctx, env, ix, iy, iz, 0);
        double n1 = corner(ctx, env, ix, iy, iz, 1 << a);
        double n2 = corner(ctx, env, ix, iy, iz, (1 << a) | (1 << b));
        double n3 = corner(ctx, env, ix, iy, iz, 7);
        double da = n1 - n0, db = n2 - n1, dc = n3 - n2;
        double du = a == 0 ? da : b == 0 ? db : dc;
        double dv = a == 1 ? da : b == 1 ? db : dc;
        double dw = a == 2 ? da : b == 2 ? db : dc;
        fieldValue = n0 + du * fx + dv * fy + dw * fz;
        fieldX = (cosine * du - sine * dw) / WIDTH;
        fieldY = dv / HEIGHT;
        fieldZ = (sine * du + cosine * dw) / WIDTH;
    }

    double seam(double coordinate, double y, double spacing, int64_t salt) {
        int64_t nearest = jround_d(coordinate / spacing);
        double result = 0.0;
        for (int64_t i = nearest - 1; i <= nearest + 1; i++) {
            if (cliff_unit(i, seed, salt) > 0.55) continue;
            double position = (i + (cliff_unit(i, seed, salt + 10) - 0.5) * 0.48) * spacing;
            double distance = std::abs(coordinate - position);
            double width = 0.35 + 0.45 * cliff_unit(i, seed, salt + 20);
            if (distance >= width) continue;
            double depth = 0.65 + 0.45 * cliff_unit(i, seed, salt + 30) + 0.12 * std::sin(y / 23.0 + cliff_unit(i, seed, salt + 40) * 6.0);
            result = std::max(result, depth * (1.0 - smooth_d(distance / width)));
        }
        return result;
    }

    double joint(double x, double y, double z, double nx, double nz) {
        double a = std::abs(cosine * nz - sine * nx), b = std::abs(sine * nz + cosine * nx);
        return std::max(
            seam(cosine * x + sine * z + 0.055 * y + phaseX, y, 48.0, 115) * smooth_d((a - 0.25) / 0.4),
            seam(-sine * x + cosine * z - 0.09 * y + phaseZ, y, 67.0, 116) * smooth_d((b - 0.25) / 0.4));
    }

    double retreat(const EnvCallCtx& ctx, CliffEnvCache& env, double x, double y, double z, double nx, double nz) {
        computeField(ctx, env, x, y, z);
        double horizontal = fast_hypot(fieldX, fieldZ), inward = fieldX * nx + fieldZ * nz;
        if (!(horizontal > 1E-8 && inward > horizontal * 0.75)) return 0.0;
        double fit = -fieldValue / inward;
        double agreement = smooth_d((12.0 - std::abs(fit)) / 4.0);
        double seamVal = joint(x, y, z, nx, nz);
        double cut = clamp_d(fit + (3.0 + seamVal) * horizontal / inward, 0.0, CUT - 0.25);
        return cut * agreement * wall_steep(horizontal / std::max(1E-8, std::abs(fieldY)));
    }

    double limit(const EnvCallCtx& ctx, CliffEnvCache& env, double x, double y, double z, double nx, double nz, double maximum = CUT, double stopBelow = 0.0) {
        double shift = projection(ctx, env, x, y, z, nx, nz, 8.0);
        return std::isfinite(shift) ? env.protectedRetreat(ctx, x + nx * shift, y, z + nz * shift, nx, nz, maximum, stopBelow) : 0.0;
    }
};

struct CliffStructureState {
    static constexpr double CUT = 4.0;
    int64_t seed = 0;
    double offset = 0.0;
    int64_t lastDipIx = 0, lastDipIz = 0;
    double dip00 = 0.0, dip10 = 0.0, dip01 = 0.0, dip11 = 0.0;
    bool hasDip = false;
    int64_t lastLayer = 0, layerPocketSalt = 0;
    double layerCenter = 0.0, layerHeight = 0.0;
    bool hasLayer = false, layerWeathers = false;
    int64_t lastPocketLayer = 0, lastPocketIx = 0, lastPocketIz = 0;
    double p00 = 0.0, p10 = 0.0, p01 = 0.0, p11 = 0.0;
    bool hasPocket = false;
    double bedCenter = 0.0, bedProfile = 0.0, bedDepth = 0.0;

    CliffPanelsState panels;
    CliffWallState wall;

    void init(int64_t s) {
        seed = s;
        offset = 64.0 * cliff_unit(s, s, 81);
        hasDip = false;
        hasLayer = false;
        hasPocket = false;
        panels.init(s);
        wall.init(s);
    }

    double dipNoise(double nx, double nz) {
        int64_t ix = floor_l(nx), iz = floor_l(nz);
        if (!hasDip || ix != lastDipIx || iz != lastDipIz) {
            dip00 = cliff_unit((int64_t)cliff_hash(ix, iz, seed, 80), seed, 0);
            dip10 = cliff_unit((int64_t)cliff_hash(ix + 1, iz, seed, 80), seed, 0);
            dip01 = cliff_unit((int64_t)cliff_hash(ix, iz + 1, seed, 80), seed, 0);
            dip11 = cliff_unit((int64_t)cliff_hash(ix + 1, iz + 1, seed, 80), seed, 0);
            lastDipIx = ix; lastDipIz = iz; hasDip = true;
        }
        double fx = smooth_d(nx - ix), fz = smooth_d(nz - iz);
        return lerp_d(lerp_d(dip00, dip10, fx), lerp_d(dip01, dip11, fx), fz);
    }

    double pocketNoise(double nx, double nz, int64_t layer, int64_t salt) {
        int64_t ix = floor_l(nx), iz = floor_l(nz);
        if (!hasPocket || layer != lastPocketLayer || ix != lastPocketIx || iz != lastPocketIz) {
            p00 = cliff_unit((int64_t)cliff_hash(ix, iz, seed, salt), seed, 0);
            p10 = cliff_unit((int64_t)cliff_hash(ix + 1, iz, seed, salt), seed, 0);
            p01 = cliff_unit((int64_t)cliff_hash(ix, iz + 1, seed, salt), seed, 0);
            p11 = cliff_unit((int64_t)cliff_hash(ix + 1, iz + 1, seed, salt), seed, 0);
            lastPocketLayer = layer; lastPocketIx = ix; lastPocketIz = iz; hasPocket = true;
        }
        double fx = smooth_d(nx - ix), fz = smooth_d(nz - iz);
        return lerp_d(lerp_d(p00, p10, fx), lerp_d(p01, p11, fx), fz);
    }

    void computeBed(int64_t fk, double x, double y, double z) {
        double dip = 0.035 * x - 0.018 * z + 5.0 * dipNoise(x / 192.0, z / 192.0);
        double coordinate = y + dip + offset;
        int64_t layer = floor_l(coordinate * 0.015625);
        if (!hasLayer || layer != lastLayer) {
            lastLayer = layer;
            layerCenter = (layer + 0.5) * 64.0 + (cliff_unit(layer, seed, 82) - 0.5) * 16.0;
            layerHeight = 12.0 + 4.0 * cliff_unit(layer, seed, 83);
            layerWeathers = cliff_unit(layer, seed, 85) < 0.55;
            layerPocketSalt = 84 ^ (int64_t)cliff_hash(layer, 0, seed, 86);
            hasLayer = true;
        }
        if (!layerWeathers) {
            bedProfile = 0.0; bedDepth = 0.0; return;
        }
        double center = layerCenter, height = layerHeight;
        double above = coordinate - (center - height * 0.5);
        if (!(above > 0.0 && above < height)) {
            bedProfile = 0.0; bedDepth = 0.0; return;
        }
        double profile = smooth_d(above * 0.25) * smooth_d((height - above) * 0.5);
        if (profile == 0.0) {
            bedProfile = 0.0; bedDepth = 0.0; return;
        }
        bedCenter = center - dip - offset;
        bedProfile = profile;
        double pocket = smooth_d((pocketNoise(x / 88.0, z / 88.0, layer, layerPocketSalt) - 0.48) / 0.28);
        if (pocket == 0.0) {
            bedDepth = 0.0; return;
        }
        bedDepth = 3.25 * pocket * tl_geo.structureStrength(seed, fk, x, z);
    }

    double retreat(const EnvCallCtx& coarseCtx, CliffEnvCache& coarseEnv, int64_t fk, double x, double y, double z, double inX, double inZ, double slope) {
        double steepness = relief_weight(slope);
        if (steepness == 0.0) return 0.0;
        computeBed(fk, x, y, z);
        if (bedProfile == 0.0 || bedDepth == 0.0) return 0.0;
        double center = bedCenter, profile = bedProfile, depth = bedDepth;
        double reference = coarseEnv.sample(coarseCtx, x, center, z);
        double gradient = (coarseEnv.sample(coarseCtx, x + inX * 2.0, center, z + inZ * 2.0)
                         - coarseEnv.sample(coarseCtx, x - inX * 2.0, center, z - inZ * 2.0)) * 0.25;
        if (!(gradient > 1.0E-8)) return 0.0;
        double shift = clamp_d(-reference / gradient, -0.75, 0.75);
        double cut = clamp_d(depth + shift * std::min(1.0, depth), 0.0, CUT) * profile * steepness;
        if (cut == 0.0) return 0.0;
        double roofY = center + 11.0;
        if (!(coarseEnv.sample(coarseCtx, x + inX * (cut + 1.0), roofY, z + inZ * (cut + 1.0)) > 0.0)) return 0.0;
        return std::min(cut, coarseEnv.retreat(coarseCtx, x, y, z, inX, inZ, cut));
    }
};

struct CliffReliefState {
    static constexpr double CARVE = 3.0, REACH = 0.5, HOLD = 0.38;
    static constexpr int MARGIN = 24, SPAN = 4 + 2 * MARGIN;
    static constexpr int KEPT = 1, GONE = 2;

    int32_t known[SPAN * SPAN * 4] = {};
    int32_t stamp = 1;
    int64_t seed = 0;
    int forcedKind = -999;
    bool initialized = false;

    CliffEnvCache coarseEnv;
    CliffEnvCache wallEnv;
    CliffStructureState structure;

    const double* samples = nullptr;
    int blockX = 0, blockY = 0, blockZ = 0;
    int fromX = 0, toX = 0, fromZ = 0, toZ = 0;
    bool cellNoWall = false;
    bool jniAborted = false;
    EnvCallCtx coarseCtx{};
    EnvCallCtx wallCtx{};

    void ensure(int64_t s, int fk, int64_t cId, int cw, int ch, int64_t wId, int ww, int wh) {
        coarseEnv.resetIfChanged(cId, cw, ch);
        if (wId != cId) wallEnv.resetIfChanged(wId, ww, wh);
        if (!initialized || seed != s) {
            seed = s;
            structure.init(s);
            initialized = true;
        }
        forcedKind = fk;
    }

    void ensure2D(int64_t s, int fk, int64_t worldId, int cw, int ch, double cyOff, int ww, int wh, double wyOff) {
        tl_height2d.resetIfChanged(worldId);
        coarseEnv.reset2DIfChanged(worldId, cw, ch, cyOff);
        wallEnv.reset2DIfChanged(worldId, ww, wh, wyOff);
        if (!initialized || seed != s) {
            seed = s;
            structure.init(s);
            initialized = true;
        }
        forcedKind = fk;
    }

    static inline double fine(double macro) {
        double part = clamp_d(macro / 1.5, 0.0, 1.0);
        return 0.35 - 0.27 * part * part * (3.0 - 2.0 * part);
    }

    static inline double combinedRetreat(double macro, double relief, double weight) {
        double f = fine(macro);
        double retreat = -relief * weight * f;
        double outward = clamp_d(macro * 2.0, 0.0, 1.0);
        outward = 1.0 - outward * outward * (3.0 - 2.0 * outward);
        return std::max(macro, std::max(0.0, retreat)) + std::min(0.0, retreat) * outward;
    }

    static inline double mostRetreat(double macro, double weight) {
        return std::max(macro, std::max(0.0, CARVE * weight * fine(macro)));
    }

    inline CliffEnvCache& activeWallEnv() {
        return (wallCtx.envObj == coarseCtx.envObj) ? coarseEnv : wallEnv;
    }

    static inline bool checkCellNoWall(const double* s, int fX, int tX, int fZ, int tZ) {
        double s000 = s[0], s100 = s[1], s010 = s[2], s110 = s[3];
        double s001 = s[4], s101 = s[5], s011 = s[6], s111 = s[7];
        double txB[2] = { fX * 0.5 - 0.25, (tX - 1) * 0.5 - 0.25 };
        double tzB[2] = { fZ * 0.5 - 0.25, (tZ - 1) * 0.5 - 0.25 };
        constexpr double tyB[2] = { -0.25, 1.25 };
        double maxAbsX = 0.0, maxAbsZ = 0.0;
        for (int iy = 0; iy < 2; iy++) {
            double ty = tyB[iy];
            double dx0 = lerp_d(s100 - s000, s110 - s010, ty);
            double dx1 = lerp_d(s101 - s001, s111 - s011, ty);
            for (int iz = 0; iz < 2; iz++) {
                double ax = std::abs(2.0 * lerp_d(dx0, dx1, tzB[iz]));
                if (ax > maxAbsX) maxAbsX = ax;
            }
            for (int ix = 0; ix < 2; ix++) {
                double tx = txB[ix];
                double s00 = s000 + (s100 - s000) * tx, s10 = s010 + (s110 - s010) * tx;
                double s01 = s001 + (s101 - s001) * tx, s11 = s011 + (s111 - s011) * tx;
                double s0 = s00 + (s10 - s00) * ty, s1 = s01 + (s11 - s01) * ty;
                double az = std::abs(2.0 * (s1 - s0));
                if (az > maxAbsZ) maxAbsZ = az;
            }
        }
        double minY = HUGE_VAL, maxY = -HUGE_VAL;
        for (int ix = 0; ix < 2; ix++) {
            double tx = txB[ix];
            double d0 = (s010 - s000) + ((s110 - s100) - (s010 - s000)) * tx;
            double d1 = (s011 - s001) + ((s111 - s101) - (s011 - s001)) * tx;
            for (int iz = 0; iz < 2; iz++) {
                double ay = 2.0 * (d0 + (d1 - d0) * tzB[iz]);
                if (ay < minY) minY = ay;
                if (ay > maxY) maxY = ay;
            }
        }
        if (minY <= 0.0 && maxY >= 0.0) return false;
        double minAbsY = (minY > 0.0) ? minY : -maxY;
        return fast_hypot(maxAbsX, maxAbsZ) <= 4.5 * minAbsY;
    }

    static inline int trivialBlock(const double* s, bool noWall) {
        // Exact bounds of trilinear density value and bilinear alongX/alongZ over quarter-cell centres tx,ty,tz in [-0.25, 1.25].
        double s000 = s[0], s100 = s[1], s010 = s[2], s110 = s[3];
        double s001 = s[4], s101 = s[5], s011 = s[6], s111 = s[7];
        constexpr double C[2] = { -0.25, 1.25 };
        double minVal = HUGE_VAL, maxVal = -HUGE_VAL;
        double maxAbsX = 0.0, maxAbsZ = 0.0;
        for (int iy = 0; iy < 2; iy++) {
            double ty = C[iy];
            double dx0 = lerp_d(s100 - s000, s110 - s010, ty);
            double dx1 = lerp_d(s101 - s001, s111 - s011, ty);
            for (int iz = 0; iz < 2; iz++) {
                double tz = C[iz];
                double ax = std::abs(2.0 * lerp_d(dx0, dx1, tz));
                if (ax > maxAbsX) maxAbsX = ax;
            }
            for (int ix = 0; ix < 2; ix++) {
                double tx = C[ix];
                double s00 = s000 + (s100 - s000) * tx, s10 = s010 + (s110 - s010) * tx;
                double s01 = s001 + (s101 - s001) * tx, s11 = s011 + (s111 - s011) * tx;
                double s0 = s00 + (s10 - s00) * ty, s1 = s01 + (s11 - s01) * ty;
                double az = std::abs(2.0 * (s1 - s0));
                if (az > maxAbsZ) maxAbsZ = az;
                double v0 = s0 + (s1 - s0) * (-0.25);
                double v1 = s0 + (s1 - s0) * 1.25;
                if (v0 < minVal) minVal = v0;
                if (v0 > maxVal) maxVal = v0;
                if (v1 < minVal) minVal = v1;
                if (v1 > maxVal) maxVal = v1;
            }
        }
        double maxAcross = fast_hypot(maxAbsX, maxAbsZ);
        if (minVal > 0.0 && minVal >= CliffWallState::CUT * maxAcross) return 1;
        if (maxVal <= 0.0 && maxVal <= -REACH * 0.35 * maxAcross) return -1;
        if (noWall && minVal > 0.0 && minVal > CliffStructureState::CUT * maxAcross) {
            // When wall == 0 across the entire cell and gradient signs do not flip inside the cell,
            // every inward held() step strictly increases value and stays > CUT (4.0) to the cell boundary.
            double dx00 = s100 - s000, dx10 = s110 - s010, dx01 = s101 - s001, dx11 = s111 - s011;
            double dz00 = s001 - s000, dz10 = s101 - s100, dz01 = s011 - s010, dz11 = s111 - s110;
            bool monoX = (dx00 >= 0.0 && dx10 >= 0.0 && dx01 >= 0.0 && dx11 >= 0.0)
                      || (dx00 <= 0.0 && dx10 <= 0.0 && dx01 <= 0.0 && dx11 <= 0.0);
            bool monoZ = (dz00 >= 0.0 && dz10 >= 0.0 && dz01 >= 0.0 && dz11 >= 0.0)
                      || (dz00 <= 0.0 && dz10 <= 0.0 && dz01 <= 0.0 && dz11 <= 0.0);
            if (monoX && monoZ) return 1;
        }
        // Check if slope <= 2.5 (relief_weight == 0.0) across the entire block [-0.25, 1.25]^3.
        double minY = HUGE_VAL, maxY = -HUGE_VAL;
        for (int ix = 0; ix < 2; ix++) {
            double tx = C[ix];
            double d0 = (s010 - s000) + ((s110 - s100) - (s010 - s000)) * tx;
            double d1 = (s011 - s001) + ((s111 - s101) - (s011 - s001)) * tx;
            for (int iz = 0; iz < 2; iz++) {
                double ay = 2.0 * (d0 + (d1 - d0) * C[iz]);
                if (ay < minY) minY = ay;
                if (ay > maxY) maxY = ay;
            }
        }
        if ((minY > 0.0 || maxY < 0.0) && maxAcross <= 2.5 * (minY > 0.0 ? minY : -maxY)) {
            return 2; // noRelief: every quarter-voxel has w == 0.0 -> mask is exact trilinear value > 0.0
        }
        return 0;
    }

    static inline int64_t trilinearMask(const double* s) {
        double s000 = s[0], s100 = s[1], s010 = s[2], s110 = s[3];
        double s001 = s[4], s101 = s[5], s011 = s[6], s111 = s[7];
        int64_t m = 0;
        for (int y = 0; y < 4; y++) {
            double ty = y * 0.5 - 0.25;
            for (int z = 0; z < 4; z++) {
                double tz = z * 0.5 - 0.25;
                for (int x = 0; x < 4; x++) {
                    double tx = x * 0.5 - 0.25;
                    double s00 = s000 + (s100 - s000) * tx, s10 = s010 + (s110 - s010) * tx;
                    double s01 = s001 + (s101 - s001) * tx, s11 = s011 + (s111 - s011) * tx;
                    double s0 = s00 + (s10 - s00) * ty, s1 = s01 + (s11 - s01) * ty;
                    if (s0 + (s1 - s0) * tz > 0.0) {
                        m |= 1LL << (x + (z << 2) + (y << 4));
                    }
                }
            }
        }
        return m;
    }

    bool rock(int x, int y, int z) {
        if (jniAborted) return false;
        double tx = x * 0.5 - 0.25, ty = y * 0.5 - 0.25, tz = z * 0.5 - 0.25;
        double s000 = samples[0], s100 = samples[1], s010 = samples[2], s110 = samples[3];
        double s001 = samples[4], s101 = samples[5], s011 = samples[6], s111 = samples[7];
        double s00 = s000 + (s100 - s000) * tx, s10 = s010 + (s110 - s010) * tx;
        double s01 = s001 + (s101 - s001) * tx, s11 = s011 + (s111 - s011) * tx;
        double s0 = s00 + (s10 - s00) * ty, s1 = s01 + (s11 - s01) * ty;
        double value = s0 + (s1 - s0) * tz;

        double alongX = 2.0 * lerp_d(lerp_d(s100 - s000, s110 - s010, ty), lerp_d(s101 - s001, s111 - s011, ty), tz);
        double alongY = 2.0 * lerp_d(s10 - s00, s11 - s01, tz);
        double alongZ = 2.0 * (s1 - s0);
        double across2 = alongX * alongX + alongZ * alongZ;
        if (!(across2 > 0.0)) return value > 0.0;
        double across = std::sqrt(across2);
        double slope = across / std::abs(alongY);
        double w = relief_weight(slope);
        if (w == 0.0) return value > 0.0;
        double invAcross = 1.0 / across;
        double depth = value * invAcross;
        if (depth >= CliffWallState::CUT) return true;
        if (depth <= -REACH * w * 0.35) return false;
        if (depth > (cellNoWall ? CliffStructureState::CUT : (CliffWallState::CUT - 0.25))) {
            return held(x, y, z, value, alongX, alongZ, across);
        }

        double invAcross2 = 1.0 / across2;
        double faceX = blockX + 0.125 + 0.25 * x - value * alongX * invAcross2;
        double faceY = blockY + 0.125 + 0.25 * y;
        double faceZ = blockZ + 0.125 + 0.25 * z - value * alongZ * invAcross2;
        CliffEnvCache& wEnv = activeWallEnv();
        double wall = cellNoWall ? 0.0 : structure.wall.weight(wallCtx, wEnv, faceX, faceY, faceZ, slope);
        if (depth <= -REACH * w * 0.35 * (1.0 - wall)) return false;

        double inX = alongX * invAcross, inZ = alongZ * invAcross;
        double retreat = 0.0;
        if (wall < 1.0) {
            constexpr double wallMax = CliffWallState::CUT - 0.25;
            double rest = std::max(CliffPanelsState::CUT, CARVE * w * 0.35);
            double b0 = std::max(CliffStructureState::CUT, rest);
            if (depth > (wall == 0.0 ? b0 : lerp_d(b0, wallMax, wall))) {
                return held(x, y, z, value, alongX, alongZ, across);
            }
            double macro = structure.retreat(coarseCtx, coarseEnv, forcedKind, faceX, faceY, faceZ, inX, inZ, slope);
            double b1 = std::max(macro, rest);
            if (depth > (wall == 0.0 ? b1 : lerp_d(b1, wallMax, wall))) {
                return held(x, y, z, value, alongX, alongZ, across);
            }
            double panel = macro >= CliffPanelsState::CUT ? 0.0
                : structure.panels.retreat(coarseCtx, coarseEnv, forcedKind, faceX, faceY, faceZ, inX, inZ, slope);
            double macroOrPanel = std::max(macro, panel);
            double b2 = mostRetreat(macroOrPanel, w);
            if (depth > (wall == 0.0 ? b2 : lerp_d(b2, wallMax, wall))) {
                return held(x, y, z, value, alongX, alongZ, across);
            }
            if (depth <= 0.0 && macroOrPanel >= 0.5) return false;
            retreat = combinedRetreat(macroOrPanel, tl_geo.relief(seed, forcedKind, faceX, faceY, faceZ), w);
        } else if (depth <= 0.0) {
            return false;
        }
        if (wall > 0.0) {
            retreat = lerp_d(retreat, structure.wall.retreat(wallCtx, wEnv, faceX, faceY, faceZ, inX, inZ), wall);
        }
        if (retreat > 0.0 && !(depth > retreat)) {
            if (depth <= 0.0) return false;
            double lim;
            if (wall <= 0.0) {
                double maxNeed = std::min(CliffStructureState::CUT, depth);
                lim = coarseEnv.protectedRetreat(coarseCtx, faceX, faceY, faceZ, inX, inZ, maxNeed, depth);
            } else if (wall >= 1.0) {
                double maxNeed = std::min(CliffWallState::CUT, depth);
                lim = structure.wall.limit(wallCtx, wEnv, faceX, faceY, faceZ, inX, inZ, maxNeed, depth);
            } else {
                lim = coarseEnv.protectedRetreat(coarseCtx, faceX, faceY, faceZ, inX, inZ, CliffStructureState::CUT, 0.0);
                if (lerp_d(lim, 0.0, wall) >= depth) return false;
                lim = lerp_d(lim, structure.wall.limit(wallCtx, wEnv, faceX, faceY, faceZ, inX, inZ, CliffWallState::CUT, 0.0), wall);
            }
            retreat = std::min(retreat, lim);
        }
        if (!(depth > retreat)) return false;
        return held(x, y, z, value, alongX, alongZ, across);
    }

    bool kept(int x, int y, int z) {
        if (jniAborted) return false;
        if (x < -MARGIN || x >= 4 + MARGIN || z < -MARGIN || z >= 4 + MARGIN) return false;
        int at = (y * SPAN + z + MARGIN) * SPAN + x + MARGIN;
        int32_t key = stamp << 2;
        int32_t entry = known[at];
        if ((entry & ~3) != key) {
            known[at] = key | GONE;
            int state = rock(x, y, z) ? KEPT : GONE;
            known[at] = key | state;
            return state == KEPT;
        }
        return (entry & 3) == KEPT;
    }

    bool holds(int x, int y, int z, bool own) {
        if (x < fromX || x >= toX || z < fromZ || z >= toZ) return own;
        return kept(x, y, z);
    }

    bool held(int x, int y, int z, double value, double alongX, double alongZ, double across) {
        bool facesX = alongX * alongX >= alongZ * alongZ;
        int inX = alongX > 0.0 ? 1 : -1, inZ = alongZ > 0.0 ? 1 : -1;
        bool both = std::min(std::abs(alongX), std::abs(alongZ)) >= HOLD * across;
        bool own = value > 0.0;
        return facesX ? holds(x + inX, y, z, own) || (both && holds(x, y, z + inZ, own))
                      : holds(x, y, z + inZ, own) || (both && holds(x + inX, y, z, own));
    }

    int64_t mask(JNIEnv* jni, int64_t s, int fk,
            int64_t cId, jobject cObj, int cw, int ch,
            int64_t wId, jobject wObj, int ww, int wh,
            const double* sArr, int bx, int by, int bz,
            int west, int east, int north, int south,
            jintArray missCoordsArr, jdoubleArray missValuesArr) {
        int fX = -4 * west, tX = 4 + 4 * east;
        int fZ = -4 * north, tZ = 4 + 4 * south;
        bool noWall = checkCellNoWall(sArr, fX, tX, fZ, tZ);
        int triv = trivialBlock(sArr, noWall);
        if (triv != 0) return triv == 2 ? trilinearMask(sArr) : (triv > 0 ? ~0LL : 0LL);
        ensure(s, fk, cId, cw, ch, wId, ww, wh);
        jniAborted = false;
        coarseCtx = { jni, cObj, missCoordsArr, missValuesArr, &jniAborted };
        wallCtx = { jni, (wId == cId) ? cObj : wObj, missCoordsArr, missValuesArr, &jniAborted };
        samples = sArr;
        blockX = bx; blockY = by; blockZ = bz;
        fromX = fX; toX = tX;
        fromZ = fZ; toZ = tZ;
        cellNoWall = noWall;
        if (stamp == 0x3FFFFFFF) {
            std::memset(known, 0, sizeof(known));
            stamp = 1;
        } else {
            stamp++;
        }
        int64_t m = 0;
        for (int y = 0; y < 4; y++) {
            for (int z = 0; z < 4; z++) {
                for (int x = 0; x < 4; x++) {
                    if (kept(x, y, z)) {
                        m |= 1LL << (x + (z << 2) + (y << 4));
                    }
                    if (jniAborted) return 0LL;
                }
            }
        }
        return m;
    }
    int64_t mask2D(JNIEnv* jni, int64_t s, int fk,
            int64_t worldId, jobject cObj, int cw, int ch, double cyOff,
            jobject wObj, int ww, int wh, double wyOff,
            const double* sArr, int bx, int by, int bz,
            int west, int east, int north, int south,
            jintArray missCoordsArr, jdoubleArray missValuesArr) {
        int fX = -4 * west, tX = 4 + 4 * east;
        int fZ = -4 * north, tZ = 4 + 4 * south;
        bool noWall = checkCellNoWall(sArr, fX, tX, fZ, tZ);
        int triv = trivialBlock(sArr, noWall);
        if (triv != 0) return triv == 2 ? trilinearMask(sArr) : (triv > 0 ? ~0LL : 0LL);
        ensure2D(s, fk, worldId, cw, ch, cyOff, ww, wh, wyOff);
        jniAborted = false;
        coarseCtx = { jni, cObj, missCoordsArr, missValuesArr, &jniAborted };
        wallCtx = { jni, wObj, missCoordsArr, missValuesArr, &jniAborted };
        samples = sArr;
        blockX = bx; blockY = by; blockZ = bz;
        fromX = fX; toX = tX;
        fromZ = fZ; toZ = tZ;
        cellNoWall = noWall;
        if (stamp == 0x3FFFFFFF) {
            std::memset(known, 0, sizeof(known));
            stamp = 1;
        } else {
            stamp++;
        }
        int64_t m = 0;
        for (int y = 0; y < 4; y++) {
            for (int z = 0; z < 4; z++) {
                for (int x = 0; x < 4; x++) {
                    if (kept(x, y, z)) {
                        m |= 1LL << (x + (z << 2) + (y << 4));
                    }
                    if (jniAborted) return 0LL;
                }
            }
        }
        return m;
    }
};

thread_local CliffReliefState tl_cliff;

static inline void erosion_sample_one(int64_t seed, const double node[16], double x, double z, double out4[4]) {
    constexpr int SPACING = 16;
    constexpr double WAVELENGTH = 72.0, LACUNARITY = 2.1, AMPLITUDE = 16.0, GAIN = 0.46;
    constexpr double BRANCH = 1.6, FLAT = 0.2, STEEP = 0.8, RELIEF = 48.0, CUT = 1.3, RAISE = 0.7;

    double gx = x / SPACING, gz = z / SPACING;
    int ix = (int)std::floor(gx), iz = (int)std::floor(gz);
    double fx = gx - ix, fz = gz - iz;

    double bx[4] = { bspline(fx, 0), bspline(fx, 1), bspline(fx, 2), bspline(fx, 3) };
    double bz[4] = { bspline(fz, 0), bspline(fz, 1), bspline(fz, 2), bspline(fz, 3) };

    double mean = 0.0, square = 0.0;
    for (int j = 0; j < 4; j++) {
        double wj = bz[j];
        const double* rowPtr = &node[j * 4];
        for (int i = 0; i < 4; i++) {
            double h = rowPtr[i];
            double w = wj * bx[i];
            mean += w * h;
            square += w * h * h;
        }
    }
    double diff = square - mean * mean;
    double relief = 4.0 * std::sqrt(diff > 0.0 ? diff : 0.0);

    double dbx[4] = { dbspline(fx, 0), dbspline(fx, 1), dbspline(fx, 2), dbspline(fx, 3) };
    double dbz[4] = { dbspline(fz, 0), dbspline(fz, 1), dbspline(fz, 2), dbspline(fz, 3) };
    double h = 0.0, dx = 0.0, dz = 0.0;
    for (int j = 0; j < 4; j++) {
        const double* rp = &node[j * 4];
        double row = bx[0] * rp[0] + bx[1] * rp[1] + bx[2] * rp[2] + bx[3] * rp[3];
        double rowDx = dbx[0] * rp[0] + dbx[1] * rp[1] + dbx[2] * rp[2] + dbx[3] * rp[3];
        h += bz[j] * row;
        dx += bz[j] * rowDx;
        dz += dbz[j] * row;
    }
    dx /= SPACING;
    dz /= SPACING;
    double slope = std::sqrt(dx * dx + dz * dz);
    double strength = smooth_d((slope - FLAT) / (STEEP - FLAT)) * smooth_d(relief / RELIEF);
    double offset = 0.0;
    if (strength > 0.0) {
        double sum = 0.0, sx = 0.0, sz = 0.0, amplitude = AMPLITUDE, wavelength = WAVELENGTH;
        double wave[3];
        for (int octave = 0; octave < 3; octave++) {
            double ux = dx + BRANCH * sx, uz = dz + BRANCH * sz;
            double length = std::sqrt(ux * ux + uz * uz);
            if (length < 1e-9) break;
            double cx = -uz / length, cz = ux / length;
            erosion_waves(seed, x / wavelength, z / wavelength, cx, cz, octave, wave);
            sum += amplitude * wave[0];
            sx += amplitude * wave[1] / wavelength;
            sz += amplitude * wave[2] / wavelength;
            amplitude *= GAIN;
            wavelength /= LACUNARITY;
        }
        offset = strength * sum * (sum < 0.0 ? CUT : RAISE);
    }
    out4[0] = h;
    out4[1] = slope;
    out4[2] = relief;
    out4[3] = offset;
}

static inline bool submerged_fine_one(const double* segs, const int* activeIdx, int activeCount,
        int64_t salt, int x, int y, int z, int* near, int* close, int64_t layers[8]) {
    constexpr int STRIDE = 48;
    constexpr double BLOCK_RADIUS = 0.8660254037844386;
    constexpr double BOX = 2.8 + BLOCK_RADIUS;

    double bx = x + 0.5, by = y + 0.5, bz = z + 0.5;
    int nearCount = 0;
    for (int ai = 0; ai < activeCount; ai++) {
        int i = activeIdx ? activeIdx[ai] : ai;
        const double* g = segs + i * STRIDE;
        if (bx < g[6] - BOX || bx > g[9] + BOX
                || by < g[7] - BOX || by > g[10] + BOX
                || bz < g[8] - BOX || bz > g[11] + BOX) continue;
        double t = clamp_d(((bx - g[0]) * g[3] + (by - g[1]) * g[4] + (bz - g[2]) * g[5]) / g[27], 0.0, 1.0);
        double dx = bx - (g[0] + g[3] * t);
        double dy = by - (g[1] + g[4] * t);
        double dz = bz - (g[2] + g[5] * t);
        if (dx * dx + dy * dy + dz * dz <= g[35]) near[nearCount++] = i;
    }
    if (nearCount == 0) return false;

    std::memset(layers, 0, sizeof(int64_t) * 8);
    bool any = false;
    int lastSeg = -1;
    const double* lastPtr = nullptr;

    for (int qy = 0; qy < 4; qy++) {
        double qpy = y + (qy + 0.5) * 0.25;
        for (int qz = 0; qz < 4; qz++) {
            double qpz = z + (qz + 0.5) * 0.25;
            for (int qx = 0; qx < 4; qx++) {
                double qpx = x + (qx + 0.5) * 0.25;
                int n = 0;
                for (int ni = 0; ni < nearCount; ni++) {
                    int idx = near[ni];
                    if (submerged_reaches(segs + idx * STRIDE, qpx, qpy, qpz)) close[n++] = idx;
                }
                if (n == 0) continue;
                for (int e = 0; e < 8; e++) {
                    int ex = qx * 2 + (e & 1);
                    int ey = qy * 2 + ((e >> 1) & 1);
                    int ez = qz * 2 + (e >> 2);
                    double px = x + (ex + 0.5) * 0.125;
                    double py = y + (ey + 0.5) * 0.125;
                    double pz = z + (ez + 0.5) * 0.125;
                    bool open = lastPtr != nullptr && submerged_opens(lastPtr, salt, px, py, pz);
                    for (int k = 0; k < n && !open; k++) {
                        int cid = close[k];
                        if (cid != lastSeg) {
                            const double* cp = segs + cid * STRIDE;
                            if (submerged_opens(cp, salt, px, py, pz)) {
                                open = true;
                                lastSeg = cid;
                                lastPtr = cp;
                            }
                        }
                    }
                    if (open) {
                        any = true;
                        layers[ey] |= 1LL << terrain_fine_index(ex, ez);
                    }
                }
            }
        }
    }
    return any;
}

static inline bool squeeze_fine_one(const double* segs, const int* activeIdx, int activeCount,
        int64_t salt, int x, int y, int z, int* near, int* close, int64_t layers[8]) {
    constexpr int STRIDE = 32;
    constexpr double BLOCK_RADIUS = 0.8660254037844386;
    constexpr double QUARTER_RADIUS = 0.21650635094610965;

    double bx = x + 0.5, by = y + 0.5, bz = z + 0.5;
    int nearCount = 0;
    for (int ai = 0; ai < activeCount; ai++) {
        int i = activeIdx ? activeIdx[ai] : ai;
        const double* g = segs + i * STRIDE;
        double r = g[14] + BLOCK_RADIUS;
        if (bx < g[8] - r || bx > g[11] + r
                || by < g[9] - r || by > g[12] + r
                || bz < g[10] - r || bz > g[13] + r) continue;
        double dx = bx - g[0], dy = by - g[1], dz = bz - g[2];
        double t = clamp_d((dx * g[3] + dy * g[4] + dz * g[5]) / g[7], 0.0, 1.0);
        double px = dx - g[3] * t, py = dy - g[4] * t, pz = dz - g[5] * t;
        if (px * px + py * py + pz * pz <= r * r) near[nearCount++] = i;
    }
    if (nearCount == 0) return false;

    std::memset(layers, 0, sizeof(int64_t) * 8);
    bool any = false;
    int lastSeg = -1;
    const double* lastPtr = nullptr;

    for (int qy = 0; qy < 4; qy++) {
        double qpy = y + (qy + 0.5) * 0.25;
        for (int qz = 0; qz < 4; qz++) {
            double qpz = z + (qz + 0.5) * 0.25;
            for (int qx = 0; qx < 4; qx++) {
                double qpx = x + (qx + 0.5) * 0.25;
                int n = 0;
                for (int ni = 0; ni < nearCount; ni++) {
                    int idx = near[ni];
                    const double* g = segs + idx * STRIDE;
                    double r = g[14] + QUARTER_RADIUS;
                    if (qpx < g[8] - r || qpx > g[11] + r
                            || qpy < g[9] - r || qpy > g[12] + r
                            || qpz < g[10] - r || qpz > g[13] + r) continue;
                    double dx = qpx - g[0], dy = qpy - g[1], dz = qpz - g[2];
                    double t = clamp_d((dx * g[3] + dy * g[4] + dz * g[5]) / g[7], 0.0, 1.0);
                    double px = dx - g[3] * t, py = dy - g[4] * t, pz = dz - g[5] * t;
                    if (px * px + py * py + pz * pz <= r * r) close[n++] = idx;
                }
                if (n == 0) continue;
                for (int e = 0; e < 8; e++) {
                    int ex = qx * 2 + (e & 1);
                    int ey = qy * 2 + ((e >> 1) & 1);
                    int ez = qz * 2 + (e >> 2);
                    double px = x + (ex + 0.5) * 0.125;
                    double py = y + (ey + 0.5) * 0.125;
                    double pz = z + (ez + 0.5) * 0.125;
                    bool open = lastPtr != nullptr && squeeze_opens(lastPtr, salt, px, py, pz);
                    for (int k = 0; k < n && !open; k++) {
                        int cid = close[k];
                        if (cid != lastSeg) {
                            const double* cp = segs + cid * STRIDE;
                            if (squeeze_opens(cp, salt, px, py, pz)) {
                                open = true;
                                lastSeg = cid;
                                lastPtr = cp;
                            }
                        }
                    }
                    if (open) {
                        any = true;
                        layers[ey] |= 1LL << terrain_fine_index(ex, ez);
                    }
                }
            }
        }
    }
    return any;
}

// ---------- Bit-Exact AVX2 Perlin / NormalNoise / BlendedNoise ----------
// Disable FP contraction (FMA) inside these kernels so every smoothstep/lerp matches Java IEEE-754 bit-for-bit!
#pragma float_control(precise, on)
#pragma fp_contract(off)

alignas(32) static constexpr double GRAD_X[16] = {
     1.0, -1.0,  1.0, -1.0,  1.0, -1.0,  1.0, -1.0,
     0.0,  0.0,  0.0,  0.0,  1.0,  0.0, -1.0,  0.0
};
alignas(32) static constexpr double GRAD_Y[16] = {
     1.0,  1.0, -1.0, -1.0,  0.0,  0.0,  0.0,  0.0,
     1.0, -1.0,  1.0, -1.0,  1.0, -1.0,  1.0, -1.0
};
alignas(32) static constexpr double GRAD_Z[16] = {
     0.0,  0.0,  0.0,  0.0,  1.0,  1.0, -1.0, -1.0,
     1.0,  1.0, -1.0, -1.0,  0.0,  1.0,  0.0, -1.0
};

static inline __m256d avx2_grad4(int h0, int h1, int h2, int h3, __m256d dx, __m256d dy, __m256d dz) {
    __m256d gx = _mm256_set_pd(GRAD_X[h3], GRAD_X[h2], GRAD_X[h1], GRAD_X[h0]);
    __m256d gy = _mm256_set_pd(GRAD_Y[h3], GRAD_Y[h2], GRAD_Y[h1], GRAD_Y[h0]);
    __m256d gz = _mm256_set_pd(GRAD_Z[h3], GRAD_Z[h2], GRAD_Z[h1], GRAD_Z[h0]);
    return _mm256_add_pd(_mm256_add_pd(_mm256_mul_pd(gx, dx), _mm256_mul_pd(gy, dy)), _mm256_mul_pd(gz, dz));
}

static inline __m256d avx2_wrap_pd(__m256d d) {
    const __m256d round_off = _mm256_set1_pd(33554432.0);
    const __m256d inv_round = _mm256_set1_pd(1.0 / 33554432.0);
    const __m256d half = _mm256_set1_pd(0.5);
    __m256d q = _mm256_floor_pd(_mm256_add_pd(_mm256_mul_pd(d, inv_round), half));
    return _mm256_sub_pd(d, _mm256_mul_pd(q, round_off));
}

static inline __m256d avx2_smoothstep_pd(__m256d t) {
    // t * t * t * (t * (t * 6.0 - 15.0) + 10.0) without FMA (bit-exact with Mth.smoothstep)
    const __m256d c6  = _mm256_set1_pd(6.0);
    const __m256d c15 = _mm256_set1_pd(15.0);
    const __m256d c10 = _mm256_set1_pd(10.0);
    __m256d t2 = _mm256_mul_pd(t, t);
    __m256d t3 = _mm256_mul_pd(t2, t);
    __m256d inner = _mm256_add_pd(_mm256_mul_pd(t, _mm256_sub_pd(_mm256_mul_pd(t, c6), c15)), c10);
    return _mm256_mul_pd(t3, inner);
}

static inline __m256d avx2_lerp_pd(__m256d t, __m256d a, __m256d b) {
    // a + t * (b - a) without FMA (bit-exact with Mth.lerp)
    return _mm256_add_pd(a, _mm256_mul_pd(t, _mm256_sub_pd(b, a)));
}

struct alignas(32) Octave4Block {
    alignas(32) double xo[4] = {};
    alignas(32) double yo[4] = {};
    alignas(32) double zo[4] = {};
    alignas(32) double freq[4] = {};
    alignas(32) double amp[4] = {};
    alignas(32) double valScale[4] = {};
    uint8_t perm[4][512] = {};
    int count = 0;

    void setLane(int lane, const uint8_t* p256, double x0, double y0, double z0, double f, double a, double vs) {
        xo[lane] = x0; yo[lane] = y0; zo[lane] = z0;
        freq[lane] = f; amp[lane] = a; valScale[lane] = vs;
        std::memcpy(perm[lane], p256, 256);
        std::memcpy(perm[lane] + 256, p256, 256);
    }
};

static inline void eval_octave4_no_yscale(const Octave4Block& blk, double x, double y, double z, double out4[4]) {
    const __m256d vf = _mm256_load_pd(blk.freq);
    __m256d wx = avx2_wrap_pd(_mm256_mul_pd(_mm256_set1_pd(x), vf));
    __m256d wy = avx2_wrap_pd(_mm256_mul_pd(_mm256_set1_pd(y), vf));
    __m256d wz = avx2_wrap_pd(_mm256_mul_pd(_mm256_set1_pd(z), vf));

    __m256d px = _mm256_add_pd(wx, _mm256_load_pd(blk.xo));
    __m256d py = _mm256_add_pd(wy, _mm256_load_pd(blk.yo));
    __m256d pz = _mm256_add_pd(wz, _mm256_load_pd(blk.zo));

    __m256d flx = _mm256_floor_pd(px);
    __m256d fly = _mm256_floor_pd(py);
    __m256d flz = _mm256_floor_pd(pz);

    __m256d fx = _mm256_sub_pd(px, flx);
    __m256d fy = _mm256_sub_pd(py, fly);
    __m256d fz = _mm256_sub_pd(pz, flz);

    alignas(16) int32_t ix_a[4], iy_a[4], iz_a[4];
    _mm_store_si128((__m128i*)ix_a, _mm256_cvttpd_epi32(flx));
    _mm_store_si128((__m128i*)iy_a, _mm256_cvttpd_epi32(fly));
    _mm_store_si128((__m128i*)iz_a, _mm256_cvttpd_epi32(flz));

    const uint8_t* p0 = blk.perm[0];
    const uint8_t* p1 = blk.perm[1];
    const uint8_t* p2 = blk.perm[2];
    const uint8_t* p3 = blk.perm[3];

    int xi0 = ix_a[0] & 255, yi0 = iy_a[0] & 255, zi0 = iz_a[0] & 255;
    int xi1 = ix_a[1] & 255, yi1 = iy_a[1] & 255, zi1 = iz_a[1] & 255;
    int xi2 = ix_a[2] & 255, yi2 = iy_a[2] & 255, zi2 = iz_a[2] & 255;
    int xi3 = ix_a[3] & 255, yi3 = iy_a[3] & 255, zi3 = iz_a[3] & 255;

    int a0 = p0[xi0], b0 = p0[xi0 + 1];
    int a1 = p1[xi1], b1 = p1[xi1 + 1];
    int a2 = p2[xi2], b2 = p2[xi2 + 1];
    int a3 = p3[xi3], b3 = p3[xi3 + 1];

    int aa0 = p0[a0 + yi0] + zi0, ab0 = p0[a0 + yi0 + 1] + zi0, ba0 = p0[b0 + yi0] + zi0, bb0 = p0[b0 + yi0 + 1] + zi0;
    int aa1 = p1[a1 + yi1] + zi1, ab1 = p1[a1 + yi1 + 1] + zi1, ba1 = p1[b1 + yi1] + zi1, bb1 = p1[b1 + yi1 + 1] + zi1;
    int aa2 = p2[a2 + yi2] + zi2, ab2 = p2[a2 + yi2 + 1] + zi2, ba2 = p2[b2 + yi2] + zi2, bb2 = p2[b2 + yi2 + 1] + zi2;
    int aa3 = p3[a3 + yi3] + zi3, ab3 = p3[a3 + yi3 + 1] + zi3, ba3 = p3[b3 + yi3] + zi3, bb3 = p3[b3 + yi3 + 1] + zi3;

    const __m256d one = _mm256_set1_pd(1.0);
    __m256d fx1 = _mm256_sub_pd(fx, one);
    __m256d fy1 = _mm256_sub_pd(fy, one);
    __m256d fz1 = _mm256_sub_pd(fz, one);

    __m256d g000 = avx2_grad4(p0[aa0] & 15,     p1[aa1] & 15,     p2[aa2] & 15,     p3[aa3] & 15,     fx,  fy,  fz);
    __m256d g100 = avx2_grad4(p0[ba0] & 15,     p1[ba1] & 15,     p2[ba2] & 15,     p3[ba3] & 15,     fx1, fy,  fz);
    __m256d g010 = avx2_grad4(p0[ab0] & 15,     p1[ab1] & 15,     p2[ab2] & 15,     p3[ab3] & 15,     fx,  fy1, fz);
    __m256d g110 = avx2_grad4(p0[bb0] & 15,     p1[bb1] & 15,     p2[bb2] & 15,     p3[bb3] & 15,     fx1, fy1, fz);
    __m256d g001 = avx2_grad4(p0[aa0 + 1] & 15, p1[aa1 + 1] & 15, p2[aa2 + 1] & 15, p3[aa3 + 1] & 15, fx,  fy,  fz1);
    __m256d g101 = avx2_grad4(p0[ba0 + 1] & 15, p1[ba1 + 1] & 15, p2[ba2 + 1] & 15, p3[ba3 + 1] & 15, fx1, fy,  fz1);
    __m256d g011 = avx2_grad4(p0[ab0 + 1] & 15, p1[ab1 + 1] & 15, p2[ab2 + 1] & 15, p3[ab3 + 1] & 15, fx,  fy1, fz1);
    __m256d g111 = avx2_grad4(p0[bb0 + 1] & 15, p1[bb1 + 1] & 15, p2[bb2 + 1] & 15, p3[bb3 + 1] & 15, fx1, fy1, fz1);

    __m256d u = avx2_smoothstep_pd(fx);
    __m256d v = avx2_smoothstep_pd(fy);
    __m256d w = avx2_smoothstep_pd(fz);

    __m256d x00 = avx2_lerp_pd(u, g000, g100);
    __m256d x10 = avx2_lerp_pd(u, g010, g110);
    __m256d x01 = avx2_lerp_pd(u, g001, g101);
    __m256d x11 = avx2_lerp_pd(u, g011, g111);
    __m256d y0  = avx2_lerp_pd(v, x00, x10);
    __m256d y1  = avx2_lerp_pd(v, x01, x11);
    __m256d res = avx2_lerp_pd(w, y0, y1);
    _mm256_storeu_pd(out4, res);
}

struct alignas(32) XZColumnPrecomp {
    __m256d fx, fx1, fz, fz1, u, w;
    int a[4], b[4], zi[4];
};

static inline void precomp_xz(const Octave4Block& blk, double x, double z, XZColumnPrecomp& pre) {
    const __m256d vf = _mm256_load_pd(blk.freq);
    const __m256d one = _mm256_set1_pd(1.0);
    __m256d wx = avx2_wrap_pd(_mm256_mul_pd(_mm256_set1_pd(x), vf));
    __m256d wz = avx2_wrap_pd(_mm256_mul_pd(_mm256_set1_pd(z), vf));
    __m256d px = _mm256_add_pd(wx, _mm256_load_pd(blk.xo));
    __m256d pz = _mm256_add_pd(wz, _mm256_load_pd(blk.zo));
    __m256d flx = _mm256_floor_pd(px);
    __m256d flz = _mm256_floor_pd(pz);
    pre.fx = _mm256_sub_pd(px, flx);
    pre.fz = _mm256_sub_pd(pz, flz);
    pre.fx1 = _mm256_sub_pd(pre.fx, one);
    pre.fz1 = _mm256_sub_pd(pre.fz, one);
    pre.u = avx2_smoothstep_pd(pre.fx);
    pre.w = avx2_smoothstep_pd(pre.fz);

    alignas(16) int32_t ix_a[4], iz_a[4];
    _mm_store_si128((__m128i*)ix_a, _mm256_cvttpd_epi32(flx));
    _mm_store_si128((__m128i*)iz_a, _mm256_cvttpd_epi32(flz));
    for (int i = 0; i < 4; i++) {
        int xi = ix_a[i] & 255;
        pre.a[i] = blk.perm[i][xi];
        pre.b[i] = blk.perm[i][xi + 1];
        pre.zi[i] = iz_a[i] & 255;
    }
}

static inline void eval_octave4_blended_xz(const Octave4Block& blk, const XZColumnPrecomp& pre,
        double y, double yScaleBase, double yMaxBase, double out4[4]) {
    const __m256d vf = _mm256_load_pd(blk.freq);
    __m256d wy = avx2_wrap_pd(_mm256_mul_pd(_mm256_set1_pd(y), vf));
    __m256d py = _mm256_add_pd(wy, _mm256_load_pd(blk.yo));
    __m256d fly = _mm256_floor_pd(py);
    __m256d fy = _mm256_sub_pd(py, fly);

    __m256d fyShift;
    if (yScaleBase != 0.0) {
        __m256d vys = _mm256_mul_pd(_mm256_set1_pd(yScaleBase), vf);
        __m256d vym = _mm256_mul_pd(_mm256_set1_pd(yMaxBase), vf);
        __m256d zero = _mm256_setzero_pd();
        __m256d cond = _mm256_and_pd(_mm256_cmp_pd(vym, zero, _CMP_GE_OQ), _mm256_cmp_pd(vym, fy, _CMP_LT_OQ));
        __m256d m = _mm256_blendv_pd(fy, vym, cond);
        const __m256d eps = _mm256_set1_pd(1.0000000116860974E-7);
        __m256d sh = _mm256_mul_pd(_mm256_floor_pd(_mm256_add_pd(_mm256_div_pd(m, vys), eps)), vys);
        fyShift = _mm256_sub_pd(fy, sh);
    } else {
        fyShift = fy;
    }

    alignas(16) int32_t iy_a[4];
    _mm_store_si128((__m128i*)iy_a, _mm256_cvttpd_epi32(fly));

    const uint8_t* p0 = blk.perm[0];
    const uint8_t* p1 = blk.perm[1];
    const uint8_t* p2 = blk.perm[2];
    const uint8_t* p3 = blk.perm[3];

    int yi0 = iy_a[0] & 255, yi1 = iy_a[1] & 255, yi2 = iy_a[2] & 255, yi3 = iy_a[3] & 255;
    int aa0 = p0[pre.a[0] + yi0] + pre.zi[0], ab0 = p0[pre.a[0] + yi0 + 1] + pre.zi[0];
    int ba0 = p0[pre.b[0] + yi0] + pre.zi[0], bb0 = p0[pre.b[0] + yi0 + 1] + pre.zi[0];
    int aa1 = p1[pre.a[1] + yi1] + pre.zi[1], ab1 = p1[pre.a[1] + yi1 + 1] + pre.zi[1];
    int ba1 = p1[pre.b[1] + yi1] + pre.zi[1], bb1 = p1[pre.b[1] + yi1 + 1] + pre.zi[1];
    int aa2 = p2[pre.a[2] + yi2] + pre.zi[2], ab2 = p2[pre.a[2] + yi2 + 1] + pre.zi[2];
    int ba2 = p2[pre.b[2] + yi2] + pre.zi[2], bb2 = p2[pre.b[2] + yi2 + 1] + pre.zi[2];
    int aa3 = p3[pre.a[3] + yi3] + pre.zi[3], ab3 = p3[pre.a[3] + yi3 + 1] + pre.zi[3];
    int ba3 = p3[pre.b[3] + yi3] + pre.zi[3], bb3 = p3[pre.b[3] + yi3 + 1] + pre.zi[3];

    __m256d fy1 = _mm256_sub_pd(fyShift, _mm256_set1_pd(1.0));
    __m256d fx = pre.fx, fx1 = pre.fx1, fz = pre.fz, fz1 = pre.fz1;

    __m256d g000 = avx2_grad4(p0[aa0] & 15,     p1[aa1] & 15,     p2[aa2] & 15,     p3[aa3] & 15,     fx,  fyShift, fz);
    __m256d g100 = avx2_grad4(p0[ba0] & 15,     p1[ba1] & 15,     p2[ba2] & 15,     p3[ba3] & 15,     fx1, fyShift, fz);
    __m256d g010 = avx2_grad4(p0[ab0] & 15,     p1[ab1] & 15,     p2[ab2] & 15,     p3[ab3] & 15,     fx,  fy1,     fz);
    __m256d g110 = avx2_grad4(p0[bb0] & 15,     p1[bb1] & 15,     p2[bb2] & 15,     p3[bb3] & 15,     fx1, fy1,     fz);
    __m256d g001 = avx2_grad4(p0[aa0 + 1] & 15, p1[aa1 + 1] & 15, p2[aa2 + 1] & 15, p3[aa3 + 1] & 15, fx,  fyShift, fz1);
    __m256d g101 = avx2_grad4(p0[ba0 + 1] & 15, p1[ba1 + 1] & 15, p2[ba2 + 1] & 15, p3[ba3 + 1] & 15, fx1, fyShift, fz1);
    __m256d g011 = avx2_grad4(p0[ab0 + 1] & 15, p1[ab1 + 1] & 15, p2[ab2 + 1] & 15, p3[ab3 + 1] & 15, fx,  fy1,     fz1);
    __m256d g111 = avx2_grad4(p0[bb0 + 1] & 15, p1[bb1 + 1] & 15, p2[bb2 + 1] & 15, p3[bb3 + 1] & 15, fx1, fy1,     fz1);

    __m256d u = pre.u;
    __m256d v = avx2_smoothstep_pd(fy);
    __m256d w = pre.w;

    __m256d x00 = avx2_lerp_pd(u, g000, g100);
    __m256d x10 = avx2_lerp_pd(u, g010, g110);
    __m256d x01 = avx2_lerp_pd(u, g001, g101);
    __m256d x11 = avx2_lerp_pd(u, g011, g111);
    __m256d y0  = avx2_lerp_pd(v, x00, x10);
    __m256d y1  = avx2_lerp_pd(v, x01, x11);
    __m256d res = avx2_lerp_pd(w, y0, y1);
    _mm256_storeu_pd(out4, res);
}

static inline void eval_octave4_blended(const Octave4Block& blk, double x, double y, double z, double yScaleBase, double yMaxBase, double out4[4]) {
    XZColumnPrecomp pre;
    precomp_xz(blk, x, z, pre);
    eval_octave4_blended_xz(blk, pre, y, yScaleBase, yMaxBase, out4);
}

struct NativeBlendedNoise {
    std::vector<Octave4Block> mainBlocks;
    std::vector<Octave4Block> minBlocks;
    std::vector<Octave4Block> maxBlocks;
    double xzMultiplier;
    double yMultiplier;
    double xzFactor;
    double yFactor;
    double smearScaleMultiplier;

    double eval(int bx, int by, int bz) const {
        double d = (double)bx * xzMultiplier;
        double e = (double)by * yMultiplier;
        double f = (double)bz * xzMultiplier;
        double g = d / xzFactor;
        double h = e / yFactor;
        double j = f / xzFactor;
        double k = yMultiplier * smearScaleMultiplier;
        double l = k / yFactor;

        double mainSum = 0.0;
        double out4[4];
        for (const auto& blk : mainBlocks) {
            eval_octave4_blended(blk, g, h, j, l, h, out4);
            for (int i = 0; i < blk.count; i++) {
                mainSum += out4[i] / blk.freq[i];
            }
        }
        double q = (mainSum / 10.0 + 1.0) / 2.0;
        bool skipMin = q >= 1.0;
        bool skipMax = q <= 0.0;

        double minSum = 0.0;
        if (!skipMin) {
            for (const auto& blk : minBlocks) {
                eval_octave4_blended(blk, d, e, f, k, e, out4);
                for (int i = 0; i < blk.count; i++) {
                    minSum += out4[i] / blk.freq[i];
                }
            }
        }
        double maxSum = 0.0;
        if (!skipMax) {
            for (const auto& blk : maxBlocks) {
                eval_octave4_blended(blk, d, e, f, k, e, out4);
                for (int i = 0; i < blk.count; i++) {
                    maxSum += out4[i] / blk.freq[i];
                }
            }
        }
        double a = minSum / 512.0;
        double b = maxSum / 512.0;
        double lerped = q < 0.0 ? a : (q > 1.0 ? b : a + q * (b - a));
        return lerped / 128.0;
    }

    void evalColumn(int bx, int bz, const int* ys, int count, double* out) const {
        double d = (double)bx * xzMultiplier;
        double f = (double)bz * xzMultiplier;
        double g = d / xzFactor;
        double j = f / xzFactor;
        double k = yMultiplier * smearScaleMultiplier;
        double l = k / yFactor;

        int nMain = (int)mainBlocks.size();
        int nMin = (int)minBlocks.size();
        int nMax = (int)maxBlocks.size();
        // Vanilla BlendedNoise always has <= 2 main blocks (8 octaves) and <= 4 min/max blocks (16 octaves).
        if (nMain > 4 || nMin > 8 || nMax > 8) {
            for (int yi = 0; yi < count; yi++) out[yi] = eval(bx, ys[yi], bz);
            return;
        }
        XZColumnPrecomp mainPre[4];
        XZColumnPrecomp minPre[8];
        XZColumnPrecomp maxPre[8];
        for (int b = 0; b < nMain; b++) precomp_xz(mainBlocks[b], g, j, mainPre[b]);
        bool minReady = false, maxReady = false;

        double out4[4];
        for (int yi = 0; yi < count; yi++) {
            double e = (double)ys[yi] * yMultiplier;
            double h = e / yFactor;
            double mainSum = 0.0;
            for (int b = 0; b < nMain; b++) {
                const auto& blk = mainBlocks[b];
                eval_octave4_blended_xz(blk, mainPre[b], h, l, h, out4);
                for (int i = 0; i < blk.count; i++) {
                    mainSum += out4[i] / blk.freq[i];
                }
            }
            double q = (mainSum / 10.0 + 1.0) / 2.0;
            double minSum = 0.0;
            if (!(q >= 1.0)) {
                if (!minReady) {
                    for (int b = 0; b < nMin; b++) precomp_xz(minBlocks[b], d, f, minPre[b]);
                    minReady = true;
                }
                for (int b = 0; b < nMin; b++) {
                    const auto& blk = minBlocks[b];
                    eval_octave4_blended_xz(blk, minPre[b], e, k, e, out4);
                    for (int i = 0; i < blk.count; i++) {
                        minSum += out4[i] / blk.freq[i];
                    }
                }
            }
            double maxSum = 0.0;
            if (!(q <= 0.0)) {
                if (!maxReady) {
                    for (int b = 0; b < nMax; b++) precomp_xz(maxBlocks[b], d, f, maxPre[b]);
                    maxReady = true;
                }
                for (int b = 0; b < nMax; b++) {
                    const auto& blk = maxBlocks[b];
                    eval_octave4_blended_xz(blk, maxPre[b], e, k, e, out4);
                    for (int i = 0; i < blk.count; i++) {
                        maxSum += out4[i] / blk.freq[i];
                    }
                }
            }
            double a = minSum / 512.0;
            double b = maxSum / 512.0;
            double lerped = q < 0.0 ? a : (q > 1.0 ? b : a + q * (b - a));
            out[yi] = lerped / 128.0;
        }
    }
};

struct NativeNormalNoise {
    std::vector<Octave4Block> firstBlocks;
    std::vector<Octave4Block> secondBlocks;
    double valueFactor;

    double eval(double x, double y, double z) const {
        constexpr double INPUT_FACTOR = 1.0181268882175227;
        double out4[4];
        double sum1 = 0.0;
        for (const auto& blk : firstBlocks) {
            eval_octave4_no_yscale(blk, x, y, z, out4);
            for (int i = 0; i < blk.count; i++) {
                sum1 += (blk.amp[i] * out4[i]) * blk.valScale[i];
            }
        }
        double sx = x * INPUT_FACTOR;
        double sy = y * INPUT_FACTOR;
        double sz = z * INPUT_FACTOR;
        double sum2 = 0.0;
        for (const auto& blk : secondBlocks) {
            eval_octave4_no_yscale(blk, sx, sy, sz, out4);
            for (int i = 0; i < blk.count; i++) {
                sum2 += (blk.amp[i] * out4[i]) * blk.valScale[i];
            }
        }
        return (sum1 + sum2) * valueFactor;
    }
};

static std::vector<Octave4Block> pack_octave_blocks(
        const uint8_t* perms, const double* origins, const double* freqs,
        const double* amps, const double* vals, int count) {
    std::vector<Octave4Block> blocks;
    int numBlocks = (count + 3) / 4;
    blocks.resize(numBlocks);
    for (int b = 0; b < numBlocks; b++) {
        Octave4Block& blk = blocks[b];
        int rem = count - b * 4;
        blk.count = rem < 4 ? rem : 4;
        for (int i = 0; i < blk.count; i++) {
            int idx = b * 4 + i;
            blk.setLane(i, perms + (size_t)idx * 256,
                    origins[idx * 3], origins[idx * 3 + 1], origins[idx * 3 + 2],
                    freqs[idx], amps ? amps[idx] : 1.0, vals ? vals[idx] : 1.0);
        }
        // Pad unused lanes with safe non-zero freq so division never produces NaN.
        for (int i = blk.count; i < 4; i++) {
            blk.freq[i] = 1.0;
        }
    }
    return blocks;
}

#pragma fp_contract(on)

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_erosionSample(JNIEnv* env, jclass,
        jlong seed, jdoubleArray nodes16, jdouble x, jdouble z, jdoubleArray out4) {
    double node[16];
    env->GetDoubleArrayRegion(nodes16, 0, 16, node);
    double res[4];
    erosion_sample_one((int64_t)seed, node, x, z, res);
    env->SetDoubleArrayRegion(out4, 0, 4, res);
}

JNIEXPORT void JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_erosionSampleBatch(JNIEnv* env, jclass,
        jlong seed, jdoubleArray nodes16, jdoubleArray xs, jdoubleArray zs, jint count, jdoubleArray out4xCount) {
    if (count <= 0) return;
    double node[16];
    env->GetDoubleArrayRegion(nodes16, 0, 16, node);

    double stackX[32], stackZ[32], stackOut[32 * 4];
    std::vector<double> heapX, heapZ, heapOut;
    double* px = stackX;
    double* pz = stackZ;
    double* pout = stackOut;
    if (count > 32) {
        heapX.resize(count); heapZ.resize(count); heapOut.resize((size_t)count * 4);
        px = heapX.data(); pz = heapZ.data(); pout = heapOut.data();
    }
    env->GetDoubleArrayRegion(xs, 0, count, px);
    env->GetDoubleArrayRegion(zs, 0, count, pz);
    for (int i = 0; i < count; i++) {
        erosion_sample_one((int64_t)seed, node, px[i], pz[i], pout + (size_t)i * 4);
    }
    env->SetDoubleArrayRegion(out4xCount, 0, count * 4, pout);
}

JNIEXPORT jboolean JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_submergedFine(JNIEnv* env, jclass,
        jdoubleArray segData, jint segCount, jlong salt, jint x, jint y, jint z, jlongArray outLayers) {
    if (segCount <= 0) return JNI_FALSE;
    constexpr int STRIDE = 48;
    double stackBuf[32 * STRIDE];
    std::vector<double> heapBuf;
    const double* segs = stackBuf;
    if (segCount <= 32) {
        env->GetDoubleArrayRegion(segData, 0, segCount * STRIDE, stackBuf);
    } else {
        heapBuf.resize((size_t)segCount * STRIDE);
        env->GetDoubleArrayRegion(segData, 0, segCount * STRIDE, heapBuf.data());
        segs = heapBuf.data();
    }
    int nearIdx[64], closeIdx[64];
    std::vector<int> heapNear, heapClose;
    int* near = nearIdx; int* close = closeIdx;
    if (segCount > 64) {
        heapNear.resize(segCount); heapClose.resize(segCount);
        near = heapNear.data(); close = heapClose.data();
    }
    int64_t layers[8];
    if (!submerged_fine_one(segs, nullptr, segCount, (int64_t)salt, x, y, z, near, close, layers)) {
        return JNI_FALSE;
    }
    env->SetLongArrayRegion(outLayers, 0, 8, (const jlong*)layers);
    return JNI_TRUE;
}

JNIEXPORT jint JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_submergedFineBatch(JNIEnv* env, jclass,
        jdoubleArray segData, jint segCount, jlong salt,
        jintArray coordsXYZ, jint blockCount, jlongArray outLayers, jintArray outIndices) {
    if (segCount <= 0 || blockCount <= 0) return 0;
    constexpr int STRIDE = 48;
    constexpr double BLOCK_RADIUS = 0.8660254037844386;
    constexpr double BOX = 2.8 + BLOCK_RADIUS;

    std::vector<double> segBuf((size_t)segCount * STRIDE);
    env->GetDoubleArrayRegion(segData, 0, segCount * STRIDE, segBuf.data());
    const double* segs = segBuf.data();

    std::vector<jint> coords((size_t)blockCount * 3);
    env->GetIntArrayRegion(coordsXYZ, 0, blockCount * 3, coords.data());

    // Compute batch AABB and pre-filter segments ONCE for all blocks in the chunk!
    int mnX = coords[0], mxX = coords[0];
    int mnY = coords[1], mxY = coords[1];
    int mnZ = coords[2], mxZ = coords[2];
    for (int b = 1; b < blockCount; b++) {
        int cx = coords[b * 3], cy = coords[b * 3 + 1], cz = coords[b * 3 + 2];
        if (cx < mnX) mnX = cx; else if (cx > mxX) mxX = cx;
        if (cy < mnY) mnY = cy; else if (cy > mxY) mxY = cy;
        if (cz < mnZ) mnZ = cz; else if (cz > mxZ) mxZ = cz;
    }
    double boxMinX = mnX + 0.5 - BOX, boxMaxX = mxX + 0.5 + BOX;
    double boxMinY = mnY + 0.5 - BOX, boxMaxY = mxY + 0.5 + BOX;
    double boxMinZ = mnZ + 0.5 - BOX, boxMaxZ = mxZ + 0.5 + BOX;

    std::vector<int> active;
    active.reserve(segCount);
    for (int i = 0; i < segCount; i++) {
        const double* g = segs + i * STRIDE;
        if (g[9] < boxMinX || g[6] > boxMaxX
                || g[10] < boxMinY || g[7] > boxMaxY
                || g[11] < boxMinZ || g[8] > boxMaxZ) continue;
        active.push_back(i);
    }
    int activeCount = (int)active.size();
    if (activeCount == 0) return 0;

    std::vector<int> near(activeCount), close(activeCount);
    std::vector<jlong> layersOut;
    std::vector<jint> indicesOut;
    int reserveHits = (int)blockCount < 256 ? (int)blockCount : 256;
    layersOut.reserve((size_t)reserveHits * 8);
    indicesOut.reserve((size_t)reserveHits);

    int64_t layers[8];
    for (int b = 0; b < blockCount; b++) {
        int x = coords[b * 3], y = coords[b * 3 + 1], z = coords[b * 3 + 2];
        if (submerged_fine_one(segs, active.data(), activeCount, (int64_t)salt, x, y, z, near.data(), close.data(), layers)) {
            indicesOut.push_back(b);
            for (int l = 0; l < 8; l++) layersOut.push_back((jlong)layers[l]);
        }
    }
    int hits = (int)indicesOut.size();
    if (hits > 0) {
        env->SetLongArrayRegion(outLayers, 0, hits * 8, layersOut.data());
        env->SetIntArrayRegion(outIndices, 0, hits, indicesOut.data());
    }
    return hits;
}

JNIEXPORT jboolean JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_squeezeFine(JNIEnv* env, jclass,
        jdoubleArray segData, jint segCount, jlong salt, jint x, jint y, jint z, jlongArray outLayers) {
    if (segCount <= 0) return JNI_FALSE;
    constexpr int STRIDE = 32;
    double stackBuf[32 * STRIDE];
    std::vector<double> heapBuf;
    const double* segs = stackBuf;
    if (segCount <= 32) {
        env->GetDoubleArrayRegion(segData, 0, segCount * STRIDE, stackBuf);
    } else {
        heapBuf.resize((size_t)segCount * STRIDE);
        env->GetDoubleArrayRegion(segData, 0, segCount * STRIDE, heapBuf.data());
        segs = heapBuf.data();
    }
    int nearIdx[64], closeIdx[64];
    std::vector<int> heapNear, heapClose;
    int* near = nearIdx; int* close = closeIdx;
    if (segCount > 64) {
        heapNear.resize(segCount); heapClose.resize(segCount);
        near = heapNear.data(); close = heapClose.data();
    }
    int64_t layers[8];
    if (!squeeze_fine_one(segs, nullptr, segCount, (int64_t)salt, x, y, z, near, close, layers)) {
        return JNI_FALSE;
    }
    env->SetLongArrayRegion(outLayers, 0, 8, (const jlong*)layers);
    return JNI_TRUE;
}

JNIEXPORT jint JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_squeezeFineBatch(JNIEnv* env, jclass,
        jdoubleArray segData, jint segCount, jlong salt,
        jintArray coordsXYZ, jint blockCount, jlongArray outLayers, jintArray outIndices) {
    if (segCount <= 0 || blockCount <= 0) return 0;
    constexpr int STRIDE = 32;
    constexpr double BLOCK_RADIUS = 0.8660254037844386;

    std::vector<double> segBuf((size_t)segCount * STRIDE);
    env->GetDoubleArrayRegion(segData, 0, segCount * STRIDE, segBuf.data());
    const double* segs = segBuf.data();

    std::vector<jint> coords((size_t)blockCount * 3);
    env->GetIntArrayRegion(coordsXYZ, 0, blockCount * 3, coords.data());

    int mnX = coords[0], mxX = coords[0];
    int mnY = coords[1], mxY = coords[1];
    int mnZ = coords[2], mxZ = coords[2];
    for (int b = 1; b < blockCount; b++) {
        int cx = coords[b * 3], cy = coords[b * 3 + 1], cz = coords[b * 3 + 2];
        if (cx < mnX) mnX = cx; else if (cx > mxX) mxX = cx;
        if (cy < mnY) mnY = cy; else if (cy > mxY) mxY = cy;
        if (cz < mnZ) mnZ = cz; else if (cz > mxZ) mxZ = cz;
    }
    double boxMinX = mnX + 0.5, boxMaxX = mxX + 0.5;
    double boxMinY = mnY + 0.5, boxMaxY = mxY + 0.5;
    double boxMinZ = mnZ + 0.5, boxMaxZ = mxZ + 0.5;

    std::vector<int> active;
    active.reserve(segCount);
    for (int i = 0; i < segCount; i++) {
        const double* g = segs + i * STRIDE;
        double r = g[14] + BLOCK_RADIUS;
        if (g[11] + r < boxMinX || g[8] - r > boxMaxX
                || g[12] + r < boxMinY || g[9] - r > boxMaxY
                || g[13] + r < boxMinZ || g[10] - r > boxMaxZ) continue;
        active.push_back(i);
    }
    int activeCount = (int)active.size();
    if (activeCount == 0) return 0;

    std::vector<int> near(activeCount), close(activeCount);
    std::vector<jlong> layersOut;
    std::vector<jint> indicesOut;
    int reserveHits = (int)blockCount < 256 ? (int)blockCount : 256;
    layersOut.reserve((size_t)reserveHits * 8);
    indicesOut.reserve((size_t)reserveHits);

    int64_t layers[8];
    for (int b = 0; b < blockCount; b++) {
        int x = coords[b * 3], y = coords[b * 3 + 1], z = coords[b * 3 + 2];
        if (squeeze_fine_one(segs, active.data(), activeCount, (int64_t)salt, x, y, z, near.data(), close.data(), layers)) {
            indicesOut.push_back(b);
            for (int l = 0; l < 8; l++) layersOut.push_back((jlong)layers[l]);
        }
    }
    int hits = (int)indicesOut.size();
    if (hits > 0) {
        env->SetLongArrayRegion(outLayers, 0, hits * 8, layersOut.data());
        env->SetIntArrayRegion(outIndices, 0, hits, indicesOut.data());
    }
    return hits;
}

JNIEXPORT jdouble JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_cliffGeologyRelief(JNIEnv*, jclass,
        jlong seed, jint forcedKind, jdouble x, jdouble y, jdouble z) {
    return tl_geo.relief((int64_t)seed, forcedKind, x, y, z);
}

JNIEXPORT jlong JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_cliffMask(JNIEnv* env, jclass,
        jlong seed, jint forcedKind,
        jlong coarseId, jobject coarseEnv, jint coarseW, jint coarseH,
        jlong wallId, jobject wallEnv, jint wallW, jint wallH,
        jdoubleArray samples, jint offset,
        jint blockX, jint blockY, jint blockZ,
        jint west, jint east, jint north, jint south,
        jintArray missCoords, jdoubleArray missValues) {
    jdouble s[8];
    env->GetDoubleArrayRegion(samples, offset, 8, s);
    if (env->ExceptionCheck()) return 0;
    return (jlong)tl_cliff.mask(
            env, (int64_t)seed, forcedKind,
            (int64_t)coarseId, coarseEnv, coarseW, coarseH,
            (int64_t)wallId, wallEnv, wallW, wallH,
            s, blockX, blockY, blockZ,
            west, east, north, south,
            missCoords, missValues);
}

JNIEXPORT jlong JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_cliffMask2D(JNIEnv* env, jclass,
        jlong seed, jint forcedKind,
        jlong worldId, jobject coarseEnv, jint coarseW, jint coarseH, jdouble coarseYOff,
        jobject wallEnv, jint wallW, jint wallH, jdouble wallYOff,
        jdoubleArray samples, jint offset,
        jint blockX, jint blockY, jint blockZ,
        jint west, jint east, jint north, jint south,
        jintArray missCoords, jdoubleArray missValues) {
    jdouble s[8];
    env->GetDoubleArrayRegion(samples, offset, 8, s);
    if (env->ExceptionCheck()) return 0;
    return (jlong)tl_cliff.mask2D(
            env, (int64_t)seed, forcedKind,
            (int64_t)worldId, coarseEnv, coarseW, coarseH, coarseYOff,
            wallEnv, wallW, wallH, wallYOff,
            s, blockX, blockY, blockZ,
            west, east, north, south,
            missCoords, missValues);
}

JNIEXPORT jlong JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_createBlendedNoise(JNIEnv* env, jclass,
        jbyteArray mainPerms, jdoubleArray mainOrigins, jdoubleArray mainFreqs, jint mainCount,
        jbyteArray minPerms, jdoubleArray minOrigins, jdoubleArray minFreqs, jint minCount,
        jbyteArray maxPerms, jdoubleArray maxOrigins, jdoubleArray maxFreqs, jint maxCount,
        jdouble xzMultiplier, jdouble yMultiplier, jdouble xzFactor, jdouble yFactor, jdouble smearScaleMultiplier) {
    auto* n = new NativeBlendedNoise();
    n->xzMultiplier = xzMultiplier;
    n->yMultiplier = yMultiplier;
    n->xzFactor = xzFactor;
    n->yFactor = yFactor;
    n->smearScaleMultiplier = smearScaleMultiplier;

    auto loadGroup = [&](jbyteArray bp, jdoubleArray bo, jdoubleArray bf, int cnt) -> std::vector<Octave4Block> {
        if (cnt <= 0) return {};
        std::vector<uint8_t> p((size_t)cnt * 256);
        std::vector<double> o((size_t)cnt * 3);
        std::vector<double> f((size_t)cnt);
        env->GetByteArrayRegion(bp, 0, cnt * 256, (jbyte*)p.data());
        env->GetDoubleArrayRegion(bo, 0, cnt * 3, o.data());
        env->GetDoubleArrayRegion(bf, 0, cnt, f.data());
        return pack_octave_blocks(p.data(), o.data(), f.data(), nullptr, nullptr, cnt);
    };
    n->mainBlocks = loadGroup(mainPerms, mainOrigins, mainFreqs, mainCount);
    n->minBlocks = loadGroup(minPerms, minOrigins, minFreqs, minCount);
    n->maxBlocks = loadGroup(maxPerms, maxOrigins, maxFreqs, maxCount);
    return (jlong)(uintptr_t)n;
}

JNIEXPORT void JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_freeBlendedNoise(JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<NativeBlendedNoise*>((uintptr_t)handle);
}

JNIEXPORT jdouble JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_blendedNoiseEval(JNIEnv*, jclass, jlong handle, jint bx, jint by, jint bz) {
    return reinterpret_cast<const NativeBlendedNoise*>((uintptr_t)handle)->eval(bx, by, bz);
}

JNIEXPORT void JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_blendedNoiseEvalColumn(JNIEnv* env, jclass,
        jlong handle, jint bx, jint bz, jintArray ysArr, jint count, jdoubleArray outArr) {
    if (count <= 0) return;
    int stackYs[64];
    double stackOut[64];
    std::vector<int> heapYs;
    std::vector<double> heapOut;
    int* pys = stackYs;
    double* pout = stackOut;
    if (count > 64) {
        heapYs.resize(count);
        heapOut.resize(count);
        pys = heapYs.data();
        pout = heapOut.data();
    }
    env->GetIntArrayRegion(ysArr, 0, count, (jint*)pys);
    reinterpret_cast<const NativeBlendedNoise*>((uintptr_t)handle)->evalColumn(bx, bz, pys, count, pout);
    env->SetDoubleArrayRegion(outArr, 0, count, pout);
}

JNIEXPORT jlong JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_createNormalNoise(JNIEnv* env, jclass,
        jbyteArray firstPerms, jdoubleArray firstOrigins, jdoubleArray firstFreqs, jdoubleArray firstAmps, jdoubleArray firstVals, jint firstCount,
        jbyteArray secondPerms, jdoubleArray secondOrigins, jdoubleArray secondFreqs, jdoubleArray secondAmps, jdoubleArray secondVals, jint secondCount,
        jdouble valueFactor) {
    auto* n = new NativeNormalNoise();
    n->valueFactor = valueFactor;

    auto loadGroup = [&](jbyteArray bp, jdoubleArray bo, jdoubleArray bf, jdoubleArray ba, jdoubleArray bv, int cnt) -> std::vector<Octave4Block> {
        if (cnt <= 0) return {};
        std::vector<uint8_t> p((size_t)cnt * 256);
        std::vector<double> o((size_t)cnt * 3);
        std::vector<double> f((size_t)cnt);
        std::vector<double> a((size_t)cnt);
        std::vector<double> v((size_t)cnt);
        env->GetByteArrayRegion(bp, 0, cnt * 256, (jbyte*)p.data());
        env->GetDoubleArrayRegion(bo, 0, cnt * 3, o.data());
        env->GetDoubleArrayRegion(bf, 0, cnt, f.data());
        env->GetDoubleArrayRegion(ba, 0, cnt, a.data());
        env->GetDoubleArrayRegion(bv, 0, cnt, v.data());
        return pack_octave_blocks(p.data(), o.data(), f.data(), a.data(), v.data(), cnt);
    };
    n->firstBlocks = loadGroup(firstPerms, firstOrigins, firstFreqs, firstAmps, firstVals, firstCount);
    n->secondBlocks = loadGroup(secondPerms, secondOrigins, secondFreqs, secondAmps, secondVals, secondCount);
    return (jlong)(uintptr_t)n;
}

JNIEXPORT void JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_freeNormalNoise(JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<NativeNormalNoise*>((uintptr_t)handle);
}

JNIEXPORT jdouble JNICALL
Java_dev_microvoxel_worldgen_NativeWorldgen_normalNoiseEval(JNIEnv*, jclass, jlong handle, jdouble x, jdouble y, jdouble z) {
    return reinterpret_cast<const NativeNormalNoise*>((uintptr_t)handle)->eval(x, y, z);
}

} // extern "C"
