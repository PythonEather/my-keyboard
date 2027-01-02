// kb_nav: see kb_nav.h. Recast turns triangles into a tiled navmesh (one tile at a time, so peak memory stays small and a bake can be
// stopped between tiles); Detour searches it. Only Recast/ and Detour/ of recastnavigation are used (jni/recast, zlib license).
#include "kb_nav.h"

#include <pthread.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cfloat>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <vector>

#include "DetourCommon.h"
#include "DetourNavMesh.h"
#include "DetourNavMeshBuilder.h"
#include "DetourNavMeshQuery.h"
#include "Recast.h"

namespace kbn {

namespace {

bool fin(float v) { return std::isfinite(v) && std::fabs(v) <= Limits::kMaxCoord; }
bool fin3(const float* p) { return p && fin(p[0]) && fin(p[1]) && fin(p[2]); }

// Detour wants a plain function for random numbers. A tiny xorshift per thread, a number in [0, 1).
float frand() {
    thread_local uint32_t s = 2463534242u;
    s ^= s << 13;
    s ^= s >> 17;
    s ^= s << 5;
    return static_cast<float>(s & 0xFFFFFF) / 16777216.0f;
}

template <class T>
T clampTo(T v, T lo, T hi) { return v < lo ? lo : (v > hi ? hi : v); }

float clampF(float v, float lo, float hi, float fallback) { return std::isfinite(v) ? clampTo(v, lo, hi) : fallback; }

constexpr int kMaxPolys = 1024;   // polygons of one path corridor

}  // namespace

struct Nav {
    Config cfg;
    std::mutex mu;  // guards the geometry, the navmesh, the query object and err
    std::vector<float> verts;  // x y z
    std::vector<int> tris;     // three per triangle
    std::vector<float> blockers;  // 10 per solid box (addBlockers)
    std::vector<float> areas;     // addAreas records
    std::vector<float> links;     // 9 per link (addLinks)
    float costs[8] = {1.f, 1.f, 1.f, 1.f, 1.f, 1.f, 1.f, 1.f};
    dtNavMesh* mesh = nullptr;
    dtNavMeshQuery* query = nullptr;
    std::string err;
    std::atomic<int> state{kEmpty};
    std::atomic<int> tilesDone{0};
    std::atomic<int> tilesTotal{0};
    std::atomic<int> bakeMs{-1};
    std::atomic<bool> cancel{false};
    int meshTiles = 0;
    int meshPolys = 0;
    long meshBytes = 0;

