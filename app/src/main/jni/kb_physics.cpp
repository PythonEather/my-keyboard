// See kb_physics.h. Built together with jolt/Jolt (Android.mk, module materialboard_jolt).
#include <Jolt/Jolt.h>
#include <Jolt/RegisterTypes.h>
#include <Jolt/Core/Factory.h>
#include <Jolt/Core/TempAllocator.h>
#include <Jolt/Core/JobSystemSingleThreaded.h>
#include <Jolt/Physics/PhysicsSettings.h>
#include <Jolt/Physics/PhysicsSystem.h>
#include <Jolt/Physics/Body/BodyCreationSettings.h>
#include <Jolt/Physics/Body/BodyLock.h>
#include <Jolt/Physics/Collision/BroadPhase/BroadPhaseLayer.h>
#include <Jolt/Physics/Collision/ContactListener.h>
#include <Jolt/Physics/Collision/RayCast.h>
#include <Jolt/Physics/Collision/CastResult.h>
#include <Jolt/Physics/Collision/Shape/BoxShape.h>
#include <Jolt/Physics/Collision/Shape/SphereShape.h>
#include <Jolt/Physics/Collision/Shape/CapsuleShape.h>
#include <Jolt/Physics/Collision/Shape/CylinderShape.h>
#include <Jolt/Physics/Collision/Shape/MeshShape.h>
#include <Jolt/Physics/Collision/Shape/StaticCompoundShape.h>
#include <Jolt/Physics/Collision/Shape/RotatedTranslatedShape.h>
#include <Jolt/Physics/Character/CharacterVirtual.h>

#include <cmath>
#include <cstring>
#include <memory>
#include <mutex>
#include <vector>

#include "kb_physics.h"
#include "kb_worker.h"

using namespace JPH;
using namespace JPH::literals;

