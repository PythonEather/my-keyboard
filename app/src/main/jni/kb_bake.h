// kb_bake: a lightmap baker for mods (kb.bake). No JNI in this file, so it can be tested on a desktop.
// A Bake keeps what a mod added: flat rectangles that get a picture (surfaces), things that only block and bounce light (boxes and
// triangle meshes) and lights. start() traces light for every texel of every surface on a background thread, in tiles, with progress
// and cancel. The finished pictures come back as 8 bit RGB, the colour of the surface times the light that reaches it.
// Light: a sun or point light is lit by shadow rays (the same fall-off as the 3D scene), the bounces by paths that go on in random
// directions and end in a sky colour when they leave the scene. The same numbers always give the same picture, whatever the thread count.
#pragma once
#include <cstdint>
#include <memory>
#include <string>

namespace kbb {

struct Limits {
    static constexpr int kMaxSurfaces = 32;
    static constexpr int kMaxSide = 1024;             // texels along one side of a surface's picture
    static constexpr long long kMaxTexels = 1 << 20;  // all pictures of one bake together
    static constexpr int kMaxTris = 400000;           // surfaces, boxes and meshes together
    static constexpr int kMaxBoxes = 20000;
    static constexpr int kMaxLights = 8;
    static constexpr int kMaxSamples = 4096;
    static constexpr int kMaxBounces = 8;
    static constexpr int kMaxThreads = 8;
    static constexpr float kMaxCoord = 100000.f;
};

// What the mod chose when it made the bake.
struct Config {
    int samples = 64;           // paths for the bounced light of every texel (1 to 4096)
    int bounces = 2;            // 0 = only the light of the lights; 1 to 8 = that many bounces
    int threads = 0;            // 0 = all cores but one (1 to 8 otherwise)
    int smooth = 1;             // passes of a 3 x 3 blur on the bounced light only, which is the noisy part (0 to 4)
    float skyTop[3] = {0, 0, 0};      // light a path finds when it leaves the scene upwards
    float skyBottom[3] = {0, 0, 0};   // and downwards (in between: a mix by height, like the engine's gi)
    float ambient[3] = {0, 0, 0};     // flat light added to every texel, no shadow
    float exposure = 1.f;       // the picture is colour x light x exposure, cut at 1
};

struct Bake;
using Ref = std::shared_ptr<Bake>;

enum State { kEmpty = 0, kRunning = 1, kReady = 2, kFailed = 3, kCancelled = 4 };

// A new Bake. Values out of range are cut to the nearest allowed one.
Ref* create(const Config& c);
// The handle goes. A bake that is running stops at the next tile and frees the rest itself.
void destroy(Ref* r);

// Adding: a number from 0 on for a surface (its place in the list), 0 for the other kinds, -1 bad argument (not finite, out of range,
// a rectangle with no area), -2 a bake is running, -3 a limit was passed.
// A surface is the rectangle o + u s + v t (s and t from 0 to 1) and faces the way u x v points. Its picture is w x h texels; texel
// (0, 0) is at s = 0, t = 0. albedo is its colour, 0 to 1 for each of r, g, b.
int addSurface(Bake& b, const float* o, const float* u, const float* v, const float* albedo, int w, int h);
// count boxes of 9 floats: x y z (centre), half sizes x y z, rotation x y z in degrees (the order of the 3D scene: Y, then X, then Z).
int addBoxes(Bake& b, const float* d, int count, const float* albedo);
// A triangle mesh that blocks and bounces light: verts x y z, idx counting from 0, in threes. Doubles, as the script gives them.
int addMeshD(Bake& b, const double* verts, int nVerts, const double* idx, int nIdx, const float* albedo);
// type 0 = sun (vec is the way the light travels, no fall-off), type 1 = point light (vec is its position, range 0 = 1 / (1 + d^2)).
int addLight(Bake& b, int type, const float* vec, const float* color, float range);
// Forgets surfaces, boxes, meshes, lights and pictures. false while a bake runs.
bool clear(Bake& b);

// 0 started (or finished, when wait), -1 no surface to bake, -2 already running, -3 no thread.
int start(Ref& r, bool wait);
// Asks a running bake to stop at its next tile; the state then becomes kCancelled.
void cancel(Bake& b);

// state, tiles done, tiles in total, ms of the last finished bake (-1 none)
void status(Bake& b, int* state, int* tilesDone, int* tilesTotal, int* ms);
std::string error(Bake& b);

// Only when ready. The picture of surface i is w x h texels; copyPixels gives w * h * 3 bytes (r, g, b), the first row is t = 0 (the bottom).
bool surfaceSize(Bake& b, int i, int* w, int* h);
bool copyPixels(Bake& b, int i, uint8_t* out, int outLen);

// out[0] rays, [1] triangles, [2] BVH nodes, [3] threads used, [4] ms of the last bake, [5] surfaces
void stats(Bake& b, double* out);

}  // namespace kbb