    ~Nav() {
        if (query) dtFreeNavMeshQuery(query);
        if (mesh) dtFreeNavMesh(mesh);
    }
};

Ref* create(const Config& in) {
    Config c = in;
    c.cell = clampF(c.cell, 0.05f, 50.f, 0.5f);
    c.height = clampF(c.height, 0.3f, 100.f, 1.8f);
    c.cellHeight = clampF(c.cellHeight, 0.05f, 50.f, 0.25f);
    c.cellHeight = std::max(0.02f, std::min(c.cellHeight, c.height / 3.f));
    c.radius = clampF(c.radius, 0.f, 50.f, 0.4f);
    c.climb = clampF(c.climb, 0.f, c.height, 0.5f);
    c.slope = clampF(c.slope, 1.f, 89.f, 50.f);
    c.tileSize = clampTo(c.tileSize, 16, 256);
    c.maxNodes = clampTo(c.maxNodes, 256, 65535);
    c.minRegion = clampTo(c.minRegion, 0, 1000);
    c.mergeRegion = clampTo(c.mergeRegion, 0, 1000);
    c.edgeLen = clampF(c.edgeLen, 0.f, 1000.f, 12.f);
    c.edgeError = clampF(c.edgeError, 0.1f, 10.f, 1.3f);
    Nav* n = new Nav();
    n->cfg = c;
    return new Ref(n);
}

void destroy(Ref* r) {
    if (!r) return;
    if (*r) (*r)->cancel = true;  // a running bake stops at the next tile and frees the Nav itself (it holds its own reference)
    delete r;
}

// ---------------------------------------------------------------- geometry

int addMeshD(Nav& n, const double* v, int nVerts, const double* idx, int nIdx) {
    if (!v || !idx || nVerts < 3 || nIdx < 3 || nIdx % 3 != 0) return -1;
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return -2;
    const long long haveV = static_cast<long long>(n.verts.size() / 3);
    const long long haveT = static_cast<long long>(n.tris.size() / 3);
    if (haveV + nVerts > Limits::kMaxVerts || haveT + nIdx / 3 > Limits::kMaxTris) return -3;
    for (int i = 0; i < nVerts * 3; i++) {
        const float f = static_cast<float>(v[i]);
        if (!fin(f)) return -1;
    }
    for (int i = 0; i < nIdx; i++) {
        const double x = idx[i];
        if (!std::isfinite(x) || x < 0 || x >= nVerts) return -1;
    }
    const size_t v0 = n.verts.size();
    const size_t t0 = n.tris.size();
    n.verts.resize(v0 + static_cast<size_t>(nVerts) * 3);
    for (int i = 0; i < nVerts * 3; i++) n.verts[v0 + i] = static_cast<float>(v[i]);
    n.tris.resize(t0 + static_cast<size_t>(nIdx));
    for (int i = 0; i < nIdx; i++) n.tris[t0 + i] = static_cast<int>(idx[i]) + static_cast<int>(haveV);
    return 0;
}

int addMesh(Nav& n, const float* v, int nVerts, const int* idx, int nTris) {
    if (!v || !idx || nVerts < 3 || nTris < 1) return -1;
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return -2;
    const long long haveV = static_cast<long long>(n.verts.size() / 3);
    const long long haveT = static_cast<long long>(n.tris.size() / 3);
    if (haveV + nVerts > Limits::kMaxVerts || haveT + nTris > Limits::kMaxTris) return -3;
    for (int i = 0; i < nVerts * 3; i++) if (!fin(v[i])) return -1;
    for (int i = 0; i < nTris * 3; i++) if (idx[i] < 0 || idx[i] >= nVerts) return -1;
    n.verts.insert(n.verts.end(), v, v + static_cast<size_t>(nVerts) * 3);
    const size_t t0 = n.tris.size();
    n.tris.resize(t0 + static_cast<size_t>(nTris) * 3);
    for (int i = 0; i < nTris * 3; i++) n.tris[t0 + i] = idx[i] + static_cast<int>(haveV);
    return 0;
}

int addBoxes(Nav& n, const float* d, int count) {
    if (!d || count < 1 || count > Limits::kMaxBoxes) return -1;
    for (int i = 0; i < count * 9; i++) if (!fin(d[i])) return -1;
    for (int i = 0; i < count; i++) {
        for (int k = 3; k < 6; k++) {
            const float s = d[i * 9 + k];
            if (s < 0.001f || s > 10000.f) return -1;
        }
    }
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return -2;
    const long long haveV = static_cast<long long>(n.verts.size() / 3);
    const long long haveT = static_cast<long long>(n.tris.size() / 3);
    if (haveV + static_cast<long long>(count) * 8 > Limits::kMaxVerts || haveT + static_cast<long long>(count) * 12 > Limits::kMaxTris) return -3;

    // faces seen from outside, counter-clockwise (so the top face has its normal up, which is what makes it walkable)
    // corner signs: -1 or +1 for x, y, z
    static const int kFaces[6][4][3] = {
        {{-1, 1, -1}, {-1, 1, 1}, {1, 1, 1}, {1, 1, -1}},      // top
        {{-1, -1, -1}, {1, -1, -1}, {1, -1, 1}, {-1, -1, 1}},  // bottom
        {{1, -1, -1}, {1, 1, -1}, {1, 1, 1}, {1, -1, 1}},      // +x
        {{-1, -1, -1}, {-1, -1, 1}, {-1, 1, 1}, {-1, 1, -1}},  // -x
        {{-1, -1, 1}, {1, -1, 1}, {1, 1, 1}, {-1, 1, 1}},      // +z
        {{-1, -1, -1}, {-1, 1, -1}, {1, 1, -1}, {1, -1, -1}},  // -z
    };
    const float k = 0.017453292519943295f;
    for (int b = 0; b < count; b++) {
        const float* p = d + b * 9;
        const float cx = std::cos(p[6] * k), sx = std::sin(p[6] * k);
        const float cy = std::cos(p[7] * k), sy = std::sin(p[7] * k);
        const float cz = std::cos(p[8] * k), sz = std::sin(p[8] * k);
        // R = Ry * Rx * Rz (the order of the 3D scene), each a right-handed turn
        const float rx[3][3] = {{1, 0, 0}, {0, cx, -sx}, {0, sx, cx}};
        const float ry[3][3] = {{cy, 0, sy}, {0, 1, 0}, {-sy, 0, cy}};
        const float rz[3][3] = {{cz, -sz, 0}, {sz, cz, 0}, {0, 0, 1}};
        float t[3][3], r[3][3];
        for (int i = 0; i < 3; i++)
            for (int j = 0; j < 3; j++) t[i][j] = rx[i][0] * rz[0][j] + rx[i][1] * rz[1][j] + rx[i][2] * rz[2][j];
        for (int i = 0; i < 3; i++)
            for (int j = 0; j < 3; j++) r[i][j] = ry[i][0] * t[0][j] + ry[i][1] * t[1][j] + ry[i][2] * t[2][j];
        for (int f = 0; f < 6; f++) {
            const int base = static_cast<int>(n.verts.size() / 3);
            for (int c = 0; c < 4; c++) {
                const float lx = kFaces[f][c][0] * p[3], ly = kFaces[f][c][1] * p[4], lz = kFaces[f][c][2] * p[5];
                n.verts.push_back(p[0] + r[0][0] * lx + r[0][1] * ly + r[0][2] * lz);
                n.verts.push_back(p[1] + r[1][0] * lx + r[1][1] * ly + r[1][2] * lz);
                n.verts.push_back(p[2] + r[2][0] * lx + r[2][1] * ly + r[2][2] * lz);
            }
            n.tris.push_back(base); n.tris.push_back(base + 1); n.tris.push_back(base + 2);
            n.tris.push_back(base); n.tris.push_back(base + 2); n.tris.push_back(base + 3);
        }
    }
    return 0;
}

bool clearShapes(Nav& n) {
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return false;
    std::vector<float>().swap(n.verts);
    std::vector<int>().swap(n.tris);
    return true;
}

bool clear(Nav& n) {
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return false;
    std::vector<float>().swap(n.verts);
    std::vector<int>().swap(n.tris);
    std::vector<float>().swap(n.blockers);
    std::vector<float>().swap(n.areas);
    std::vector<float>().swap(n.links);
    return true;
}

int addBlockers(Nav& n, const float* d, int count) {
    if (!d || count < 1) return -1;
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return -2;
    if (static_cast<long long>(n.blockers.size() / 10) + count > Limits::kMaxBoxes) return -3;
    for (int i = 0; i < count * 10; i++) if (!fin(d[i])) return -1;
    n.blockers.insert(n.blockers.end(), d, d + static_cast<size_t>(count) * 10);
    return 0;
}

int addAreas(Nav& n, const float* d, int len) {
    if (!d || len < 8 || len > 100000) return -1;
    for (int i = 0; i < len; i++) if (!fin(d[i])) return -1;
    for (int i = 0; i < len;) {
        if (i + 2 > len) return -1;
        const int area = static_cast<int>(d[i]), nc = static_cast<int>(d[i + 1]);
        if (!(area == 0 || (area >= 2 && area <= 4)) || nc < 3 || nc > 16 || i + 2 + nc * 2 > len) return -1;
        i += 2 + nc * 2;
    }
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return -2;
    n.areas.insert(n.areas.end(), d, d + len);
    return 0;
}

int addLinks(Nav& n, const float* d, int count) {
    if (!d || count < 1 || count > 1024) return -1;
    for (int i = 0; i < count * 9; i++) if (!fin(d[i])) return -1;
    for (int i = 0; i < count; i++) {
        const float r = d[i * 9 + 6];
        const int area = static_cast<int>(d[i * 9 + 7]);
        if (r <= 0.f || r > 50.f || area < 5 || area > 7) return -1;
    }
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return -2;
    if (n.links.size() / 9 + static_cast<size_t>(count) > 1024) return -3;
    n.links.insert(n.links.end(), d, d + static_cast<size_t>(count) * 9);
    return 0;
}

void setCosts(Nav& n, const float* c, int count) {
    if (!c) return;
    std::lock_guard<std::mutex> lk(n.mu);
    for (int i = 1; i < 8 && i < count; i++) n.costs[i] = clampF(c[i], 0.1f, 100.f, 1.f);
}

// ---------------------------------------------------------------- baking

namespace {

// Marks the drawn zones of one kind (blocked, or the costly ones) over every height.
void markZones(const Nav& n, rcContext* cx, rcCompactHeightfield& chf, bool blocked) {
    for (size_t i = 0; i + 2 <= n.areas.size();) {
        const int area = static_cast<int>(n.areas[i]), nc = static_cast<int>(n.areas[i + 1]);
        if (nc < 3 || nc > 16 || i + 2 + nc * 2 > n.areas.size()) return;
        if (blocked == (area == 0)) {
            float poly[48];
            for (int k = 0; k < nc; k++) {
                poly[k * 3] = n.areas[i + 2 + k * 2];
                poly[k * 3 + 1] = 0.f;
                poly[k * 3 + 2] = n.areas[i + 3 + k * 2];
            }
            rcMarkConvexPolyArea(cx, poly, nc, chf.bmin[1] - 1.f, chf.bmax[1] + 1.f,
                                 area == 0 ? static_cast<unsigned char>(RC_NULL_AREA) : static_cast<unsigned char>(area), chf);
        }
        i += 2 + nc * 2;
    }
}

// The area costs, scaled so the cheapest is 1 (Detour's search guess expects no cost below 1).
void applyCosts(const float* costs, dtQueryFilter& f) {
    float lo = costs[1];
    for (int i = 2; i < 8; i++) lo = std::min(lo, costs[i]);
    for (int i = 1; i < 8; i++) f.setAreaCost(i, costs[i] / lo);
}

// Everything one tile build allocates; freed when it goes out of scope.
struct TileBuild {
    rcHeightfield* solid = nullptr;
    rcCompactHeightfield* chf = nullptr;
    rcContourSet* cset = nullptr;
    rcPolyMesh* pmesh = nullptr;
    rcPolyMeshDetail* dmesh = nullptr;
    ~TileBuild() {
        rcFreeHeightField(solid);
        rcFreeCompactHeightfield(chf);
        rcFreeContourSet(cset);
        rcFreePolyMesh(pmesh);
        rcFreePolyMeshDetail(dmesh);
    }
};

// One tile: the triangles that touch it (with its border) become navmesh data. Returns false on an error (err is set);
// true with *data null for a tile that has nothing walkable.
bool buildTile(const Nav& n, rcContext& ctx, int tx, int ty, const float* bmin, const float* bmax, int tileSize, const std::vector<int>& tileTris,
               unsigned char** data, int* dataSize, std::string& err) {
    *data = nullptr;
    *dataSize = 0;
    const Config& c = n.cfg;
    rcConfig cfg;
    std::memset(&cfg, 0, sizeof(cfg));
    cfg.cs = c.cell;
    cfg.ch = c.cellHeight;
    cfg.walkableSlopeAngle = c.slope;
    cfg.walkableHeight = std::max(3, static_cast<int>(std::ceil(c.height / cfg.ch)));
    cfg.walkableClimb = std::max(0, static_cast<int>(std::floor(c.climb / cfg.ch)));
    cfg.walkableRadius = std::max(0, static_cast<int>(std::ceil(c.radius / cfg.cs)));
    cfg.maxEdgeLen = static_cast<int>(c.edgeLen / cfg.cs);
    cfg.maxSimplificationError = c.edgeError;
    cfg.minRegionArea = c.minRegion * c.minRegion;
    cfg.mergeRegionArea = c.mergeRegion * c.mergeRegion;
    cfg.maxVertsPerPoly = DT_VERTS_PER_POLYGON;
    cfg.tileSize = tileSize;
    cfg.borderSize = cfg.walkableRadius + 3;
    cfg.width = cfg.tileSize + cfg.borderSize * 2;
    cfg.height = cfg.tileSize + cfg.borderSize * 2;
    cfg.detailSampleDist = c.detail ? cfg.cs * 6.f : 0.f;
    cfg.detailSampleMaxError = cfg.ch * 1.f;

    const float tcs = tileSize * cfg.cs;
    rcVcopy(cfg.bmin, bmin);
    rcVcopy(cfg.bmax, bmax);
    cfg.bmin[0] += tx * tcs;
    cfg.bmin[2] += ty * tcs;
    cfg.bmax[0] = cfg.bmin[0] + tcs;
    cfg.bmax[2] = cfg.bmin[2] + tcs;
    cfg.bmin[0] -= cfg.borderSize * cfg.cs;
    cfg.bmin[2] -= cfg.borderSize * cfg.cs;
    cfg.bmax[0] += cfg.borderSize * cfg.cs;
    cfg.bmax[2] += cfg.borderSize * cfg.cs;

    rcContext* cx = &ctx;
    TileBuild b;
    b.solid = rcAllocHeightfield();
    if (!b.solid || !rcCreateHeightfield(cx, *b.solid, cfg.width, cfg.height, cfg.bmin, cfg.bmax, cfg.cs, cfg.ch)) {
        err = "out of memory (heightfield)";
        return false;
    }
    const int nt = static_cast<int>(tileTris.size() / 3);
    std::vector<unsigned char> areas(static_cast<size_t>(nt), 0);
    const int nv = static_cast<int>(n.verts.size() / 3);
    rcMarkWalkableTriangles(cx, cfg.walkableSlopeAngle, n.verts.data(), nv, tileTris.data(), nt, areas.data());
    if (!rcRasterizeTriangles(cx, n.verts.data(), nv, tileTris.data(), areas.data(), nt, *b.solid, cfg.walkableClimb)) {
        err = "could not rasterize the triangles (out of memory)";
        return false;
    }
    rcFilterLowHangingWalkableObstacles(cx, cfg.walkableClimb, *b.solid);
    rcFilterLedgeSpans(cx, cfg.walkableHeight, cfg.walkableClimb, *b.solid);
    rcFilterWalkableLowHeightSpans(cx, cfg.walkableHeight, *b.solid);

    b.chf = rcAllocCompactHeightfield();
    if (!b.chf || !rcBuildCompactHeightfield(cx, cfg.walkableHeight, cfg.walkableClimb, *b.solid, *b.chf)) {
        err = "out of memory (compact heightfield)";
        return false;
    }
    rcFreeHeightField(b.solid);
    b.solid = nullptr;
    // solid boxes are marked before the erosion, so the agent radius is kept around them too
    for (size_t i = 0; i + 10 <= n.blockers.size(); i += 10) {
        const float* q = &n.blockers[i];
        const float lo = q[8] - c.height, hi = q[9] - c.climb;
        if (hi < lo) continue;
        float poly[12];
        for (int k = 0; k < 4; k++) {
            poly[k * 3] = q[k * 2];
            poly[k * 3 + 1] = 0.f;
            poly[k * 3 + 2] = q[k * 2 + 1];
        }
        rcMarkConvexPolyArea(cx, poly, 4, lo, hi, RC_NULL_AREA, *b.chf);
    }
    markZones(n, cx, *b.chf, true);
    if (!rcErodeWalkableArea(cx, cfg.walkableRadius, *b.chf)) {
        err = "could not erode the walkable area";
        return false;
    }
    markZones(n, cx, *b.chf, false);
    if (!rcBuildDistanceField(cx, *b.chf)) {
        err = "could not build the distance field";
        return false;
    }
    if (!rcBuildRegions(cx, *b.chf, cfg.borderSize, cfg.minRegionArea, cfg.mergeRegionArea)) {
        err = "could not build the regions";
        return false;
    }
    b.cset = rcAllocContourSet();
    if (!b.cset || !rcBuildContours(cx, *b.chf, cfg.maxSimplificationError, cfg.maxEdgeLen, *b.cset)) {
        err = "could not build the contours";
        return false;
    }
    if (b.cset->nconts == 0) return true;  // nothing walkable in this tile

    b.pmesh = rcAllocPolyMesh();
    if (!b.pmesh || !rcBuildPolyMesh(cx, *b.cset, cfg.maxVertsPerPoly, *b.pmesh)) {
        err = "could not build the polygon mesh";
        return false;
    }
    b.dmesh = rcAllocPolyMeshDetail();
    if (!b.dmesh || !rcBuildPolyMeshDetail(cx, *b.pmesh, *b.chf, cfg.detailSampleDist, cfg.detailSampleMaxError, *b.dmesh)) {
        err = "could not build the detail mesh";
        return false;
    }
    if (b.pmesh->nverts >= 0xffe0) {
        err = "a tile has too many vertices: use a smaller tile size";
        return false;
    }
    for (int i = 0; i < b.pmesh->npolys; i++) {
        if (b.pmesh->areas[i] == RC_WALKABLE_AREA) b.pmesh->areas[i] = 1;
        b.pmesh->flags[i] = 1;
    }

    dtNavMeshCreateParams p;
    std::memset(&p, 0, sizeof(p));
    p.verts = b.pmesh->verts;
    p.vertCount = b.pmesh->nverts;
    p.polys = b.pmesh->polys;
    p.polyAreas = b.pmesh->areas;
    p.polyFlags = b.pmesh->flags;
    p.polyCount = b.pmesh->npolys;
    p.nvp = b.pmesh->nvp;
    p.detailMeshes = b.dmesh->meshes;
    p.detailVerts = b.dmesh->verts;
    p.detailVertsCount = b.dmesh->nverts;
    p.detailTris = b.dmesh->tris;
    p.detailTriCount = b.dmesh->ntris;
    p.walkableHeight = c.height;
    p.walkableRadius = c.radius;
    p.walkableClimb = c.climb;
    p.tileX = tx;
    p.tileY = ty;
    p.tileLayer = 0;
    rcVcopy(p.bmin, b.pmesh->bmin);
    rcVcopy(p.bmax, b.pmesh->bmax);
    p.cs = cfg.cs;
    p.ch = cfg.ch;
    p.buildBvTree = true;
    // Detour keeps only the links that start inside this tile
    const int nl = static_cast<int>(n.links.size() / 9);
    std::vector<float> ov(static_cast<size_t>(nl) * 6), orad(static_cast<size_t>(nl));
    std::vector<unsigned short> ofl(static_cast<size_t>(nl), 1);
    std::vector<unsigned char> oar(static_cast<size_t>(nl)), odir(static_cast<size_t>(nl));
    std::vector<unsigned int> oid(static_cast<size_t>(nl));
    for (int i = 0; i < nl; i++) {
        const float* l = &n.links[static_cast<size_t>(i) * 9];
        for (int k = 0; k < 6; k++) ov[static_cast<size_t>(i) * 6 + k] = l[k];
        orad[i] = l[6];
        oar[i] = static_cast<unsigned char>(l[7]);
        odir[i] = l[8] != 0.f ? DT_OFFMESH_CON_BIDIR : 0;
        oid[i] = static_cast<unsigned int>(i + 1);
    }
    if (nl > 0) {
        p.offMeshConVerts = ov.data();
        p.offMeshConRad = orad.data();
        p.offMeshConFlags = ofl.data();
        p.offMeshConAreas = oar.data();
        p.offMeshConDir = odir.data();
        p.offMeshConUserID = oid.data();
        p.offMeshConCount = nl;
    }
    if (!dtCreateNavMeshData(&p, data, dataSize)) {
        err = "could not make the navmesh data of a tile";
        return false;
    }
    return true;
}

// The whole bake. Reads the geometry of n (nobody changes it while the state is kBaking). *out is the new navmesh, or null when
// stopped. Returns false with err set on failure.
bool buildAll(Nav& n, dtNavMesh** out, std::string& err) {
    *out = nullptr;
    const Config& c = n.cfg;
    const int nv = static_cast<int>(n.verts.size() / 3);
    const int nt = static_cast<int>(n.tris.size() / 3);
    if (nv < 3 || nt < 1) {
        err = "no geometry";
        return false;
    }
    float bmin[3], bmax[3];
    rcCalcBounds(n.verts.data(), nv, bmin, bmax);
    bmin[1] -= 0.5f;
    bmax[1] += c.height + 0.5f;
    int gw = 0, gh = 0;
    rcCalcGridSize(bmin, bmax, c.cell, &gw, &gh);
    if (gw > Limits::kMaxGrid || gh > Limits::kMaxGrid) {
        err = "the map is too big for this cell size (" + std::to_string(gw) + " x " + std::to_string(gh) + " cells, at most " +
              std::to_string(Limits::kMaxGrid) + "): use a bigger cell";
        return false;
    }
    const int ts = c.tileSize;
    const int tw = (gw + ts - 1) / ts;
    const int th = (gh + ts - 1) / ts;
    if (static_cast<long long>(tw) * th > Limits::kMaxTiles) {
        err = "too many tiles (" + std::to_string(static_cast<long long>(tw) * th) + ", at most " + std::to_string(Limits::kMaxTiles) +
              "): use a bigger cell or a bigger tile size";
        return false;
    }
    const float tcs = ts * c.cell;

    // which triangles touch which tile (with the border a tile reads around itself)
    const int borderCells = std::max(0, static_cast<int>(std::ceil(c.radius / c.cell))) + 3;
    const float bw = borderCells * c.cell;
    std::vector<std::vector<int>> perTile(static_cast<size_t>(tw) * th);
    for (int t = 0; t < nt; t++) {
        const int* ix = &n.tris[static_cast<size_t>(t) * 3];
        const float* a = &n.verts[static_cast<size_t>(ix[0]) * 3];
        const float* b = &n.verts[static_cast<size_t>(ix[1]) * 3];
        const float* d = &n.verts[static_cast<size_t>(ix[2]) * 3];
        const float minx = std::min(a[0], std::min(b[0], d[0])), maxx = std::max(a[0], std::max(b[0], d[0]));
        const float minz = std::min(a[2], std::min(b[2], d[2])), maxz = std::max(a[2], std::max(b[2], d[2]));
        const int x0 = clampTo(static_cast<int>(std::floor((minx - bw - bmin[0]) / tcs)) - 1, 0, tw - 1);
        const int x1 = clampTo(static_cast<int>(std::floor((maxx + bw - bmin[0]) / tcs)), 0, tw - 1);
        const int z0 = clampTo(static_cast<int>(std::floor((minz - bw - bmin[2]) / tcs)) - 1, 0, th - 1);
        const int z1 = clampTo(static_cast<int>(std::floor((maxz + bw - bmin[2]) / tcs)), 0, th - 1);
        for (int z = z0; z <= z1; z++)
            for (int x = x0; x <= x1; x++) {
                std::vector<int>& l = perTile[static_cast<size_t>(z) * tw + x];
                l.push_back(ix[0]); l.push_back(ix[1]); l.push_back(ix[2]);
            }
    }
    int total = 0;
    for (const auto& l : perTile) if (!l.empty()) total++;
    n.tilesTotal = total;
    if (total == 0) {
        err = "no geometry inside the map";
        return false;
    }

    dtNavMeshParams params;
    std::memset(&params, 0, sizeof(params));
    rcVcopy(params.orig, bmin);
    params.tileWidth = tcs;
    params.tileHeight = tcs;
    const int tileBits = std::min(static_cast<int>(dtIlog2(dtNextPow2(static_cast<unsigned int>(tw * th)))), 14);
    params.maxTiles = 1 << tileBits;
    params.maxPolys = 1 << (22 - tileBits);
    dtNavMesh* mesh = dtAllocNavMesh();
    if (!mesh || dtStatusFailed(mesh->init(&params))) {
        if (mesh) dtFreeNavMesh(mesh);
        err = "could not make the navmesh (out of memory)";
        return false;
    }

    rcContext ctx(false);
    for (int ty = 0; ty < th; ty++) {
        for (int tx = 0; tx < tw; tx++) {
            std::vector<int>& list = perTile[static_cast<size_t>(ty) * tw + tx];
            if (list.empty()) continue;
            if (n.cancel.load()) {
                dtFreeNavMesh(mesh);
                return true;  // stopped: *out stays null
            }
            unsigned char* data = nullptr;
            int dataSize = 0;
            const bool ok = buildTile(n, ctx, tx, ty, bmin, bmax, ts, list, &data, &dataSize, err);
            std::vector<int>().swap(list);  // this tile's triangles are not needed again
            if (!ok) {
                dtFreeNavMesh(mesh);
                err = "tile " + std::to_string(tx) + ", " + std::to_string(ty) + ": " + err;
                return false;
            }
            if (data) {
                if (dtStatusFailed(mesh->addTile(data, dataSize, DT_TILE_FREE_DATA, 0, nullptr))) {
                    dtFree(data);
                    dtFreeNavMesh(mesh);
                    err = "tile " + std::to_string(tx) + ", " + std::to_string(ty) + ": too many polygons for one tile, use a smaller tile size";
                    return false;
                }
            }
            n.tilesDone++;
        }
    }
    *out = mesh;
    return true;
}

void countMesh(Nav& n) {
    int tiles = 0, polys = 0;
    long bytes = 0;
    const dtNavMesh* mesh = n.mesh;
    for (int i = 0; mesh && i < mesh->getMaxTiles(); i++) {
        const dtMeshTile* t = mesh->getTile(i);
        if (t && t->header) {
            tiles++;
            polys += t->header->polyCount;
            bytes += t->dataSize;
        }
    }
    n.meshTiles = tiles;
    n.meshPolys = polys;
    n.meshBytes = bytes;
}

void bakeJob(Ref r) {
    Nav& n = *r;
    const auto t0 = std::chrono::steady_clock::now();
    dtNavMesh* mesh = nullptr;
    std::string err;
    const bool ok = buildAll(n, &mesh, err);
    const int ms = static_cast<int>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count());

