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
    // 12.2.0 beta 86
    static constexpr int kInfoFloats = 28;         // floats of bodyInfo(): see World::info
    static constexpr int kMaxConstraints = 1024;
    static constexpr int kMaxVehicles = 32;
    static constexpr int kMaxWheels = 16;
    static constexpr int kMaxRecent = 128;         // contacts kept for MCP, never drained by a script
    static constexpr int kVehicleStateFloats = 4 + 12 * 16;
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
// 12.3.0 beta 51: new shape or place for a static body, its id stays
bool replaceBoxes(World* w, int id, const float* boxes, int count);
bool replaceMesh(World* w, int id, const float* verts, int nVerts, const int* idx, int nTris);
bool poseStatic(World* w, int id, const float* data);   // position, size factors, turn
bool staticBounds(World* w, int id, float* out);        // centre, half sizes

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

// ---- 12.2.0 beta 86: the rest of Jolt for mods and for MCP ------------------------------------
// bodyInfo out (kInfoFloats): 0 kind (1 body, 2 character), 1 motion (0 static, 1 dynamic, 2 kinematic), 2 shape (0 box, 1 sphere, 2 capsule,
// 3 cylinder, 4 hull, 5 compound, 6 mesh, 7 other, 8 wrapped), 3 mass, 4-6 pos, 7-10 quat xyzw, 11-13 velocity, 14-16 angular velocity,
// 17 active, 18 sensor, 19 friction, 20 restitution, 21-23 half extents of the bounds, 24 linear damping, 25 angular damping, 26 gravity factor
bool bodyInfo(World* w, int id, float* out);
int snapshot(World* w, int* ids, float* out, int max);
// prop: 0 friction, 1 restitution, 2 linear damping, 3 angular damping, 4 gravity factor, 5 angular velocity, 6 force, 7 torque,
// 8 angular impulse, 9 activate (x>0.5) or sleep, 10 rotation (euler degrees), 11 allow sleeping, 12 max linear velocity,
// 13 max angular velocity, 14 sensor, 15 motion type (0 static, 1 dynamic, 2 kinematic)
bool setProp(World* w, int id, int prop, float x, float y, float z);
bool forceAt(World* w, int id, const float* f, const float* p, bool impulse);
// vals: 8 per contact: px, py, pz, nx, ny, nz, depth, approach speed
int drainContactsEx(World* w, int* ids, float* vals, int max);
int recentContacts(World* w, int* ids, float* vals, int max);
// out: 7 per hit: distance, nx, ny, nz, px, py, pz (nearest first)
int raycastAll(World* w, const float* origin, const float* dir, float maxDist, int* ids, float* out, int max);
int overlapSphere(World* w, float x, float y, float z, float r, int* ids, int max);
int addHull(World* w, const float* pts, int n, int motion, const float* pos, const float* rotDeg, const float* params);
int addCompound(World* w, const float* boxes, int n, int motion, const float* pos, const float* rotDeg, const float* params);
// type: 0 fixed, 1 point, 2 hinge, 3 slider, 4 distance, 5 cone, 6 swing-twist. p (16 floats): 0-2 point, 3-5 axis, 9 and 10 limits/angles,
// 11 friction (hinge, slider) or twist min, 12 twist max, 12-14 second point (distance), 15 flags (1 limits, 2 second point). b < 0 = the world
int addConstraint(World* w, int type, int a, int b, const float* p);
bool removeConstraint(World* w, int id);
// cmd: 0 enable (x>0.5), 1 motor off, 2 motor velocity x (hinge: radians per second, slider: metres per second)
bool constraintCmd(World* w, int id, int cmd, float x);
// meta: type, a, b, enabled. val: current angle (radians) of a hinge or position of a slider, else 0
bool constraintInfo(World* w, int id, int* meta4, float* val);
int listConstraints(World* w, int* ids, int* meta, float* vals, int max);
// wheels: 16 floats per wheel: 0-2 pos, 3 radius, 4 width, 5 suspension min, 6 suspension max, 7 spring frequency, 8 damping, 9 max steer (deg),
// 10 brake torque, 11 hand brake torque, 12 driven, 13 side (0 left, 1 right; tracked only). params: 0 engine torque, 1 max rpm, 2 gear ratio. kind: 0 wheeled, 1 tracked
int addVehicle(World* w, int bodyId, int kind, const float* wheels, int n, const float* params);
bool vehicleDrive(World* w, int id, float forward, float steer, float left, float right, float brake, float hand);
// out (kVehicleStateFloats): 0 rpm, 1 gear, 2 speed, 3 wheel count, then 12 floats per wheel: pos(3), quat(4), spin, steer, suspension length, contact, pad. Returns the wheel count or -1
int vehicleState(World* w, int id, float* out, int maxWheels);
bool removeVehicle(World* w, int id);
int listVehicles(World* w, int* ids, int* meta, int max);  // meta: kind, body id

}  // namespace kbp
