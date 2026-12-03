// Physics for mods: a thin, checked layer over Jolt Physics (MIT, see jolt/LICENSE).
// Every id that comes from outside is validated here; nothing outside this file touches Jolt.
// One World is used from one thread at a time (the keyboard's script thread). The only other thread is the mesh builder of kb_worker.h (alpha 28), which touches nothing of the World but its own job.
#pragma once
#include <cstdint>

namespace kbp {

struct Limits {
    static constexpr int kMaxBodies = 4096;        // bodies + characters in one world
    static constexpr int kMaxBoxes = 2048;         // boxes in one static compound
    static constexpr int kMaxVerts = 200000;
    static constexpr int kMaxTris = 200000;
    static constexpr int kMaxContacts = 256;       // events kept between two drains
    static constexpr int kMaxSubSteps = 5;         // per step() call: slow frames never spiral
    static constexpr float kFixedStep = 1.0f / 60.0f;
    static constexpr float kMaxCoord = 100000.0f;
    static constexpr float kMaxSize = 10000.0f;
};

enum ShapeKind { kBox = 0, kSphere = 1, kCapsule = 2, kCylinder = 3 };
enum MotionKind { kStatic = 0, kDynamic = 1, kKinematic = 2 };

class World;
World* create(int maxBodies, float gx, float gy, float gz);
void destroy(World* w);

void setGravity(World* w, float x, float y, float z);
// 12.1.0 alpha 28: on = addMesh returns at once and a second thread builds the mesh. The first step(), raycast() or any call that
// uses the mesh's id waits for it, so what a plugin sees is the same. Off (the default of a new world) = built on the calling thread.
void setBackground(World* w, bool on);
void setSkipWait(World* w, bool on);   // 12.1.0 alpha 29: step() returns 0 while a background mesh is not built yet, instead of waiting
// scenery: all boxes become ONE static body. box = cx, cy, cz, hx, hy, hz, rotX, rotY, rotZ (degrees)
int addBoxes(World* w, const float* boxes, int count, float friction, float restitution);
int addMesh(World* w, const float* verts, int nVerts, const int* idx, int nTris, float friction, float restitution);
// shape sizes: box (hx,hy,hz), sphere (r), capsule (halfHeight, r), cylinder (halfHeight, r)
// params: friction, restitution, mass (0 = from size), linearDamping, angularDamping, sensor (0/1), gravityFactor
int addBody(World* w, int shape, float a, float b, float c, int motion, const float* pos, const float* rotDeg, const float* params);
int addCharacter(World* w, float radius, float height, const float* pos, float maxSlopeDeg, float stepHeight);
bool remove(World* w, int id);

bool characterMove(World* w, int id, float vx, float vz, float jumpSpeed);
// out: x, y, z, vx, vy, vz, ground (0 air, 1 ground, 2 too steep)
bool characterState(World* w, int id, float* out7);
bool teleport(World* w, int id, float x, float y, float z);

bool setVelocity(World* w, int id, float x, float y, float z);
bool getVelocity(World* w, int id, float* out3);
bool impulse(World* w, int id, float x, float y, float z);
bool moveKinematic(World* w, int id, const float* pos, const float* rotDeg, float dt);

int step(World* w, float dt);
// out: 7 floats per id: x, y, z, qx, qy, qz, qw; an unknown id gives all zeros (qw = 0)
int poses(World* w, const int* ids, int n, float* out);
// returns the id hit (or -1). out: distance, nx, ny, nz, px, py, pz
int raycast(World* w, const float* origin, const float* dir, float maxDist, float* out7);
// ids: 2 per contact (a, b), pts: 3 per contact. Returns how many were written
int drainContacts(World* w, int* ids, float* pts, int max);
void stats(World* w, int* out3);  // bodies, characters, active bodies

}  // namespace kbp