    std::lock_guard<std::mutex> lk(n.mu);
    if (n.cancel.load() || (ok && !mesh)) {
        if (mesh) dtFreeNavMesh(mesh);
        n.state = n.mesh ? kReady : kEmpty;
        return;
    }
    if (!ok) {
        n.err = err;
        n.state = kFailed;
        return;
    }
    dtNavMeshQuery* q = dtAllocNavMeshQuery();
    if (!q || dtStatusFailed(q->init(mesh, n.cfg.maxNodes))) {
        if (q) dtFreeNavMeshQuery(q);
        dtFreeNavMesh(mesh);
        n.err = "could not make the query object (out of memory)";
        n.state = kFailed;
        return;
    }
    // the new navmesh replaces the old one
    if (n.query) dtFreeNavMeshQuery(n.query);
    if (n.mesh) dtFreeNavMesh(n.mesh);
    n.mesh = mesh;
    n.query = q;
    countMesh(n);
    n.bakeMs = ms;
    n.err.clear();
    n.state = kReady;
}

struct Job { Ref r; };

void* runJob(void* p) {
    Job* j = static_cast<Job*>(p);
    // a bake is background work: nice 10 keeps it from starving the frames of the game on a phone with few fast cores
    setpriority(PRIO_PROCESS, static_cast<id_t>(syscall(SYS_gettid)), 10);
    bakeJob(j->r);
    delete j;
    return nullptr;
}

}  // namespace

