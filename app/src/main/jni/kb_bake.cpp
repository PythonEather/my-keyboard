// kb_bake: see kb_bake.h. Plain C++17, no exceptions, no RTTI.
#include "kb_bake.h"

#include <pthread.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <thread>
#include <vector>

#if defined(__linux__)
#include <sys/resource.h>
#include <sys/syscall.h>
#include <unistd.h>
#endif

namespace kbb {
namespace {

struct V3 { float x, y, z; };
inline V3 operator+(V3 a, V3 b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
inline V3 operator-(V3 a, V3 b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
inline V3 operator*(V3 a, float s) { return {a.x * s, a.y * s, a.z * s}; }
inline V3 operator*(V3 a, V3 b) { return {a.x * b.x, a.y * b.y, a.z * b.z}; }
inline float dot(V3 a, V3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
inline V3 cross(V3 a, V3 b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
inline V3 norm(V3 a) { return a * (1.f / std::sqrt(dot(a, a))); }
inline float comp(const V3& v, int axis) { return axis == 0 ? v.x : (axis == 1 ? v.y : v.z); }
inline bool fin(float x) { return std::isfinite(x) && std::fabs(x) <= Limits::kMaxCoord; }
inline float clamp01(float x) { return x < 0.f ? 0.f : (x > 1.f ? 1.f : x); }

struct Tri { V3 v0, e1, e2, n; int mat; };
// leaf: count > 0, a = first triangle; inner: count == 0, a and b = the two children
struct Node { float lo[3]; float hi[3]; int a; int b; int count; };

constexpr int kTile = 16;

struct Surface {
    V3 o, u, v, n, albedo;
    int w, h;
    std::vector<uint8_t> rgb;
};

struct Light {
    int type;
    V3 vec;
    V3 color;
    float range;
};

struct Scene {
    std::vector<Tri> tris;
    std::vector<Node> nodes;
};

}  // namespace

struct Bake {
    Config cfg;
    std::mutex mu;                       // guards adding, start and err
    std::atomic<int> state{kEmpty};
    std::atomic<int> tilesDone{0};
    std::atomic<int> tilesTotal{0};
    std::atomic<int> ms{-1};
    std::atomic<bool> stop{false};
    std::atomic<unsigned long long> rays{0};
    std::vector<Tri> src;
    std::vector<V3> albedos;
    std::vector<Surface> surfaces;
    std::vector<Light> lights;
    long long texels = 0;
    std::string err;
    int usedThreads = 0;
    int triCount = 0;
    int nodeCount = 0;
};

namespace {

bool addTri(std::vector<Tri>& t, V3 a, V3 b, V3 c, int mat) {
    Tri r;
    r.v0 = a; r.e1 = b - a; r.e2 = c - a;
    const V3 n = cross(r.e1, r.e2);
    const float len2 = dot(n, n);
    if (!(len2 > 1e-18f)) return false;   // a triangle with no area (or not a number) is left out
    r.n = n * (1.f / std::sqrt(len2));
    r.mat = mat;
    t.push_back(r);
    return true;
}

// ---- the BVH, the same shape as kb_pt.cpp: leaves of up to 4 triangles, median split on the widest axis of the centres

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

void buildScene(Scene& s, const std::vector<Tri>& src) {
    std::vector<V3> cen(src.size());
    for (size_t i = 0; i < src.size(); i++) cen[i] = src[i].v0 + (src[i].e1 + src[i].e2) * (1.f / 3.f);
    std::vector<int> idx(src.size());
    for (size_t i = 0; i < idx.size(); i++) idx[i] = static_cast<int>(i);
    s.nodes.clear();
    s.nodes.reserve(src.size());
    buildNode(s, idx, cen, src, 0, static_cast<int>(src.size()));
    s.tris.resize(src.size());
    for (size_t i = 0; i < idx.size(); i++) s.tris[i] = src[idx[i]];
}

// ---- rays

struct Rng {
    uint32_t s;
    inline float next() {
        s ^= s << 13; s ^= s >> 17; s ^= s << 5;
        return static_cast<float>(s >> 8) * (1.f / 16777216.f);
    }
};

inline uint32_t seedFor(uint32_t a, uint32_t b) {
    uint32_t h = a * 747796405u + b * 2891336453u + 1u;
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

// ---- light

// The light of the lights at a point with a normal: colour x cos x fall-off for each light that is not in shadow (what the 3D scene adds for
// a lit surface before it multiplies by the colour of the surface).
V3 directAt(const Scene& sc, const std::vector<Light>& lights, V3 p, V3 n, uint64_t& rays) {
    V3 e{0, 0, 0};
    const V3 po = p + n * 1e-3f;
    for (const Light& l : lights) {
        if (l.type == 0) {
            const V3 wl = l.vec * -1.f;
            const float c = dot(n, wl);
            if (c <= 1e-4f) continue;
            rays++;
            if (anyHit(sc, po, wl, 1e30f)) continue;
            e = e + l.color * c;
        } else {
            const V3 to = l.vec - po;
            const float d2 = dot(to, to);
            float att;
            if (l.range > 0.f) {
                const float r2 = l.range * l.range;
                if (d2 >= r2) continue;
                const float a = 1.f - d2 / r2;
                att = a * a;
            } else {
                att = 1.f / (1.f + d2);
            }
            const float dist = std::sqrt(d2);
            if (dist < 1e-4f) continue;
            const V3 wl = to * (1.f / dist);
            const float c = dot(n, wl);
            if (c <= 1e-4f) continue;
            rays++;
            if (anyHit(sc, po, wl, dist - 2e-3f)) continue;
            e = e + l.color * (c * att);
        }
    }
    return e;
}

// One path for the bounced light of a texel: a ray in a random direction (cosine weighted), at what it hits the light of the lights
// times that surface's colour, then on from there; a ray that leaves the scene adds the sky.
V3 onePath(const Scene& sc, const std::vector<Light>& lights, const std::vector<V3>& albedos, const Config& cfg, V3 p, V3 n, Rng& rng, uint64_t& rays) {
    V3 acc{0, 0, 0}, thr{1, 1, 1};
    V3 o = p + n * 1e-3f;
    V3 d = cosineDir(n, rng.next(), rng.next());
    const V3 skyT{cfg.skyTop[0], cfg.skyTop[1], cfg.skyTop[2]};
    const V3 skyB{cfg.skyBottom[0], cfg.skyBottom[1], cfg.skyBottom[2]};
    for (int depth = 0; depth < cfg.bounces; depth++) {
        float t = 1e30f;
        rays++;
        const int ti = closest(sc, o, d, t);
        if (ti < 0) {
            const float k = d.y * 0.5f + 0.5f;
            acc = acc + thr * (skyB * (1.f - k) + skyT * k);
            break;
        }
        const Tri& tri = sc.tris[ti];
        const V3 a = albedos[tri.mat];
        V3 nh = tri.n;
        if (dot(nh, d) > 0.f) nh = nh * -1.f;
        const V3 ph = o + d * t;
        acc = acc + (thr * a) * directAt(sc, lights, ph, nh, rays);
        thr = thr * a;
        if (depth + 1 >= cfg.bounces) break;
        o = ph + nh * 1e-3f;
        d = cosineDir(nh, rng.next(), rng.next());
    }
    return acc;
}

// ---- the bake

struct Tile { int s; int x0; int y0; };

struct Ctx {
    Bake* b = nullptr;
    const Scene* sc = nullptr;
    std::vector<Tile> tiles;
    std::atomic<int> next{0};
    std::vector<std::vector<V3>> direct;
    std::vector<std::vector<V3>> indirect;
};

void bakeTile(Ctx& c, const Tile& t, uint64_t& rays) {
    Bake& b = *c.b;
    const Surface& S = b.surfaces[static_cast<size_t>(t.s)];
    std::vector<V3>& dir = c.direct[static_cast<size_t>(t.s)];
    std::vector<V3>& ind = c.indirect[static_cast<size_t>(t.s)];
    const int samples = b.cfg.bounces > 0 ? b.cfg.samples : 0;
    const float inv = samples > 0 ? 1.f / static_cast<float>(samples) : 0.f;
    const int xe = std::min(t.x0 + kTile, S.w);
    const int ye = std::min(t.y0 + kTile, S.h);
    for (int y = t.y0; y < ye; y++) {
        for (int x = t.x0; x < xe; x++) {
            const size_t at = static_cast<size_t>(y) * static_cast<size_t>(S.w) + static_cast<size_t>(x);
            const float u = (static_cast<float>(x) + 0.5f) / static_cast<float>(S.w);
            const float v = (static_cast<float>(y) + 0.5f) / static_cast<float>(S.h);
            const V3 p = S.o + S.u * u + S.v * v;
            dir[at] = directAt(*c.sc, b.lights, p, S.n, rays);
            V3 sum{0, 0, 0};
            if (samples > 0) {
                Rng rng{seedFor(static_cast<uint32_t>(at), static_cast<uint32_t>(t.s) + 1u)};
                for (int k = 0; k < samples; k++) sum = sum + onePath(*c.sc, b.lights, b.albedos, b.cfg, p, S.n, rng, rays);
            }
            ind[at] = sum * inv;
        }
    }
}

void workLoop(Ctx& c) {
    uint64_t rays = 0;
    for (;;) {
        if (c.b->stop.load()) break;
        const int k = c.next.fetch_add(1);
        if (k >= static_cast<int>(c.tiles.size())) break;
        bakeTile(c, c.tiles[static_cast<size_t>(k)], rays);
        c.b->tilesDone.fetch_add(1);
    }
    c.b->rays.fetch_add(rays);
}

// the phone keeps typing and drawing while a bake runs: a background thread gets less of the processor than the keyboard
void lowerPriority() {
#if defined(__linux__)
    setpriority(PRIO_PROCESS, static_cast<id_t>(syscall(SYS_gettid)), 10);
#endif
}

void* workerMain(void* p) {
    lowerPriority();
    workLoop(*static_cast<Ctx*>(p));
    return nullptr;
}

void blur(std::vector<V3>& img, int w, int h) {
    std::vector<V3> out(img.size());
    for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) {
            V3 s{0, 0, 0};
            int n = 0;
            for (int dy = -1; dy <= 1; dy++) {
                const int yy = y + dy;
                if (yy < 0 || yy >= h) continue;
                for (int dx = -1; dx <= 1; dx++) {
                    const int xx = x + dx;
                    if (xx < 0 || xx >= w) continue;
                    s = s + img[static_cast<size_t>(yy) * static_cast<size_t>(w) + static_cast<size_t>(xx)];
                    n++;
                }
            }
            out[static_cast<size_t>(y) * static_cast<size_t>(w) + static_cast<size_t>(x)] = s * (1.f / static_cast<float>(n));
        }
    }
    img.swap(out);
}

void compose(Bake& b, Ctx& c) {
    const V3 amb{b.cfg.ambient[0], b.cfg.ambient[1], b.cfg.ambient[2]};
    for (size_t s = 0; s < b.surfaces.size(); s++) {
        Surface& S = b.surfaces[s];
        std::vector<V3>& ind = c.indirect[s];
        for (int i = 0; i < b.cfg.smooth; i++) blur(ind, S.w, S.h);
        S.rgb.assign(static_cast<size_t>(S.w) * static_cast<size_t>(S.h) * 3u, 0);
        for (size_t i = 0; i < ind.size(); i++) {
            const V3 e = (c.direct[s][i] + ind[i] + amb) * S.albedo * b.cfg.exposure;
            S.rgb[i * 3] = static_cast<uint8_t>(clamp01(e.x) * 255.f + 0.5f);
            S.rgb[i * 3 + 1] = static_cast<uint8_t>(clamp01(e.y) * 255.f + 0.5f);
            S.rgb[i * 3 + 2] = static_cast<uint8_t>(clamp01(e.z) * 255.f + 0.5f);
        }
    }
}

void execute(Bake& b) {
    const auto t0 = std::chrono::steady_clock::now();
    if (b.src.empty()) {
        {
            std::lock_guard<std::mutex> lk(b.mu);
            b.err = "nothing to trace";
        }
        b.state.store(kFailed);
        return;
    }
    Scene sc;
    buildScene(sc, b.src);
    b.triCount = static_cast<int>(sc.tris.size());
    b.nodeCount = static_cast<int>(sc.nodes.size());

    Ctx c;
    c.b = &b;
    c.sc = &sc;
    c.direct.resize(b.surfaces.size());
    c.indirect.resize(b.surfaces.size());
    for (size_t s = 0; s < b.surfaces.size(); s++) {
        const Surface& S = b.surfaces[s];
        const size_t n = static_cast<size_t>(S.w) * static_cast<size_t>(S.h);
        c.direct[s].assign(n, V3{0, 0, 0});
        c.indirect[s].assign(n, V3{0, 0, 0});
        for (int y = 0; y < S.h; y += kTile)
            for (int x = 0; x < S.w; x += kTile) c.tiles.push_back(Tile{static_cast<int>(s), x, y});
    }
    b.tilesTotal.store(static_cast<int>(c.tiles.size()));
    b.tilesDone.store(0);

    int nt = b.cfg.threads;
    if (nt <= 0) {
        const unsigned hc = std::thread::hardware_concurrency();
        nt = static_cast<int>(hc) - 1;
    }
    nt = std::max(1, std::min(nt, Limits::kMaxThreads));
    nt = std::min(nt, static_cast<int>(c.tiles.size()));

    pthread_t th[Limits::kMaxThreads];
    int made = 0;
    for (int i = 1; i < nt; i++) {
        if (pthread_create(&th[made], nullptr, workerMain, &c) == 0) made++;
    }
    workLoop(c);   // this thread works too, so a phone that cannot make threads still finishes
    for (int i = 0; i < made; i++) pthread_join(th[i], nullptr);
    b.usedThreads = made + 1;

    if (b.stop.load()) {
        b.ms.store(static_cast<int>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count()));
        b.state.store(kCancelled);
        return;
    }
    compose(b, c);
    b.ms.store(static_cast<int>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count()));
    b.state.store(kReady);
}

struct Job { Ref ref; };

void* runJob(void* p) {
    Job* j = static_cast<Job*>(p);
    lowerPriority();
    execute(*j->ref);
    delete j;
    return nullptr;
}

bool okColor(const float* c, float hi) {
    for (int i = 0; i < 3; i++) if (!(c[i] >= 0.f && c[i] <= hi)) return false;
    return true;
}

}  // namespace

Ref* create(const Config& in) {
    auto* r = new Ref(std::make_shared<Bake>());
    Config& c = (*r)->cfg;
    c = in;
    c.samples = std::max(1, std::min(c.samples, Limits::kMaxSamples));
    c.bounces = std::max(0, std::min(c.bounces, Limits::kMaxBounces));
    c.threads = std::max(0, std::min(c.threads, Limits::kMaxThreads));
    c.smooth = std::max(0, std::min(c.smooth, 4));
    for (int i = 0; i < 3; i++) {
        if (!(c.skyTop[i] >= 0.f && c.skyTop[i] <= 100.f)) c.skyTop[i] = 0.f;
        if (!(c.skyBottom[i] >= 0.f && c.skyBottom[i] <= 100.f)) c.skyBottom[i] = 0.f;
        if (!(c.ambient[i] >= 0.f && c.ambient[i] <= 100.f)) c.ambient[i] = 0.f;
    }
    if (!(c.exposure >= 0.f && c.exposure <= 16.f)) c.exposure = 1.f;
    return r;
}

void destroy(Ref* r) {
    if (!r) return;
    if (*r) (*r)->stop.store(true);
    delete r;
}

int addSurface(Bake& b, const float* o, const float* u, const float* v, const float* albedo, int w, int h) {
    if (!o || !u || !v || !albedo) return -1;
    for (int i = 0; i < 3; i++) if (!fin(o[i]) || !fin(u[i]) || !fin(v[i])) return -1;
    if (!okColor(albedo, 1.f)) return -1;
    if (w < 1 || h < 1 || w > Limits::kMaxSide || h > Limits::kMaxSide) return -1;
    const V3 O{o[0], o[1], o[2]}, U{u[0], u[1], u[2]}, W{v[0], v[1], v[2]};
    const V3 nn = cross(U, W);
    const float len2 = dot(nn, nn);
    if (!(len2 > 1e-12f)) return -1;
    std::lock_guard<std::mutex> lk(b.mu);
    if (b.state.load() == kRunning) return -2;
    if (static_cast<int>(b.surfaces.size()) >= Limits::kMaxSurfaces) return -3;
    if (b.texels + static_cast<long long>(w) * h > Limits::kMaxTexels) return -3;
    if (static_cast<long long>(b.src.size()) + 2 > Limits::kMaxTris) return -3;
    Surface s;
    s.o = O; s.u = U; s.v = W;
    s.n = nn * (1.f / std::sqrt(len2));
    s.albedo = V3{albedo[0], albedo[1], albedo[2]};
    s.w = w; s.h = h;
    const int mat = static_cast<int>(b.albedos.size());
    b.albedos.push_back(s.albedo);
    // two triangles, both facing u x v
    addTri(b.src, O, O + U, O + U + W, mat);
    addTri(b.src, O, O + U + W, O + W, mat);
    b.surfaces.push_back(std::move(s));
    b.texels += static_cast<long long>(w) * h;
    return static_cast<int>(b.surfaces.size()) - 1;
}

int addBoxes(Bake& b, const float* d, int count, const float* albedo) {
    if (!d || !albedo || count < 1 || count > Limits::kMaxBoxes) return -1;
    if (!okColor(albedo, 1.f)) return -1;
    for (int i = 0; i < count * 9; i++) if (!fin(d[i])) return -1;
    for (int i = 0; i < count; i++) {
        for (int k = 3; k < 6; k++) {
            const float s = d[i * 9 + k];
            if (s < 0.001f || s > 10000.f) return -1;
        }
    }
    std::lock_guard<std::mutex> lk(b.mu);
    if (b.state.load() == kRunning) return -2;
    if (static_cast<long long>(b.src.size()) + static_cast<long long>(count) * 12 > Limits::kMaxTris) return -3;

    // the faces seen from outside, counter-clockwise; corner signs: -1 or +1 for x, y, z (the same table as kb_nav.cpp)
    static const int kFaces[6][4][3] = {
        {{-1, 1, -1}, {-1, 1, 1}, {1, 1, 1}, {1, 1, -1}},      // top
        {{-1, -1, -1}, {1, -1, -1}, {1, -1, 1}, {-1, -1, 1}},  // bottom
        {{1, -1, -1}, {1, 1, -1}, {1, 1, 1}, {1, -1, 1}},      // +x
        {{-1, -1, -1}, {-1, -1, 1}, {-1, 1, 1}, {-1, 1, -1}},  // -x
        {{-1, -1, 1}, {1, -1, 1}, {1, 1, 1}, {-1, 1, 1}},      // +z
        {{-1, -1, -1}, {-1, 1, -1}, {1, 1, -1}, {1, -1, -1}},  // -z
    };
    const int mat = static_cast<int>(b.albedos.size());
    b.albedos.push_back(V3{albedo[0], albedo[1], albedo[2]});
    const float k = 0.017453292519943295f;
    for (int i = 0; i < count; i++) {
        const float* p = d + i * 9;
        const float cx = std::cos(p[6] * k), sx = std::sin(p[6] * k);
        const float cy = std::cos(p[7] * k), sy = std::sin(p[7] * k);
        const float cz = std::cos(p[8] * k), sz = std::sin(p[8] * k);
        // R = Ry * Rx * Rz (the order of the 3D scene), each a right-handed turn
        const float rx[3][3] = {{1, 0, 0}, {0, cx, -sx}, {0, sx, cx}};
        const float ry[3][3] = {{cy, 0, sy}, {0, 1, 0}, {-sy, 0, cy}};
        const float rz[3][3] = {{cz, -sz, 0}, {sz, cz, 0}, {0, 0, 1}};
        float t[3][3], r[3][3];
        for (int a = 0; a < 3; a++)
            for (int c = 0; c < 3; c++) t[a][c] = rx[a][0] * rz[0][c] + rx[a][1] * rz[1][c] + rx[a][2] * rz[2][c];
        for (int a = 0; a < 3; a++)
            for (int c = 0; c < 3; c++) r[a][c] = ry[a][0] * t[0][c] + ry[a][1] * t[1][c] + ry[a][2] * t[2][c];
        for (int f = 0; f < 6; f++) {
            V3 q[4];
            for (int c = 0; c < 4; c++) {
                const float lx = static_cast<float>(kFaces[f][c][0]) * p[3];
                const float ly = static_cast<float>(kFaces[f][c][1]) * p[4];
                const float lz = static_cast<float>(kFaces[f][c][2]) * p[5];
                q[c] = V3{p[0] + r[0][0] * lx + r[0][1] * ly + r[0][2] * lz,
                          p[1] + r[1][0] * lx + r[1][1] * ly + r[1][2] * lz,
                          p[2] + r[2][0] * lx + r[2][1] * ly + r[2][2] * lz};
            }
            addTri(b.src, q[0], q[1], q[2], mat);
            addTri(b.src, q[0], q[2], q[3], mat);
        }
    }
    return 0;
}

int addMeshD(Bake& b, const double* verts, int nVerts, const double* idx, int nIdx, const float* albedo) {
    if (!verts || !idx || !albedo || nVerts < 3 || nIdx < 3 || nIdx % 3 != 0) return -1;
    if (!okColor(albedo, 1.f)) return -1;
    for (int i = 0; i < nVerts * 3; i++) {
        const double x = verts[i];
        if (!std::isfinite(x) || std::fabs(x) > static_cast<double>(Limits::kMaxCoord)) return -1;
    }
    for (int i = 0; i < nIdx; i++) {
        const double x = idx[i];
        if (!std::isfinite(x) || x < 0.0 || x >= static_cast<double>(nVerts) || x != std::floor(x)) return -1;
    }
    std::lock_guard<std::mutex> lk(b.mu);
    if (b.state.load() == kRunning) return -2;
    if (static_cast<long long>(b.src.size()) + nIdx / 3 > Limits::kMaxTris) return -3;
    const int mat = static_cast<int>(b.albedos.size());
    b.albedos.push_back(V3{albedo[0], albedo[1], albedo[2]});
    for (int i = 0; i < nIdx; i += 3) {
        V3 q[3];
        for (int c = 0; c < 3; c++) {
            const int vi = static_cast<int>(idx[i + c]);
            q[c] = V3{static_cast<float>(verts[vi * 3]), static_cast<float>(verts[vi * 3 + 1]), static_cast<float>(verts[vi * 3 + 2])};
        }
        addTri(b.src, q[0], q[1], q[2], mat);
    }
    return 0;
}

int addLight(Bake& b, int type, const float* vec, const float* color, float range) {
    if (!vec || !color || (type != 0 && type != 1)) return -1;
    for (int i = 0; i < 3; i++) if (!fin(vec[i])) return -1;
    if (!okColor(color, 100.f)) return -1;
    if (!(range >= 0.f && range <= Limits::kMaxCoord)) return -1;
    Light l;
    l.type = type;
    l.vec = V3{vec[0], vec[1], vec[2]};
    l.color = V3{color[0], color[1], color[2]};
    l.range = range;
    if (type == 0) {
        const float len2 = dot(l.vec, l.vec);
        if (!(len2 > 1e-12f)) return -1;
        l.vec = l.vec * (1.f / std::sqrt(len2));
    }
    std::lock_guard<std::mutex> lk(b.mu);
    if (b.state.load() == kRunning) return -2;
    if (static_cast<int>(b.lights.size()) >= Limits::kMaxLights) return -3;
    b.lights.push_back(l);
    return 0;
}

bool clear(Bake& b) {
    std::lock_guard<std::mutex> lk(b.mu);
    if (b.state.load() == kRunning) return false;
    b.src.clear();
    b.albedos.clear();
    b.surfaces.clear();
    b.lights.clear();
    b.texels = 0;
    b.err.clear();
    b.state.store(kEmpty);
    return true;
}

int start(Ref& r, bool wait) {
    if (!r) return -1;
    Bake& b = *r;
    {
        std::lock_guard<std::mutex> lk(b.mu);
        if (b.state.load() == kRunning) return -2;
        if (b.surfaces.empty()) return -1;
        for (Surface& s : b.surfaces) s.rgb.clear();
        b.err.clear();
        b.stop.store(false);
        b.rays.store(0);
        b.tilesDone.store(0);
        b.tilesTotal.store(0);
        b.state.store(kRunning);
    }
    if (wait) {
        execute(b);
        return 0;
    }
    Job* j = new Job{r};
    pthread_t th;
    pthread_attr_t at;
    pthread_attr_init(&at);
    pthread_attr_setdetachstate(&at, PTHREAD_CREATE_DETACHED);
    const int rc = pthread_create(&th, &at, runJob, j);
    pthread_attr_destroy(&at);
    if (rc != 0) {
        delete j;
        b.state.store(kEmpty);
        return -3;
    }
    return 0;
}

void cancel(Bake& b) {
    if (b.state.load() == kRunning) b.stop.store(true);
}

void status(Bake& b, int* state, int* tilesDone, int* tilesTotal, int* ms) {
    *state = b.state.load();
    *tilesDone = b.tilesDone.load();
    *tilesTotal = b.tilesTotal.load();
    *ms = b.ms.load();
}

std::string error(Bake& b) {
    std::lock_guard<std::mutex> lk(b.mu);
    return b.err;
}

bool surfaceSize(Bake& b, int i, int* w, int* h) {
    if (b.state.load() != kReady || i < 0 || i >= static_cast<int>(b.surfaces.size())) return false;
    *w = b.surfaces[static_cast<size_t>(i)].w;
    *h = b.surfaces[static_cast<size_t>(i)].h;
    return true;
}

bool copyPixels(Bake& b, int i, uint8_t* out, int outLen) {
    if (b.state.load() != kReady || i < 0 || i >= static_cast<int>(b.surfaces.size()) || !out) return false;
    const Surface& s = b.surfaces[static_cast<size_t>(i)];
    if (s.rgb.empty() || outLen < static_cast<int>(s.rgb.size())) return false;
    std::memcpy(out, s.rgb.data(), s.rgb.size());
    return true;
}

void stats(Bake& b, double* out) {
    out[0] = static_cast<double>(b.rays.load());
    out[1] = static_cast<double>(b.triCount);
    out[2] = static_cast<double>(b.nodeCount);
    out[3] = static_cast<double>(b.usedThreads);
    out[4] = static_cast<double>(b.ms.load());
    out[5] = static_cast<double>(b.surfaces.size());
}

}  // namespace kbb