namespace kbp {
namespace {

namespace Layers {
static constexpr ObjectLayer kStatic = 0;
static constexpr ObjectLayer kMoving = 1;
static constexpr ObjectLayer kCount = 2;
}  // namespace Layers

namespace BPLayers {
static constexpr BroadPhaseLayer kStatic(0);
static constexpr BroadPhaseLayer kMoving(1);
static constexpr uint kCount = 2;
}  // namespace BPLayers

class BPLayerMap final : public BroadPhaseLayerInterface {
public:
    uint GetNumBroadPhaseLayers() const override { return BPLayers::kCount; }
    BroadPhaseLayer GetBroadPhaseLayer(ObjectLayer l) const override {
        return l == Layers::kStatic ? BPLayers::kStatic : BPLayers::kMoving;
    }
#if defined(JPH_EXTERNAL_PROFILE) || defined(JPH_PROFILE_ENABLED)
    const char* GetBroadPhaseLayerName(BroadPhaseLayer l) const override { return l == BPLayers::kStatic ? "static" : "moving"; }
#endif
};

class ObjVsBP final : public ObjectVsBroadPhaseLayerFilter {
public:
    bool ShouldCollide(ObjectLayer a, BroadPhaseLayer b) const override {
        return a == Layers::kStatic ? b == BPLayers::kMoving : true;
    }
};

class ObjPair final : public ObjectLayerPairFilter {
public:
    bool ShouldCollide(ObjectLayer a, ObjectLayer b) const override {
        return a == Layers::kStatic ? b == Layers::kMoving : true;
    }
};

// Scratch block of one world, in bytes. A step of a few hundred bodies stays inside it; a larger step spills to malloc.
constexpr uint kTempBlockBytes = 2u * 1024u * 1024u;

std::once_flag gInit;
void initJolt() {
    std::call_once(gInit, [] {
        RegisterDefaultAllocator();
        Factory::sInstance = new Factory();
        RegisterTypes();
    });
}

bool fin(float v) { return std::isfinite(v) && std::fabs(v) <= Limits::kMaxCoord; }
bool fin3(float a, float b, float c) { return fin(a) && fin(b) && fin(c); }
bool size(float v) { return std::isfinite(v) && v > 0.005f && v <= Limits::kMaxSize; }

// Euler degrees in the order the 3D scene uses (Mat4.rotation: Ry * Rx * Rz) -> quaternion
Quat eulerQuat(float xDeg, float yDeg, float zDeg) {
    const float k = 0.017453292519943295f;
    Quat qx = Quat::sRotation(Vec3::sAxisX(), xDeg * k);
    Quat qy = Quat::sRotation(Vec3::sAxisY(), yDeg * k);
    Quat qz = Quat::sRotation(Vec3::sAxisZ(), zDeg * k);
    return (qy * qx * qz).Normalized();
}

// 12.1.0 alpha 28: a triangle mesh that is being built on the worker thread (see World::addMesh). The worker only reads verts and
// tris and writes shape and ok; the World reads them after wait(ticket).
struct MeshJob {
    VertexList verts;
    IndexedTriangleList tris;
    float friction = 0.6f, restitution = 0.f;
    ShapeRefC shape;
    bool ok = false;
    Worker::Ref ticket;
};

// kPending: a mesh whose id has been given out but whose body is not made yet (finish() makes it)
enum Kind : uint8_t { kFree = 0, kBody = 1, kChar = 2, kPending = 3 };

struct Slot {
    Kind kind = kFree;
    uint16_t gen = 1;
    BodyID body;
    // characters
    std::unique_ptr<CharacterVirtual> ch;
    float wantX = 0, wantZ = 0, jump = 0, vy = 0, stepUp = 0.4f;
    bool onGround = false;
    std::shared_ptr<MeshJob> job;  // kPending only
};

struct Contact { int a, b; float x, y, z; };

}  // namespace

class World final : public ContactListener {
public:
    World(int maxBodies, Vec3 g) : cap_(maxBodies), slots_(maxBodies) {
        initJolt();
        // 12.1.0 alpha 15: one block taken once, instead of a malloc and a free for every step's scratch memory. The plain
        // TempAllocatorImpl aborts the whole process when the block is full; this one asks malloc for what does not fit, so a big
        // pile of bodies is slower for that step but never a crash. The block is only touched as far as a step really uses it.
        temp_ = std::make_unique<TempAllocatorImplWithMallocFallback>(kTempBlockBytes);
        jobs_ = std::make_unique<JobSystemSingleThreaded>(cMaxPhysicsJobs);
        sys_.Init(maxBodies, 0, 16384, 8192, bpMap_, objVsBp_, objPair_);
        sys_.SetGravity(g);
        sys_.SetContactListener(this);
    }
    ~World() {
        sys_.SetContactListener(nullptr);
        BodyInterface& bi = sys_.GetBodyInterface();
        for (Slot& s : slots_) {
            if (s.kind == kChar) s.ch.reset();
            else if (s.kind == kBody && !s.body.IsInvalid()) { bi.RemoveBody(s.body); bi.DestroyBody(s.body); }
        }
    }

    // ids: low 16 bits the slot, high 15 bits the generation, so an id of a removed object never hits a new one
    int idOf(int slot) const { return (int)(((uint32_t)slots_[slot].gen << 16) | (uint32_t)slot); }
    Slot* get(int id, Kind want) {
        if (id < 0) return nullptr;
        int slot = id & 0xFFFF;
        if (slot >= cap_) return nullptr;
        Slot& s = slots_[slot];
        if (s.kind == kPending && (int)s.gen == (id >> 16)) finish(slot);
        if (s.kind != want || (int)s.gen != (id >> 16)) return nullptr;
        return &s;
    }
    Slot* getAny(int id) {
        if (id < 0) return nullptr;
        int slot = id & 0xFFFF;
        if (slot >= cap_) return nullptr;
        Slot& s = slots_[slot];
        if (s.kind == kPending && (int)s.gen == (id >> 16)) finish(slot);
        if (s.kind == kFree || (int)s.gen != (id >> 16)) return nullptr;
        return &s;
    }
    int allocSlot() {
        for (int n = 0; n < cap_; n++) {
            int i = (next_ + n) % cap_;
            if (slots_[i].kind == kFree) { next_ = i + 1; return i; }
        }
        return -1;
    }
    void freeSlot(Slot& s) {
        s.kind = kFree;
        s.body = BodyID();
        s.ch.reset();
        s.gen = (uint16_t)((s.gen + 1) & 0x7FFF);
        if (s.gen == 0) s.gen = 1;
        bodies_--;
    }

    int addStatic(const ShapeRefC& shape, float friction, float restitution) {
        int slot = allocSlot();
        if (slot < 0) return -1;
        return attachStatic(slot, shape, friction, restitution);
    }