int bake(const Ref& r, bool wait) {
    if (!r) return -1;
    Nav& n = *r;
    {
        std::lock_guard<std::mutex> lk(n.mu);
        if (n.state.load() == kBaking) return -2;
        if (n.tris.empty()) return -1;
        n.state = kBaking;
        n.err.clear();
        n.cancel = false;
        n.tilesDone = 0;
        n.tilesTotal = 0;
    }
    if (wait) {
        bakeJob(r);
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
        std::lock_guard<std::mutex> lk(n.mu);
        n.err = "could not start the bake thread";
        n.state = kFailed;
        return -3;
    }
    return 0;
}

void status(Nav& n, int* state, int* done, int* total, int* ms) {
    *state = n.state.load();
    *done = n.tilesDone.load();
    *total = n.tilesTotal.load();
    *ms = n.bakeMs.load();
}

std::string error(Nav& n) {
    std::lock_guard<std::mutex> lk(n.mu);
    return n.err;
}

// ---------------------------------------------------------------- saving

namespace {

struct SaveHead {
    char magic[4];
    int version;
    dtNavMeshParams params;
    int maxNodes;
    int tiles;
};

// A saved file may come from somebody else's plugin: every count and index of a tile is checked before Detour reads it.
bool tileOk(const unsigned char* data, int size) {
    if (size < static_cast<int>(sizeof(dtMeshHeader))) return false;
    dtMeshHeader h;
    std::memcpy(&h, data, sizeof(h));
    if (h.magic != DT_NAVMESH_MAGIC || h.version != DT_NAVMESH_VERSION) return false;
    const int big = 1 << 20;
    const int counts[] = {h.polyCount, h.vertCount, h.maxLinkCount, h.detailMeshCount, h.detailVertCount, h.detailTriCount, h.bvNodeCount};
    for (int v : counts) if (v < 0 || v > big) return false;
    const int cons = h.offMeshConCount;
    if (h.maxLinkCount < 1 || cons < 0 || cons > 1024 || cons > h.polyCount || h.offMeshBase != h.polyCount - cons ||
        h.detailMeshCount != h.offMeshBase) return false;
    const long long sizes[] = {
        dtAlign4(sizeof(dtMeshHeader)),
        dtAlign4(static_cast<int>(sizeof(float)) * 3 * h.vertCount),
        dtAlign4(static_cast<int>(sizeof(dtPoly)) * h.polyCount),
        dtAlign4(static_cast<int>(sizeof(dtLink)) * h.maxLinkCount),
        dtAlign4(static_cast<int>(sizeof(dtPolyDetail)) * h.detailMeshCount),
        dtAlign4(static_cast<int>(sizeof(float)) * 3 * h.detailVertCount),
        dtAlign4(4 * h.detailTriCount),
        dtAlign4(static_cast<int>(sizeof(dtBVNode)) * h.bvNodeCount),
        dtAlign4(static_cast<int>(sizeof(dtOffMeshConnection)) * cons),
    };
    long long want = 0;
    for (long long v : sizes) want += v;
    if (want != size) return false;
    const unsigned char* at = data + sizes[0] + sizes[1];
    const dtPoly* polys = reinterpret_cast<const dtPoly*>(at);
    at += sizes[2] + sizes[3];
    const dtPolyDetail* details = reinterpret_cast<const dtPolyDetail*>(at);
    at += sizes[4] + sizes[5];
    const unsigned char* tris = at;
    at += sizes[6];
    const dtBVNode* nodes = reinterpret_cast<const dtBVNode*>(at);
    at += sizes[7];
    const dtOffMeshConnection* links = reinterpret_cast<const dtOffMeshConnection*>(at);
    for (int i = 0; i < cons; i++)
        if (links[i].poly < h.offMeshBase || links[i].poly >= h.polyCount) return false;
    for (int i = h.offMeshBase; i < h.polyCount; i++) {
        const dtPoly& p = polys[i];
        if (p.vertCount != 2 || p.getType() != DT_POLYTYPE_OFFMESH_CONNECTION) return false;
        if (p.verts[0] >= h.vertCount || p.verts[1] >= h.vertCount) return false;
    }
    for (int i = 0; i < h.offMeshBase; i++) {
        const dtPoly& p = polys[i];
        if (p.vertCount < 3 || p.vertCount > DT_VERTS_PER_POLYGON || p.getType() != DT_POLYTYPE_GROUND) return false;
        for (int j = 0; j < p.vertCount; j++) {
            if (p.verts[j] >= h.vertCount) return false;
            if (!(p.neis[j] & DT_EXT_LINK) && p.neis[j] > h.polyCount) return false;
        }
        const dtPolyDetail& d = details[i];
        if (static_cast<long long>(d.vertBase) + d.vertCount > h.detailVertCount) return false;
        if (static_cast<long long>(d.triBase) + d.triCount > h.detailTriCount) return false;
        for (unsigned int t = d.triBase; t < d.triBase + d.triCount; t++)
            for (int k = 0; k < 3; k++)
                if (tris[t * 4 + k] >= p.vertCount + d.vertCount) return false;
    }
    for (int i = 0; i < h.bvNodeCount; i++) {
        const int v = nodes[i].i;
        if (v >= 0 ? v >= h.offMeshBase : static_cast<long long>(i) - v > h.bvNodeCount) return false;
    }
    return true;
}

}  // namespace

