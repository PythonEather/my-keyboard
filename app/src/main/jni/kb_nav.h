// kb_nav: navigation meshes for mods (kb.nav) on top of Recast (building) and Detour (searching). No JNI in this file, so it can be
// tested on a desktop. A Nav keeps the walkable geometry a mod added, bakes it into a tiled navmesh on a worker thread, and answers
// path, nearest-point, random-point and line-of-walk queries. The old navmesh stays usable while a new bake runs.
#pragma once
#include <memory>
#include <string>
#include <vector>

namespace kbn {

struct Limits {
    static constexpr int kMaxVerts = 3000000;
    static constexpr int kMaxTris = 3000000;
    static constexpr int kMaxBoxes = 20000;
    static constexpr int kMaxTiles = 16384;      // 14 bits of the polygon reference
    static constexpr int kMaxGrid = 20000;       // cells along one side of the whole map
    static constexpr int kMaxPoints = 512;       // points of one path
    static constexpr float kMaxCoord = 100000.f;
};

// What the mod chose (all lengths in world units).
struct Config {
    float cell = 0.5f;           // cell size on the ground; smaller is more exact and slower to bake, uses more memory
    float cellHeight = 0.25f;    // cell size in height
    float radius = 0.4f;         // agent radius: the navmesh keeps this far from walls
    float height = 1.8f;         // agent height: lower space is not walkable
    float climb = 0.5f;          // highest step the agent can climb
    float slope = 50.f;          // steepest slope in degrees
    int tileSize = 64;           // tile edge in cells (16 to 256)
    int maxNodes = 4096;         // search nodes of one path query
    int minRegion = 8;           // regions smaller than this many cells are dropped (islands)
    int mergeRegion = 20;        // regions smaller than this are merged into a neighbour
    float edgeLen = 12.f;        // longest border edge, in world units (0 = no limit)
    float edgeError = 1.3f;      // how far a border may stray from the true edge, in cells
    bool detail = true;          // build the height detail mesh (points follow the ground more exactly)
};

struct Nav;
using Ref = std::shared_ptr<Nav>;

enum State { kEmpty = 0, kBaking = 1, kReady = 2, kFailed = 3 };

// Result codes of find / raycast
enum Result {
    kOk = 0,            // a whole path to the goal
    kPartial = 1,       // the goal cannot be reached: the path ends at the nearest point that can
    kNotReady = -1,     // no navmesh baked yet
    kStartOff = -2,     // the start is not near the navmesh
    kGoalOff = -3,      // the goal is not near the navmesh
    kNoPath = -4,       // no path found
    kBadArg = -5
};

// A new Nav. Values out of range are cut to the nearest allowed one.
Ref* create(const Config& c);
// The handle goes; a bake that is running stops at the next tile and frees the rest itself.
void destroy(Ref* r);

// Geometry: 0 on success, -1 bad argument (not finite, index out of range), -2 a bake is running, -3 a limit was passed.
int addMeshD(Nav& n, const double* verts, int nVerts, const double* idx, int nIdx);
int addMesh(Nav& n, const float* verts, int nVerts, const int* idx, int nTris);
// 9 numbers per box: centre, half sizes, rotation in degrees (the 3D scene's order: Ry * Rx * Rz).
int addBoxes(Nav& n, const float* data, int count);
// Solid boxes that agents cannot enter, 10 numbers each: four ground corners (x z, x z, x z, x z), lowest y, highest y.
// Returns like addMesh. A box lower than the climb height is stepped over.
int addBlockers(Nav& n, const float* data, int count);

// Drawn zones, records of: area, corner count (3 to 16), then x z of each corner. area 0 = blocked, 2 = mud, 3 = water, 4 = road.
int addAreas(Nav& n, const float* data, int len);
// Links (off-mesh connections), 9 numbers each: start x y z, end x y z, radius, area (5 jump, 6 ladder, 7 door), two way (0 or 1).
int addLinks(Nav& n, const float* data, int count);
// Path cost of each area, index = area id (1 ground ... 7 door). Used by every search from now on.
void setCosts(Nav& n, const float* costs, int count);
// Builds again only the tiles that touch the box, from the geometry the Nav holds now. Returns the tiles rebuilt,
// -1 no navmesh or no geometry, -2 a bake is running, -3 a tile failed, -4 the box is too big.
int rebake(Nav& n, float minx, float minz, float maxx, float maxz);

// The baked navmesh as bytes (empty when there is none), and back. load: 0 ok, -1 not a navmesh, -2 a bake is running.
std::vector<unsigned char> save(Nav& n);
int load(Nav& n, const unsigned char* data, size_t len);
// Every ground polygon of the navmesh: its corner count, its area, then x y z of each corner.
void polygons(Nav& n, std::vector<float>& out);

// Forgets the geometry (not the baked navmesh). False when a bake is running.
bool clear(Nav& n);
// 12.3.0 beta 51: only the triangles (blockers, areas and links stay)
bool clearShapes(Nav& n);

// Starts a bake: 0 started (or finished, when wait is true), -1 no geometry, -2 a bake is already running.
int bake(const Ref& r, bool wait);
// state, tiles done, tiles in total, ms the last bake took (-1 when none finished)
void status(Nav& n, int* state, int* done, int* total, int* ms);
std::string error(Nav& n);

// Queries (all positions x, y, z in world units; ext is the half size of the box that looks for the navmesh around a point).
// points gets up to maxPoints points (3 floats each), *count how many, *length the length of the path.
int find(Nav& n, const float* start, const float* goal, const float* ext, int maxPoints, float* points, int* count, float* length, unsigned char* kinds = nullptr);
bool nearest(Nav& n, const float* pos, const float* ext, float* out);
// radius <= 0: anywhere on the navmesh. A point near pos within radius otherwise.
bool randomPoint(Nav& n, const float* pos, float radius, const float* ext, float* out);
// Can the agent walk straight from start to goal? out: reached (1 or 0), then the point where the walk ends (3 numbers).
int walk(Nav& n, const float* start, const float* goal, const float* ext, float* out);

// tiles, polygons, geometry vertices, geometry triangles, navmesh memory in KB
void stats(Nav& n, int* out);

}  // namespace kbn