    // makes the static body of [shape] in the free slot [slot] (the slot of a pending mesh is made free by finish() first)
    int attachStatic(int slot, const ShapeRefC& shape, float friction, float restitution) {
        if (slot < 0 || shape == nullptr) return -1;
        BodyCreationSettings bs(shape, RVec3::sZero(), Quat::sIdentity(), EMotionType::Static, Layers::kStatic);
        bs.mFriction = friction;
        bs.mRestitution = restitution;
        BodyInterface& bi = sys_.GetBodyInterface();
        Body* b = bi.CreateBody(bs);
        if (!b) return -1;
        bi.AddBody(b->GetID(), EActivation::DontActivate);
        Slot& s = slots_[slot];
        s.kind = kBody; s.body = b->GetID(); bodies_++;
        int id = idOf(slot);
        bi.SetUserData(s.body, (uint64)id);
        dirty_ = true;
        return id;
    }

    int addBoxes(const float* d, int n, float friction, float restitution) {
        if (!d || n < 1 || n > Limits::kMaxBoxes) return -1;
        StaticCompoundShapeSettings cs;
        Ref<Shape> single;
        for (int i = 0; i < n; i++) {
            const float* b = d + i * 9;
            for (int k = 0; k < 9; k++) if (!fin(b[k])) return -1;
            if (!size(b[3]) || !size(b[4]) || !size(b[5])) return -1;
            Vec3 half(b[3], b[4], b[5]);
            BoxShapeSettings bs(half, std::min(cDefaultConvexRadius, half.ReduceMin()));
            ShapeSettings::ShapeResult r = bs.Create();
            if (r.HasError()) return -1;
            Quat q = eulerQuat(b[6], b[7], b[8]);
            if (n == 1) {
                RotatedTranslatedShapeSettings rt(Vec3(b[0], b[1], b[2]), q, r.Get());
                ShapeSettings::ShapeResult rr = rt.Create();
                if (rr.HasError()) return -1;
                single = rr.Get();
            } else {
                cs.AddShape(Vec3(b[0], b[1], b[2]), q, r.Get());
            }
        }
        if (n == 1) return addStatic(single, friction, restitution);
        ShapeSettings::ShapeResult r = cs.Create();
        if (r.HasError()) return -1;
        return addStatic(r.Get(), friction, restitution);
    }

    int addMesh(const float* v, int nv, const int* idx, int nt, float friction, float restitution) {
        if (!v || !idx || nv < 3 || nt < 1 || nv > Limits::kMaxVerts || nt > Limits::kMaxTris) return -1;
        auto job = std::make_shared<MeshJob>();
        job->verts.reserve(nv);
        for (int i = 0; i < nv; i++) {
            if (!fin3(v[i * 3], v[i * 3 + 1], v[i * 3 + 2])) return -1;
            job->verts.push_back(Float3(v[i * 3], v[i * 3 + 1], v[i * 3 + 2]));
        }
        job->tris.reserve(nt);
        for (int i = 0; i < nt; i++) {
            int a = idx[i * 3], b = idx[i * 3 + 1], c = idx[i * 3 + 2];
            if (a < 0 || b < 0 || c < 0 || a >= nv || b >= nv || c >= nv) return -1;
            if (a == b || b == c || a == c) continue;  // a flat triangle would be rejected by Jolt
            job->tris.push_back(IndexedTriangle((uint32)a, (uint32)b, (uint32)c));
        }
        if (job->tris.empty()) return -1;
        // a mesh without one usable triangle is refused here, at once and with no id, in both modes (Jolt's own test: a triangle with no area)
        bool usable = false;
        for (const IndexedTriangle& t : job->tris) {
            if (!t.IsDegenerate(job->verts)) { usable = true; break; }
        }
        if (!usable) return -1;
        job->friction = friction;
        job->restitution = restitution;
        if (!background_) {
            MeshShapeSettings ms(job->verts, job->tris);
            ShapeSettings::ShapeResult r = ms.Create();
            if (r.HasError()) return -1;
            return addStatic(r.Get(), friction, restitution);
        }
        // 12.1.0 alpha 28: building the mesh (Jolt's search tree) took 300 ms for a big terrain on a Redmi 9C, all of it inside the
        // plugin's call. The slot and the id are made now and the tree is built on the worker thread; step(), raycast() and every
        // call that uses the id wait for it first (finish), so the world a plugin sees is the same as when the mesh is built here.
        int slot = allocSlot();
        if (slot < 0) return -1;
        MeshJob* j = job.get();
        job->ticket = worker_.post([j] {
            MeshShapeSettings ms(j->verts, j->tris);
            ShapeSettings::ShapeResult r = ms.Create();
            if (!r.HasError()) {
                j->shape = r.Get();
                j->ok = true;
            }
        });
        Slot& s = slots_[slot];
        s.kind = kPending;
        s.job = std::move(job);
        bodies_++;
        pending_++;
        return idOf(slot);
    }