std::vector<unsigned char> save(Nav& n) {
    std::vector<unsigned char> out;
    std::lock_guard<std::mutex> lk(n.mu);
    if (!n.mesh) return out;
    const dtNavMesh* mesh = n.mesh;
    SaveHead head;
    std::memset(&head, 0, sizeof(head));
    std::memcpy(head.magic, "KBNV", 4);
    head.version = 1;
    head.params = *mesh->getParams();
    head.maxNodes = n.cfg.maxNodes;
    head.tiles = n.meshTiles;
    const unsigned char* hp = reinterpret_cast<const unsigned char*>(&head);
    out.insert(out.end(), hp, hp + sizeof(head));
    for (int i = 0; i < mesh->getMaxTiles(); i++) {
        const dtMeshTile* t = mesh->getTile(i);
        if (!t || !t->header || t->dataSize <= 0) continue;
        const int size = t->dataSize;
        const unsigned char* sp = reinterpret_cast<const unsigned char*>(&size);
        out.insert(out.end(), sp, sp + sizeof(size));
        out.insert(out.end(), t->data, t->data + size);
    }
    return out;
}

int load(Nav& n, const unsigned char* data, size_t len) {
    SaveHead head;
    if (!data || len < sizeof(head)) return -1;
    std::memcpy(&head, data, sizeof(head));
    const dtNavMeshParams& p = head.params;
    if (std::memcmp(head.magic, "KBNV", 4) != 0 || head.version != 1) return -1;
    if (!fin3(p.orig) || !fin(p.tileWidth) || !fin(p.tileHeight) || p.tileWidth <= 0.f || p.tileHeight <= 0.f) return -1;
    if (p.maxTiles < 1 || p.maxTiles > Limits::kMaxTiles || p.maxPolys < 1 || p.maxPolys > (1 << 22)) return -1;
    if (head.tiles < 1 || head.tiles > p.maxTiles) return -1;
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return -2;
    dtNavMesh* mesh = dtAllocNavMesh();
    if (!mesh || dtStatusFailed(mesh->init(&p))) {
        if (mesh) dtFreeNavMesh(mesh);
        return -1;
    }
    size_t at = sizeof(head);
    for (int i = 0; i < head.tiles; i++) {
        int size = 0;
        if (len - at < sizeof(size)) { dtFreeNavMesh(mesh); return -1; }
        std::memcpy(&size, data + at, sizeof(size));
        at += sizeof(size);
        if (size <= 0 || static_cast<size_t>(size) > len - at) { dtFreeNavMesh(mesh); return -1; }
        unsigned char* tile = static_cast<unsigned char*>(dtAlloc(size, DT_ALLOC_PERM));
        if (!tile) { dtFreeNavMesh(mesh); return -1; }
        std::memcpy(tile, data + at, static_cast<size_t>(size));
        at += static_cast<size_t>(size);
        if (!tileOk(tile, size) || dtStatusFailed(mesh->addTile(tile, size, DT_TILE_FREE_DATA, 0, nullptr))) {
            dtFree(tile);
            dtFreeNavMesh(mesh);
            return -1;
        }
    }
    const int nodes = clampTo(head.maxNodes, 256, 65535);
    dtNavMeshQuery* q = dtAllocNavMeshQuery();
    if (!q || dtStatusFailed(q->init(mesh, nodes))) {
        if (q) dtFreeNavMeshQuery(q);
        dtFreeNavMesh(mesh);
        return -1;
    }
    if (n.query) dtFreeNavMeshQuery(n.query);
    if (n.mesh) dtFreeNavMesh(n.mesh);
    n.mesh = mesh;
    n.query = q;
    n.cfg.maxNodes = nodes;
    countMesh(n);
    n.err.clear();
    n.state = kReady;
    return 0;
}

