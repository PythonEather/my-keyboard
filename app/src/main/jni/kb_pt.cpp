// kb_pt: see kb_pt.h. Plain C++17, no exceptions, no RTTI.
#include "kb_pt.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <thread>
#include <vector>

namespace kbpt {
namespace {

constexpr int W = 160;
constexpr int H = 90;
constexpr int kMaxBounces = 4;
constexpr float kPi = 3.14159265f;

struct V3 { float x, y, z; };
inline V3 operator+(V3 a, V3 b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
inline V3 operator-(V3 a, V3 b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
inline V3 operator*(V3 a, float s) { return {a.x * s, a.y * s, a.z * s}; }
inline V3 operator*(V3 a, V3 b) { return {a.x * b.x, a.y * b.y, a.z * b.z}; }
inline float dot(V3 a, V3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
inline V3 cross(V3 a, V3 b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
inline V3 norm(V3 a) { return a * (1.f / std::sqrt(dot(a, a))); }
inline float comp(const V3& v, int axis) { return axis == 0 ? v.x : (axis == 1 ? v.y : v.z); }

struct Tri { V3 v0, e1, e2, n; int mat; };
// leaf: count > 0, a = first triangle; inner: count == 0, a and b = the two children
struct Node { float lo[3]; float hi[3]; int a; int b; int count; };
struct Mat { V3 albedo; V3 emit; };

// the light: a square just under the ceiling, facing down
constexpr float kLightLo = -0.3f;
constexpr float kLightSize = 0.6f;
constexpr float kLightY = 1.99f;
constexpr float kLightArea = kLightSize * kLightSize;
constexpr float kLightLe = 15.f;

struct Scene {
    std::vector<Tri> tris;
    std::vector<Node> nodes;
    Mat mats[4];
};

void addTri(std::vector<Tri>& t, V3 a, V3 b, V3 c, int mat) {
    Tri r;
    r.v0 = a; r.e1 = b - a; r.e2 = c - a;
    r.n = norm(cross(r.e1, r.e2));
    r.mat = mat;
    t.push_back(r);
}

// a flat sheet o + u s + v t (s, t in 0..1) cut into cells x cells squares, two triangles each
void addGrid(std::vector<Tri>& t, V3 o, V3 u, V3 v, int cells, int mat) {
    const float k = 1.f / static_cast<float>(cells);
    for (int i = 0; i < cells; i++) {
        for (int j = 0; j < cells; j++) {
            const V3 p00 = o + u * (i * k) + v * (j * k);
            const V3 p10 = o + u * ((i + 1) * k) + v * (j * k);
            const V3 p01 = o + u * (i * k) + v * ((j + 1) * k);
            const V3 p11 = o + u * ((i + 1) * k) + v * ((j + 1) * k);
            addTri(t, p00, p10, p11, mat);
            addTri(t, p00, p11, p01, mat);
        }
    }
}

void addBox(std::vector<Tri>& t, V3 lo, V3 hi, int mat) {
    const float dx = hi.x - lo.x, dy = hi.y - lo.y, dz = hi.z - lo.z;
    addGrid(t, {lo.x, lo.y, lo.z}, {dx, 0, 0}, {0, 0, dz}, 1, mat);   // bottom
    addGrid(t, {lo.x, hi.y, lo.z}, {dx, 0, 0}, {0, 0, dz}, 1, mat);   // top
    addGrid(t, {lo.x, lo.y, hi.z}, {dx, 0, 0}, {0, dy, 0}, 1, mat);   // front
    addGrid(t, {lo.x, lo.y, lo.z}, {dx, 0, 0}, {0, dy, 0}, 1, mat);   // back
    addGrid(t, {lo.x, lo.y, lo.z}, {0, 0, dz}, {0, dy, 0}, 1, mat);   // left
    addGrid(t, {hi.x, lo.y, lo.z}, {0, 0, dz}, {0, dy, 0}, 1, mat);   // right
}

int buildNode(Scene& s, std::vector<int>& idx, const std::vector<V3>& cen, const std::vector<Tri>& src, int first, int count) {
    const int me = static_cast<int>(s.nodes.size());
    s.nodes.push_back(Node{});
    float lo[3] = {1e30f, 1e30f, 1e30f}, hi[3] = {-1e30f, -1e30f, -1e30f};
    float clo[3] = {1e30f, 1e30f, 1e30f}, chi[3] = {-1e30f, -1e30f, -1e30f};
    for (int k = first; k < first + count; k++) {
        const Tri& t = src[idx[k]];
        const V3 p[3] = {t.v0, t.v0 + t.e1, t.v0 + t.e2};
        for (int q = 0; q < 3; q++) {
            for (int a = 0; a < 3; a++) {
                lo[a] = std::min(lo[a], comp(p[q], a));
                hi[a] = std::max(hi[a], comp(p[q], a));
            }
        }
        for (int a = 0; a < 3; a++) {
            clo[a] = std::min(clo[a], comp(cen[idx[k]], a));
            chi[a] = std::max(chi[a], comp(cen[idx[k]], a));
        }
    }
    Node n{};
    for (int a = 0; a < 3; a++) { n.lo[a] = lo[a]; n.hi[a] = hi[a]; }
    int axis = 0;
    if (chi[1] - clo[1] > chi[axis] - clo[axis]) axis = 1;
    if (chi[2] - clo[2] > chi[axis] - clo[axis]) axis = 2;
    if (count <= 4 || chi[axis] - clo[axis] < 1e-6f) {
        n.a = first; n.b = 0; n.count = count;
        s.nodes[me] = n;
        return me;
    }
    const int mid = first + count / 2;
    std::nth_element(idx.begin() + first, idx.begin() + mid, idx.begin() + first + count,
                     [&](int p, int q) { return comp(cen[p], axis) < comp(cen[q], axis); });
    const int l = buildNode(s, idx, cen, src, first, mid - first);
    const int r = buildNode(s, idx, cen, src, mid, first + count - mid);
    n.a = l; n.b = r; n.count = 0;
    s.nodes[me] = n;
    return me;
}

void buildScene(Scene& s) {
    s.mats[0] = {{0.70f, 0.70f, 0.70f}, {0, 0, 0}};   // white
    s.mats[1] = {{0.70f, 0.12f, 0.10f}, {0, 0, 0}};   // red
    s.mats[2] = {{0.12f, 0.60f, 0.15f}, {0, 0, 0}};   // green
    s.mats[3] = {{0, 0, 0}, {kLightLe, kLightLe, kLightLe}};
    std::vector<Tri> src;
    src.reserve(4096);
    addGrid(src, {-1, 0, -1}, {2, 0, 0}, {0, 0, 2}, 32, 0);   // floor, cut up so that the BVH has work to do
    addGrid(src, {-1, 2, -1}, {2, 0, 0}, {0, 0, 2}, 8, 0);    // ceiling
    addGrid(src, {-1, 0, -1}, {2, 0, 0}, {0, 2, 0}, 16, 0);   // back wall
    addGrid(src, {-1, 0, -1}, {0, 0, 2}, {0, 2, 0}, 16, 1);   // left wall, red
    addGrid(src, {1, 0, -1}, {0, 0, 2}, {0, 2, 0}, 16, 2);    // right wall, green
    addBox(src, {-0.55f, 0.f, -0.60f}, {-0.10f, 1.10f, -0.15f}, 0);   // tall box
    addBox(src, {0.15f, 0.f, -0.20f}, {0.60f, 0.55f, 0.25f}, 0);      // short box
    addGrid(src, {kLightLo, kLightY, kLightLo}, {kLightSize, 0, 0}, {0, 0, kLightSize}, 1, 3);   // the light
    std::vector<V3> cen(src.size());
    for (size_t i = 0; i < src.size(); i++) cen[i] = src[i].v0 + (src[i].e1 + src[i].e2) * (1.f / 3.f);
    std::vector<int> idx(src.size());
    for (size_t i = 0; i < idx.size(); i++) idx[i] = static_cast<int>(i);
    s.nodes.reserve(src.size());
    buildNode(s, idx, cen, src, 0, static_cast<int>(src.size()));
    s.tris.resize(src.size());
    for (size_t i = 0; i < idx.size(); i++) s.tris[i] = src[idx[i]];
}

struct Rng {
    uint32_t s;
    inline float next() {
        s ^= s << 13; s ^= s >> 17; s ^= s << 5;
        return static_cast<float>(s >> 8) * (1.f / 16777216.f);
    }
};

inline uint32_t seedFor(uint32_t pixel, uint32_t frame) {
    uint32_t h = pixel * 747796405u + frame * 2891336453u + 1u;
    h ^= h >> 16; h *= 0x7feb352du; h ^= h >> 15; h *= 0x846ca68bu; h ^= h >> 16;
    return h ? h : 1u;
}

inline bool boxHit(const Node& n, V3 o, V3 inv, float tmax) {
    float a = (n.lo[0] - o.x) * inv.x, b = (n.hi[0] - o.x) * inv.x;
    float t0 = std::max(0.f, std::min(a, b)), t1 = std::min(tmax, std::max(a, b));
    a = (n.lo[1] - o.y) * inv.y; b = (n.hi[1] - o.y) * inv.y;
    t0 = std::max(t0, std::min(a, b)); t1 = std::min(t1, std::max(a, b));
    a = (n.lo[2] - o.z) * inv.z; b = (n.hi[2] - o.z) * inv.z;
    t0 = std::max(t0, std::min(a, b)); t1 = std::min(t1, std::max(a, b));
    return t0 <= t1;
}

inline bool triHit(const Tri& t, V3 o, V3 d, float tmax, float& tOut) {
    const V3 p = cross(d, t.e2);
    const float det = dot(t.e1, p);
    if (std::fabs(det) < 1e-9f) return false;
    const float invDet = 1.f / det;
    const V3 sv = o - t.v0;
    const float u = dot(sv, p) * invDet;
    if (u < 0.f || u > 1.f) return false;
    const V3 q = cross(sv, t.e1);
    const float v = dot(d, q) * invDet;
    if (v < 0.f || u + v > 1.f) return false;
    const float tt = dot(t.e2, q) * invDet;
    if (tt < 1e-4f || tt >= tmax) return false;
    tOut = tt;
    return true;
}

inline V3 invDir(V3 d) {
    auto inv = [](float c) { return 1.f / (std::fabs(c) < 1e-8f ? std::copysign(1e-8f, c) : c); };
    return {inv(d.x), inv(d.y), inv(d.z)};
}

// nearest hit closer than tBest (in/out); returns the triangle index or -1
int closest(const Scene& s, V3 o, V3 d, float& tBest) {
    const V3 inv = invDir(d);
    int stack[64];
    int sp = 0;
    stack[sp++] = 0;
    int best = -1;
    while (sp > 0) {
        const Node& n = s.nodes[stack[--sp]];
        if (!boxHit(n, o, inv, tBest)) continue;
        if (n.count > 0) {
            for (int k = n.a; k < n.a + n.count; k++) {
                float tt;
                if (triHit(s.tris[k], o, d, tBest, tt)) { tBest = tt; best = k; }
            }
        } else if (sp < 62) {
            stack[sp++] = n.b;
            stack[sp++] = n.a;
        }
    }
    return best;
}

// any hit closer than tmax (a shadow ray)
bool anyHit(const Scene& s, V3 o, V3 d, float tmax) {
    const V3 inv = invDir(d);
    int stack[64];
    int sp = 0;
    stack[sp++] = 0;
    while (sp > 0) {
        const Node& n = s.nodes[stack[--sp]];
        if (!boxHit(n, o, inv, tmax)) continue;
        if (n.count > 0) {
            for (int k = n.a; k < n.a + n.count; k++) {
                float tt;
                if (triHit(s.tris[k], o, d, tmax, tt)) return true;
            }
        } else if (sp < 62) {
            stack[sp++] = n.b;
            stack[sp++] = n.a;
        }
    }
    return false;
}

inline V3 cosineDir(V3 n, float u1, float u2) {
    const float r = std::sqrt(u1), phi = 6.2831853f * u2;
    const float x = r * std::cos(phi), y = r * std::sin(phi), z = std::sqrt(std::max(0.f, 1.f - u1));
    const V3 a = std::fabs(n.x) > 0.9f ? V3{0, 1, 0} : V3{1, 0, 0};
    const V3 t = norm(cross(a, n));
    const V3 b = cross(n, t);
    return norm(t * x + b * y + n * z);
}

// one path: a ray, then per bounce one shadow ray to a random point of the light and one ray for the next bounce
V3 trace(const Scene& s, V3 o, V3 d, Rng& rng, uint64_t& rays) {
    V3 L{0, 0, 0}, thr{1, 1, 1};
    for (int depth = 0; depth <= kMaxBounces; depth++) {
        float t = 1e30f;
        rays++;
        const int ti = closest(s, o, d, t);
        if (ti < 0) break;
        const Tri& tri = s.tris[ti];
        const Mat& m = s.mats[tri.mat];
        if (m.emit.x > 0.f) {
            if (depth == 0) L = L + thr * m.emit;   // lower bounces see the light through the shadow rays instead
            break;
        }
        V3 n = tri.n;
        if (dot(n, d) > 0.f) n = n * -1.f;
        const V3 po = o + d * t + n * 1e-3f;
        const V3 lp = {kLightLo + rng.next() * kLightSize, kLightY, kLightLo + rng.next() * kLightSize};
        const V3 toL = lp - po;
        const float d2 = dot(toL, toL);
        const float dist = std::sqrt(d2);
        const V3 wl = toL * (1.f / dist);
        const float cosS = dot(n, wl), cosL = wl.y;
        if (cosS > 0.f && cosL > 0.f) {
            rays++;
            if (!anyHit(s, po, wl, dist - 2e-3f)) {
                const float g = cosS * cosL * kLightArea / d2;
                const float k = kLightLe * g / kPi;
                L = L + thr * m.albedo * V3{k, k, k};
            }
        }
        thr = thr * m.albedo;
        d = cosineDir(n, rng.next(), rng.next());
        o = po;
    }
    return L;
}

std::atomic<bool> gStop{false};
std::atomic<bool> gBusy{false};
std::atomic<long long> gElapsedMs{0};

}  // namespace

void cancel() { gStop.store(true); }
long long elapsedMs() { return gElapsedMs.load(); }

int run(int seconds, int threads, double* out, int outLen) {
    if (!out || outLen < kOutLen) return -1;
    if (seconds < 1) seconds = 1;
    if (seconds > kMaxSeconds) seconds = kMaxSeconds;
    if (threads < 1) threads = 1;
    if (threads > 16) threads = 16;
    bool expected = false;
    if (!gBusy.compare_exchange_strong(expected, true)) return -2;
    gStop.store(false);
    gElapsedMs.store(0);
    for (int i = 0; i < outLen; i++) out[i] = 0.0;

    using Clock = std::chrono::steady_clock;
    const auto b0 = Clock::now();
    Scene scene;
    buildScene(scene);
    const double buildMs = std::chrono::duration<double, std::milli>(Clock::now() - b0).count();

    std::atomic<int64_t> rowCounter{0};
    std::atomic<int64_t> rowsDone{0};
    std::atomic<uint64_t> raysTotal{0};
    std::atomic<bool> done{false};
    std::vector<double> sums(static_cast<size_t>(threads), 0.0);
    std::vector<uint64_t> nans(static_cast<size_t>(threads), 0);
    const Scene& sc = scene;

    auto worker = [&](int ti) {
        double sum = 0.0;
        uint64_t bad = 0;
        const float tanHalf = 0.3839f;   // 42 degrees across, the camera looks into the open front of the box
        const float aspect = static_cast<float>(W) / static_cast<float>(H);
        const V3 eye = {0.f, 1.f, 3.4f};
        while (!done.load(std::memory_order_relaxed)) {
            const int64_t r = rowCounter.fetch_add(1, std::memory_order_relaxed);
            const int y = static_cast<int>(r % H);
            const uint32_t frame = static_cast<uint32_t>(r / H);
            uint64_t rays = 0;
            double rowSum = 0.0;
            for (int x = 0; x < W; x++) {
                Rng rng{seedFor(static_cast<uint32_t>(y * W + x), frame)};
                const float u = ((x + rng.next()) / W * 2.f - 1.f) * aspect * tanHalf;
                const float v = (1.f - (y + rng.next()) / H * 2.f) * tanHalf;
                const V3 c = trace(sc, eye, norm(V3{u, v, -1.f}), rng, rays);
                if (!(c.x == c.x && c.y == c.y && c.z == c.z)) { bad++; continue; }
                rowSum += static_cast<double>(c.x) + c.y + c.z;
            }
            sum += rowSum;
            raysTotal.fetch_add(rays, std::memory_order_relaxed);
            rowsDone.fetch_add(1, std::memory_order_relaxed);
        }
        sums[static_cast<size_t>(ti)] = sum;
        nans[static_cast<size_t>(ti)] = bad;
    };

    std::vector<std::thread> pool;
    pool.reserve(static_cast<size_t>(threads));
    const auto t0 = Clock::now();
    for (int i = 0; i < threads; i++) pool.emplace_back(worker, i);

    // the main thread only watches the clock: it writes one sample a second and ends the run
    int samples = 0;
    double lastT = 0.0;
    uint64_t lastRays = 0;
    int64_t lastRows = 0;
    bool cancelled = false;
    for (;;) {
        std::this_thread::sleep_for(std::chrono::milliseconds(20));
        const double now = std::chrono::duration<double>(Clock::now() - t0).count();
        gElapsedMs.store(static_cast<long long>(now * 1000.0));
        if (gStop.load()) { cancelled = true; break; }
        if (now >= seconds) break;
        if (samples < kMaxSeconds && now - lastT >= 1.0) {
            const uint64_t rays = raysTotal.load(std::memory_order_relaxed);
            const int64_t rows = rowsDone.load(std::memory_order_relaxed);
            const double dt = now - lastT;
            out[kOutHead + 2 * samples] = static_cast<double>(rays - lastRays) / 1e6 / dt;
            out[kOutHead + 2 * samples + 1] = static_cast<double>(rows - lastRows) / H / dt;
            samples++;
            lastT = now;
            lastRays = rays;
            lastRows = rows;
        }
    }
    done.store(true);
    for (auto& th : pool) th.join();
    const double elapsed = std::chrono::duration<double>(Clock::now() - t0).count();

    double sum = 0.0;
    uint64_t bad = 0;
    for (int i = 0; i < threads; i++) { sum += sums[static_cast<size_t>(i)]; bad += nans[static_cast<size_t>(i)]; }
    const int64_t rows = rowsDone.load();
    out[0] = static_cast<double>(raysTotal.load());
    out[1] = elapsed;
    out[2] = static_cast<double>(rows) / H;
    out[3] = rows > 0 ? sum / (static_cast<double>(rows) * W * 3.0) : 0.0;
    out[4] = static_cast<double>(scene.tris.size());
    out[5] = static_cast<double>(scene.nodes.size());
    out[6] = threads;
    out[7] = buildMs;
    out[8] = samples;
    out[9] = static_cast<double>(bad);
    gElapsedMs.store(0);
    gBusy.store(false);
    return cancelled ? 1 : 0;
}

}  // namespace kbpt