    int addBody(int shape, float a, float b, float c, int motion, const float* pos, const float* rot, const float* p) {
        if (!pos || !rot || !p) return -1;
        if (!fin3(pos[0], pos[1], pos[2]) || !fin3(rot[0], rot[1], rot[2])) return -1;
        if (motion < 0 || motion > 2) return -1;
        Ref<Shape> sh;
        switch (shape) {
            case kBox: {
                if (!size(a) || !size(b) || !size(c)) return -1;
                Vec3 half(a, b, c);
                BoxShapeSettings s(half, std::min(cDefaultConvexRadius, half.ReduceMin()));
                auto r = s.Create(); if (r.HasError()) return -1; sh = r.Get(); break;
            }
            case kSphere: {
                if (!size(a)) return -1;
                SphereShapeSettings s(a);
                auto r = s.Create(); if (r.HasError()) return -1; sh = r.Get(); break;
            }
            case kCapsule: {
                if (!size(a) || !size(b)) return -1;
                CapsuleShapeSettings s(a, b);
                auto r = s.Create(); if (r.HasError()) return -1; sh = r.Get(); break;
            }
            case kCylinder: {
                if (!size(a) || !size(b)) return -1;
                CylinderShapeSettings s(a, b, std::min(cDefaultConvexRadius, std::min(a, b)));
                auto r = s.Create(); if (r.HasError()) return -1; sh = r.Get(); break;
            }
            default: return -1;
        }
        float friction = std::isfinite(p[0]) ? std::fmin(std::fmax(p[0], 0.f), 10.f) : 0.5f;
        float rest = std::isfinite(p[1]) ? std::fmin(std::fmax(p[1], 0.f), 1.f) : 0.f;
        float mass = std::isfinite(p[2]) ? p[2] : 0.f;
        float lin = std::isfinite(p[3]) ? std::fmin(std::fmax(p[3], 0.f), 100.f) : 0.05f;
        float ang = std::isfinite(p[4]) ? std::fmin(std::fmax(p[4], 0.f), 100.f) : 0.05f;
        float gf = std::isfinite(p[6]) ? std::fmin(std::fmax(p[6], -10.f), 10.f) : 1.f;
        int slot = allocSlot();
        if (slot < 0) return -1;
        EMotionType mt = motion == kStatic ? EMotionType::Static : motion == kKinematic ? EMotionType::Kinematic : EMotionType::Dynamic;
        BodyCreationSettings bs(sh, RVec3(pos[0], pos[1], pos[2]), eulerQuat(rot[0], rot[1], rot[2]), mt,
                                mt == EMotionType::Static ? Layers::kStatic : Layers::kMoving);
        bs.mFriction = friction;
        bs.mRestitution = rest;
        bs.mLinearDamping = lin;
        bs.mAngularDamping = ang;
        bs.mGravityFactor = gf;
        bs.mIsSensor = p[5] > 0.5f;
        if (mass > 0.f && mass < 1.0e7f && mt == EMotionType::Dynamic) {
            bs.mOverrideMassProperties = EOverrideMassProperties::CalculateInertia;
            bs.mMassPropertiesOverride.mMass = mass;
        }
        BodyInterface& bi = sys_.GetBodyInterface();
        Body* body = bi.CreateBody(bs);
        if (!body) return -1;
        bi.AddBody(body->GetID(), mt == EMotionType::Static ? EActivation::DontActivate : EActivation::Activate);
        Slot& s = slots_[slot];
        s.kind = kBody; s.body = body->GetID(); bodies_++;
        int id = idOf(slot);
        bi.SetUserData(s.body, (uint64)id);
        if (mt == EMotionType::Static) dirty_ = true;
        return id;
    }