int rebake(Nav& n, float minx, float minz, float maxx, float maxz) {
    if (!fin(minx) || !fin(minz) || !fin(maxx) || !fin(maxz) || maxx < minx || maxz < minz) return -1;
    std::lock_guard<std::mutex> lk(n.mu);
    if (n.state.load() == kBaking) return -2;
    const int nv = static_cast<int>(n.verts.size() / 3);
    if (!n.mesh || nv < 3 || n.tris.size() < 3) return -1;
    const Config& c = n.cfg;
    const dtNavMeshParams params = *n.mesh->getParams();
    const int ts = clampTo(static_cast<int>(std::lround(params.tileWidth / c.cell)), 16, 256);
    const float tcs = ts * c.cell;
    if (std::fabs(tcs - params.tileWidth) > 0.01f) return -1;  // the settings changed since the bake
    float bmin[3], bmax[3];
    rcCalcBounds(n.verts.data(), nv, bmin, bmax);
    bmin[1] -= 0.5f;
    bmax[1] += c.height + 0.5f;
    bmin[0] = params.orig[0];
    bmin[2] = params.orig[2];
    const float bw = (static_cast<int>(std::ceil(c.radius / c.cell)) + 3) * c.cell;
    const int x0 = std::max(0, static_cast<int>(std::floor((minx - bw - bmin[0]) / tcs)));
    const int x1 = static_cast<int>(std::floor((maxx + bw - bmin[0]) / tcs));
    const int z0 = std::max(0, static_cast<int>(std::floor((minz - bw - bmin[2]) / tcs)));
    const int z1 = static_cast<int>(std::floor((maxz + bw - bmin[2]) / tcs));
    if (x1 < x0 || z1 < z0) return 0;
    if (static_cast<long long>(x1 - x0 + 1) * (z1 - z0 + 1) > 64) return -4;
    rcContext ctx(false);
    std::string err;
    int done = 0;
    for (int ty = z0; ty <= z1; ty++) {
        for (int tx = x0; tx <= x1; tx++) {
            const float lx = bmin[0] + tx * tcs - bw, hx = bmin[0] + (tx + 1) * tcs + bw;
            const float lz = bmin[2] + ty * tcs - bw, hz = bmin[2] + (ty + 1) * tcs + bw;
            std::vector<int> list;
            for (size_t t = 0; t + 3 <= n.tris.size(); t += 3) {
                const float* a = &n.verts[static_cast<size_t>(n.tris[t]) * 3];
                const float* b = &n.verts[static_cast<size_t>(n.tris[t + 1]) * 3];
                const float* d = &n.verts[static_cast<size_t>(n.tris[t + 2]) * 3];
                if (std::max(a[0], std::max(b[0], d[0])) < lx || std::min(a[0], std::min(b[0], d[0])) > hx) continue;
                if (std::max(a[2], std::max(b[2], d[2])) < lz || std::min(a[2], std::min(b[2], d[2])) > hz) continue;
                list.insert(list.end(), n.tris.begin() + t, n.tris.begin() + t + 3);
            }
            unsigned char* data = nullptr;
            int size = 0;
            if (!list.empty() && !buildTile(n, ctx, tx, ty, bmin, bmax, ts, list, &data, &size, err)) {
                countMesh(n);
                return -3;
            }
            const dtTileRef old = n.mesh->getTileRefAt(tx, ty, 0);
            if (old) n.mesh->removeTile(old, nullptr, nullptr);
            if (data && dtStatusFailed(n.mesh->addTile(data, size, DT_TILE_FREE_DATA, 0, nullptr))) {
                dtFree(data);
                countMesh(n);
                return -3;
            }
            done++;
        }
    }
    countMesh(n);
    return done;
}