    int addCharacter(float radius, float height, const float* pos, float slopeDeg, float stepH) {
        if (!pos || !fin3(pos[0], pos[1], pos[2]) || !size(radius) || !size(height)) return -1;
        if (height < radius * 2.0f + 0.02f) height = radius * 2.0f + 0.02f;
        float cyl = 0.5f * (height - 2.0f * radius);  // half height of the cylinder part
        int slot = allocSlot();
        if (slot < 0) return -1;
        ShapeRefC shape = RotatedTranslatedShapeSettings(Vec3(0, 0.5f * height, 0), Quat::sIdentity(), new CapsuleShape(cyl, radius)).Create().Get();
        CharacterVirtualSettings cs;
        cs.mShape = shape;
        cs.mUp = Vec3::sAxisY();
        cs.mSupportingVolume = Plane(Vec3::sAxisY(), -radius);
        cs.mMaxSlopeAngle = DegreesToRadians(std::fmin(std::fmax(slopeDeg, 5.f), 85.f));
        cs.mMass = 70.0f;
        cs.mInnerBodyShape = shape;       // the character is a body for raycasts and triggers too
        cs.mInnerBodyLayer = Layers::kMoving;
        auto ch = std::make_unique<CharacterVirtual>(&cs, RVec3(pos[0], pos[1], pos[2]), Quat::sIdentity(), 0, &sys_);
        Slot& s = slots_[slot];
        s.kind = kChar; s.ch = std::move(ch); bodies_++;
        s.wantX = s.wantZ = s.jump = s.vy = 0; s.onGround = false;
        s.stepUp = std::fmin(std::fmax(stepH, 0.f), 2.f);
        int id = idOf(slot);
        BodyID inner = s.ch->GetInnerBodyID();
        if (!inner.IsInvalid()) sys_.GetBodyInterface().SetUserData(inner, (uint64)id);
        return id;
    }

    bool remove(int id) {
        Slot* s = getAny(id);
        if (!s) return false;
        if (s->kind == kBody) {
            BodyInterface& bi = sys_.GetBodyInterface();
            bi.RemoveBody(s->body);
            bi.DestroyBody(s->body);
        }
        freeSlot(*s);
        return true;
    }

    bool characterMove(int id, float vx, float vz, float jump) {
        Slot* s = get(id, kChar);
        if (!s || !fin(vx) || !fin(vz) || !fin(jump)) return false;
        s->wantX = vx; s->wantZ = vz; s->jump = jump > 0 ? std::fmin(jump, 100.f) : 0;
        return true;
    }
    bool characterState(int id, float* o) {
        Slot* s = get(id, kChar);
        if (!s || !o) return false;
        RVec3 p = s->ch->GetPosition();
        Vec3 v = s->ch->GetLinearVelocity();
        o[0] = (float)p.GetX(); o[1] = (float)p.GetY(); o[2] = (float)p.GetZ();
        o[3] = v.GetX(); o[4] = v.GetY(); o[5] = v.GetZ();
        auto gs = s->ch->GetGroundState();
        o[6] = gs == CharacterBase::EGroundState::OnGround ? 1.f : gs == CharacterBase::EGroundState::OnSteepGround ? 2.f : 0.f;
        return true;
    }
    bool teleport(int id, float x, float y, float z) {
        if (!fin3(x, y, z)) return false;
        Slot* s = getAny(id);
        if (!s) return false;
        if (s->kind == kChar) { s->ch->SetPosition(RVec3(x, y, z)); s->vy = 0; return true; }
        sys_.GetBodyInterface().SetPosition(s->body, RVec3(x, y, z), EActivation::Activate);
        return true;
    }
    bool setVelocity(int id, float x, float y, float z) {
        Slot* s = get(id, kBody);
        if (!s || !fin3(x, y, z)) return false;
        sys_.GetBodyInterface().SetLinearVelocity(s->body, Vec3(x, y, z));
        return true;
    }
    bool getVelocity(int id, float* o) {
        Slot* s = get(id, kBody);
        if (!s || !o) return false;
        Vec3 v = sys_.GetBodyInterface().GetLinearVelocity(s->body);
        o[0] = v.GetX(); o[1] = v.GetY(); o[2] = v.GetZ();
        return true;
    }
    bool impulse(int id, float x, float y, float z) {
        Slot* s = get(id, kBody);
        if (!s || !fin3(x, y, z)) return false;
        BodyInterface& bi = sys_.GetBodyInterface();
        if (bi.GetMotionType(s->body) != EMotionType::Dynamic) return false;
        bi.AddImpulse(s->body, Vec3(x, y, z));
        return true;
    }
    bool moveKinematic(int id, const float* pos, const float* rot, float dt) {
        Slot* s = get(id, kBody);
        if (!s || !pos || !rot || !fin3(pos[0], pos[1], pos[2]) || !fin3(rot[0], rot[1], rot[2])) return false;
        if (!std::isfinite(dt) || dt <= 0.f) return false;
        BodyInterface& bi = sys_.GetBodyInterface();
        if (bi.GetMotionType(s->body) != EMotionType::Kinematic) return false;
        bi.MoveKinematic(s->body, RVec3(pos[0], pos[1], pos[2]), eulerQuat(rot[0], rot[1], rot[2]), std::fmin(dt, 0.1f));
        return true;
    }
    void setBackground(bool on) { background_ = on; }
    void setSkipWait(bool on) { skipWait_ = on; }
    void setGravity(float x, float y, float z) {
        if (fin3(x, y, z)) { gravity_ = Vec3(x, y, z); sys_.SetGravity(gravity_); }
    }