void polygons(Nav& n, std::vector<float>& out) {
    std::lock_guard<std::mutex> lk(n.mu);
    const dtNavMesh* mesh = n.mesh;
    for (int i = 0; mesh && i < mesh->getMaxTiles(); i++) {
        const dtMeshTile* t = mesh->getTile(i);
        if (!t || !t->header) continue;
        for (int k = 0; k < t->header->polyCount && out.size() < 600000; k++) {
            const dtPoly& poly = t->polys[k];
            if (poly.getType() != DT_POLYTYPE_GROUND) continue;
            out.push_back(static_cast<float>(poly.vertCount));
            out.push_back(static_cast<float>(poly.getArea()));
            for (int v = 0; v < poly.vertCount; v++) {
                const float* q = &t->verts[poly.verts[v] * 3];
                out.insert(out.end(), q, q + 3);
            }
        }
    }
}

// ---------------------------------------------------------------- queries

namespace {

bool extentsOk(const float* e) { return e && fin3(e) && e[0] > 0.f && e[1] > 0.f && e[2] > 0.f; }

float segLen(const float* a, const float* b) {
    const float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
    return std::sqrt(dx * dx + dy * dy + dz * dz);
}

}  // namespace

int find(Nav& n, const float* start, const float* goal, const float* ext, int maxPoints, float* points, int* count, float* length, unsigned char* kinds) {
    *count = 0;
    *length = 0.f;
    if (!fin3(start) || !fin3(goal) || !extentsOk(ext) || !points || maxPoints < 2) return kBadArg;
    if (maxPoints > Limits::kMaxPoints) maxPoints = Limits::kMaxPoints;
    std::lock_guard<std::mutex> lk(n.mu);
    if (!n.mesh || !n.query) return kNotReady;
    dtQueryFilter filter;
    applyCosts(n.costs, filter);
    dtPolyRef sref = 0, eref = 0;
    float sp[3] = {0, 0, 0}, ep[3] = {0, 0, 0};
    n.query->findNearestPoly(start, ext, &filter, &sref, sp);
    if (!sref) return kStartOff;
    n.query->findNearestPoly(goal, ext, &filter, &eref, ep);
    if (!eref) return kGoalOff;

    dtPolyRef polys[kMaxPolys];
    int np = 0;
    const dtStatus st = n.query->findPath(sref, eref, sp, ep, &filter, polys, &np, kMaxPolys);
    if (dtStatusFailed(st) || np < 1) return kNoPath;
    bool partial = polys[np - 1] != eref;
    float endPos[3] = {ep[0], ep[1], ep[2]};
    if (partial) n.query->closestPointOnPoly(polys[np - 1], ep, endPos, nullptr);

    std::vector<float> straight(static_cast<size_t>(maxPoints) * 3);
    std::vector<unsigned char> flags(static_cast<size_t>(maxPoints));
    std::vector<dtPolyRef> refs(static_cast<size_t>(maxPoints));
    int ns = 0;
    const dtStatus ss = n.query->findStraightPath(sp, endPos, polys, np, straight.data(), flags.data(), refs.data(), &ns, maxPoints);
    if (dtStatusFailed(ss) || ns < 1) return kNoPath;
    if (dtStatusDetail(ss, DT_BUFFER_TOO_SMALL)) partial = true;
    float len = 0.f;
    for (int i = 0; i < ns; i++) {
        std::memcpy(points + i * 3, &straight[static_cast<size_t>(i) * 3], 3 * sizeof(float));
        if (kinds) {
            unsigned char area = 0;
            if (flags[static_cast<size_t>(i)] & DT_STRAIGHTPATH_OFFMESH_CONNECTION) n.mesh->getPolyArea(refs[static_cast<size_t>(i)], &area);
            kinds[i] = area;
        }
        if (i > 0) len += segLen(points + (i - 1) * 3, points + i * 3);
    }
    *count = ns;
    *length = len;
    return partial ? kPartial : kOk;
}