    int step(float dt) {
        if (!std::isfinite(dt) || dt <= 0.f) return 0;
        if (pending_ > 0) {
            // 12.1.0 alpha 29: a report showed the first step waiting 320 ms for the mesh builder (PhysicsNative.step on the main thread).
            // With skipWait_ the step is not made while a mesh is still being built: it returns 0 steps and the time is not saved up,
            // so nothing falls through a floor that is not there yet. A ray cast, or any call that uses the mesh's id, still waits.
            if (skipWait_) {
                if (!settleReady()) return 0;
            } else {
                settleAll();
            }
        }
        if (dt > 0.25f) dt = 0.25f;
        if (dirty_) { sys_.OptimizeBroadPhase(); dirty_ = false; }
        acc_ += dt;
        int n = 0;
        while (acc_ >= Limits::kFixedStep && n < Limits::kMaxSubSteps) {
            stepOnce(Limits::kFixedStep);
            acc_ -= Limits::kFixedStep;
            n++;
        }
        if (acc_ > Limits::kFixedStep) acc_ = Limits::kFixedStep;  // drop what we could not catch up with
        return n;
    }

    int poses(const int* ids, int n, float* out) {
        if (!ids || !out || n < 0) return 0;
        int ok = 0;
        BodyInterface& bi = sys_.GetBodyInterface();
        for (int i = 0; i < n; i++) {
            float* o = out + i * 7;
            Slot* s = getAny(ids[i]);
            if (!s) { std::memset(o, 0, 7 * sizeof(float)); continue; }
            if (s->kind == kChar) {
                RVec3 p = s->ch->GetPosition();
                o[0] = (float)p.GetX(); o[1] = (float)p.GetY(); o[2] = (float)p.GetZ();
                o[3] = o[4] = o[5] = 0; o[6] = 1;
            } else {
                RVec3 p; Quat q;
                bi.GetPositionAndRotation(s->body, p, q);
                o[0] = (float)p.GetX(); o[1] = (float)p.GetY(); o[2] = (float)p.GetZ();
                o[3] = q.GetX(); o[4] = q.GetY(); o[5] = q.GetZ(); o[6] = q.GetW();
            }
            ok++;
        }
        return ok;
    }

    int raycast(const float* o, const float* d, float maxDist, float* out) {
        if (!o || !d || !out || !fin3(o[0], o[1], o[2]) || !fin3(d[0], d[1], d[2])) return -1;
        if (!std::isfinite(maxDist) || maxDist <= 0.f) return -1;
        settleAll();
        Vec3 dir(d[0], d[1], d[2]);
        float len = dir.Length();
        if (len < 1.0e-6f) return -1;
        dir = dir / len;
        maxDist = std::fmin(maxDist, Limits::kMaxCoord);
        RRayCast ray(RVec3(o[0], o[1], o[2]), dir * maxDist);
        RayCastResult hit;
        if (!sys_.GetNarrowPhaseQuery().CastRay(ray, hit)) return -1;
        RVec3 point = ray.GetPointOnRay(hit.mFraction);
        Vec3 normal = Vec3::sAxisY();
        {
            BodyLockRead lock(sys_.GetBodyLockInterface(), hit.mBodyID);
            if (lock.Succeeded()) normal = lock.GetBody().GetWorldSpaceSurfaceNormal(hit.mSubShapeID2, point);
        }
        out[0] = hit.mFraction * maxDist;
        out[1] = normal.GetX(); out[2] = normal.GetY(); out[3] = normal.GetZ();
        out[4] = (float)point.GetX(); out[5] = (float)point.GetY(); out[6] = (float)point.GetZ();
        return (int)sys_.GetBodyInterface().GetUserData(hit.mBodyID);
    }

    int drainContacts(int* ids, float* pts, int max) {
        int n = std::min<int>((int)contacts_.size(), max);
        for (int i = 0; i < n; i++) {
            ids[i * 2] = contacts_[i].a; ids[i * 2 + 1] = contacts_[i].b;
            pts[i * 3] = contacts_[i].x; pts[i * 3 + 1] = contacts_[i].y; pts[i * 3 + 2] = contacts_[i].z;
        }
        contacts_.clear();
        return n;
    }

    void stats(int* o) {
        int chars = 0;
        for (Slot& s : slots_) if (s.kind == kChar) chars++;
        o[0] = bodies_ - chars; o[1] = chars; o[2] = (int)sys_.GetNumActiveBodies(EBodyType::RigidBody);
    }

    // ContactListener (called inside PhysicsSystem::Update, same thread)
    void OnContactAdded(const Body& a, const Body& b, const ContactManifold& m, ContactSettings&) override {
        if ((int)contacts_.size() >= Limits::kMaxContacts) return;
        RVec3 p = m.GetWorldSpaceContactPointOn1(0);
        contacts_.push_back({(int)a.GetUserData(), (int)b.GetUserData(), (float)p.GetX(), (float)p.GetY(), (float)p.GetZ()});
    }

private:
    // waits for the pending mesh of [slot] and makes its body; a mesh the engine refuses leaves a dead id (like a removed object)
    void finish(int slot) {
        Slot& s = slots_[slot];
        if (s.kind != kPending) return;
        std::shared_ptr<MeshJob> job = std::move(s.job);
        s.job.reset();
        pending_--;
        Worker::wait(job->ticket);
        if (job->ok && job->shape != nullptr) {
            s.kind = kFree;
            bodies_--;  // attachStatic counts it again
            if (attachStatic(slot, job->shape, job->friction, job->restitution) >= 0) return;
            s.gen = (uint16_t)((s.gen + 1) & 0x7FFF);
            if (s.gen == 0) s.gen = 1;
            return;
        }
        freeSlot(s);
    }
    void settleAll() {
        if (pending_ == 0) return;
        for (int i = 0; i < cap_; i++) if (slots_[i].kind == kPending) finish(i);
    }
    // makes the bodies of the meshes the worker has already built, without waiting for the others; true when no mesh is pending any more
    bool settleReady() {
        if (pending_ == 0) return true;
        for (int i = 0; i < cap_; i++) {
            Slot& s = slots_[i];
            if (s.kind == kPending && s.job && Worker::isDone(s.job->ticket)) finish(i);
        }
        return pending_ == 0;
    }

    void stepOnce(float dt) {
        // characters first: they read the world as it was, then the bodies move
        for (Slot& s : slots_) {
            if (s.kind != kChar) continue;
            CharacterVirtual& c = *s.ch;
            bool ground = c.GetGroundState() == CharacterBase::EGroundState::OnGround;
            Vec3 gv = ground ? c.GetGroundVelocity() : Vec3::sZero();
            if (ground && s.jump > 0) s.vy = s.jump;
            else if (ground && s.vy < 0) s.vy = 0;
            else s.vy += gravity_.GetY() * dt;
            if (s.vy < -80.f) s.vy = -80.f;
            Vec3 v(s.wantX + gv.GetX(), s.vy + (s.vy <= 0 ? gv.GetY() : 0), s.wantZ + gv.GetZ());
            c.SetLinearVelocity(v);
            CharacterVirtual::ExtendedUpdateSettings us;
            us.mStickToFloorStepDown = Vec3(0, -0.5f, 0);
            us.mWalkStairsStepUp = Vec3(0, s.stepUp, 0);
            c.ExtendedUpdate(dt, gravity_, us,
                             sys_.GetDefaultBroadPhaseLayerFilter(Layers::kMoving),
                             sys_.GetDefaultLayerFilter(Layers::kMoving),
                             {}, {}, *temp_);
            s.onGround = c.GetGroundState() == CharacterBase::EGroundState::OnGround;
        }
        sys_.Update(dt, 1, temp_.get(), jobs_.get());
    }