bool nearest(Nav& n, const float* pos, const float* ext, float* out) {
    if (!fin3(pos) || !extentsOk(ext) || !out) return false;
    std::lock_guard<std::mutex> lk(n.mu);
    if (!n.mesh || !n.query) return false;
    dtQueryFilter filter;
    applyCosts(n.costs, filter);
    dtPolyRef ref = 0;
    float pt[3] = {0, 0, 0};
    n.query->findNearestPoly(pos, ext, &filter, &ref, pt);
    if (!ref) return false;
    std::memcpy(out, pt, 3 * sizeof(float));
    return true;
}

bool randomPoint(Nav& n, const float* pos, float radius, const float* ext, float* out) {
    if (!out) return false;
    std::lock_guard<std::mutex> lk(n.mu);
    if (!n.mesh || !n.query) return false;
    dtQueryFilter filter;
    applyCosts(n.costs, filter);
    dtPolyRef ref = 0;
    float pt[3] = {0, 0, 0};
    if (radius <= 0.f || !std::isfinite(radius)) {
        if (dtStatusFailed(n.query->findRandomPoint(&filter, frand, &ref, pt)) || !ref) return false;
    } else {
        if (!fin3(pos) || !extentsOk(ext)) return false;
        // Detour's own "random point around a circle" may give a point anywhere in a big polygon that only touches the circle,
        // so the point is drawn in the circle here and snapped to the navmesh; it counts only when it stays inside the circle.
        const float snap[3] = {1.0f, ext[1], 1.0f};
        const float twoPi = 6.283185307179586f;
        for (int attempt = 0; attempt < 16; attempt++) {
            const float ang = frand() * twoPi;
            const float dist = radius * std::sqrt(frand());
            const float sample[3] = {pos[0] + std::cos(ang) * dist, pos[1], pos[2] + std::sin(ang) * dist};
            ref = 0;
            n.query->findNearestPoly(sample, snap, &filter, &ref, pt);
            if (!ref) continue;
            const float dx = pt[0] - pos[0], dz = pt[2] - pos[2];
            if (dx * dx + dz * dz <= radius * radius) {
                std::memcpy(out, pt, 3 * sizeof(float));
                return true;
            }
        }
        return false;
    }
    std::memcpy(out, pt, 3 * sizeof(float));
    return true;
}

int walk(Nav& n, const float* start, const float* goal, const float* ext, float* out) {
    if (!fin3(start) || !fin3(goal) || !extentsOk(ext) || !out) return kBadArg;
    std::lock_guard<std::mutex> lk(n.mu);
    if (!n.mesh || !n.query) return kNotReady;
    dtQueryFilter filter;
    applyCosts(n.costs, filter);
    dtPolyRef sref = 0;
    float sp[3] = {0, 0, 0};
    n.query->findNearestPoly(start, ext, &filter, &sref, sp);
    if (!sref) return kStartOff;
    dtPolyRef path[64];
    dtRaycastHit hit;
    std::memset(&hit, 0, sizeof(hit));
    hit.path = path;
    hit.maxPath = 64;
    if (dtStatusFailed(n.query->raycast(sref, sp, goal, &filter, 0, &hit))) return kNoPath;
    float p[3];
    const bool reached = hit.t >= FLT_MAX * 0.5f;
    if (reached) {
        p[0] = goal[0]; p[1] = goal[1]; p[2] = goal[2];
    } else {
        p[0] = sp[0] + (goal[0] - sp[0]) * hit.t;
        p[1] = sp[1] + (goal[1] - sp[1]) * hit.t;
        p[2] = sp[2] + (goal[2] - sp[2]) * hit.t;
    }
    // put the end point on the ground of the last polygon the walk touched
    if (hit.pathCount > 0) {
        float on[3];
        if (!dtStatusFailed(n.query->closestPointOnPoly(path[hit.pathCount - 1], p, on, nullptr))) {
            p[0] = on[0]; p[1] = on[1]; p[2] = on[2];
        }
    }
    out[0] = reached ? 1.f : 0.f;
    out[1] = p[0];
    out[2] = p[1];
    out[3] = p[2];
    return kOk;
}

void stats(Nav& n, int* out) {
    std::lock_guard<std::mutex> lk(n.mu);
    out[0] = n.meshTiles;
    out[1] = n.meshPolys;
    out[2] = static_cast<int>(n.verts.size() / 3);
    out[3] = static_cast<int>(n.tris.size() / 3);
    out[4] = static_cast<int>(n.meshBytes / 1024);
}

}  // namespace kbn