    int cap_;
    std::vector<Slot> slots_;
    int next_ = 0, bodies_ = 0;
    int pending_ = 0;          // meshes whose body is not made yet (kPending slots)
    bool background_ = false;  // addMesh builds on the worker thread (setBackground)
    bool skipWait_ = false;    // step() makes no step while a mesh is pending instead of waiting for it (setSkipWait)
    bool dirty_ = false;
    float acc_ = 0.f;
    Vec3 gravity_ = Vec3(0, -9.81f, 0);
    std::vector<Contact> contacts_;
    BPLayerMap bpMap_;
    ObjVsBP objVsBp_;
    ObjPair objPair_;
    std::unique_ptr<TempAllocatorImplWithMallocFallback> temp_;
    std::unique_ptr<JobSystemSingleThreaded> jobs_;
    PhysicsSystem sys_;
    Worker worker_;  // last member: it is stopped (and joined) first, while the slots its jobs live in still exist
};


// ---- the flat API of kb_physics.h -------------------------------------------------------------

World* create(int maxBodies, float gx, float gy, float gz) {
    if (maxBodies < 16) maxBodies = 16;
    if (maxBodies > Limits::kMaxBodies) maxBodies = Limits::kMaxBodies;
    if (!fin3(gx, gy, gz)) return nullptr;
    return new World(maxBodies, Vec3(gx, gy, gz));
}
void destroy(World* w) { delete w; }
void setGravity(World* w, float x, float y, float z) { if (w) w->setGravity(x, y, z); }
void setBackground(World* w, bool on) { if (w) w->setBackground(on); }
void setSkipWait(World* w, bool on) { if (w) w->setSkipWait(on); }
int addBoxes(World* w, const float* b, int n, float f, float r) { return w ? w->addBoxes(b, n, f, r) : -1; }
int addMesh(World* w, const float* v, int nv, const int* i, int nt, float f, float r) { return w ? w->addMesh(v, nv, i, nt, f, r) : -1; }
int addBody(World* w, int sh, float a, float b, float c, int m, const float* p, const float* r, const float* pr) {
    return w ? w->addBody(sh, a, b, c, m, p, r, pr) : -1;
}
int addCharacter(World* w, float r, float h, const float* p, float slope, float step) { return w ? w->addCharacter(r, h, p, slope, step) : -1; }
bool remove(World* w, int id) { return w && w->remove(id); }
bool characterMove(World* w, int id, float vx, float vz, float j) { return w && w->characterMove(id, vx, vz, j); }
bool characterState(World* w, int id, float* o) { return w && w->characterState(id, o); }
bool teleport(World* w, int id, float x, float y, float z) { return w && w->teleport(id, x, y, z); }
bool setVelocity(World* w, int id, float x, float y, float z) { return w && w->setVelocity(id, x, y, z); }
bool getVelocity(World* w, int id, float* o) { return w && w->getVelocity(id, o); }
bool impulse(World* w, int id, float x, float y, float z) { return w && w->impulse(id, x, y, z); }
bool moveKinematic(World* w, int id, const float* p, const float* r, float dt) { return w && w->moveKinematic(id, p, r, dt); }
int step(World* w, float dt) { return w ? w->step(dt) : 0; }
int poses(World* w, const int* ids, int n, float* out) { return w ? w->poses(ids, n, out) : 0; }
int raycast(World* w, const float* o, const float* d, float m, float* out) { return w ? w->raycast(o, d, m, out) : -1; }
int drainContacts(World* w, int* ids, float* pts, int max) { return w ? w->drainContacts(ids, pts, max) : 0; }
void stats(World* w, int* o) { if (w) w->stats(o); }

}  // namespace kbp
