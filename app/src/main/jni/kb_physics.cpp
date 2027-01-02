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
#include <Jolt/Physics/Collision/CollisionCollectorImpl.h>
#include <Jolt/Physics/Collision/CollideShape.h>
#include <Jolt/Physics/Collision/Shape/ConvexHullShape.h>
#include <Jolt/Physics/Collision/TransformedShape.h>
#include <Jolt/Physics/Constraints/FixedConstraint.h>
#include <Jolt/Physics/Constraints/PointConstraint.h>
#include <Jolt/Physics/Constraints/HingeConstraint.h>
#include <Jolt/Physics/Constraints/SliderConstraint.h>
#include <Jolt/Physics/Constraints/DistanceConstraint.h>
#include <Jolt/Physics/Constraints/ConeConstraint.h>
#include <Jolt/Physics/Constraints/SwingTwistConstraint.h>
#include <Jolt/Physics/Vehicle/VehicleConstraint.h>
#include <Jolt/Physics/Vehicle/WheeledVehicleController.h>
#include <Jolt/Physics/Vehicle/TrackedVehicleController.h>
#include <Jolt/Physics/Vehicle/VehicleCollisionTester.h>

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
    ShapeRefC first;               // static body the creator resized: its shape as the script made it
};

// 12.2.0 beta 86: a contact also keeps its normal (from body a to body b), the penetration depth and how fast the two bodies approach
struct Contact { int a, b; float x, y, z; float nx, ny, nz, depth, speed; };

struct ConSlot {
    Ref<Constraint> c;
    bool used = false;
    uint16_t gen = 1;
    int type = 0, a = -1, b = -1;
};
struct VehSlot {
    Ref<VehicleConstraint> vc;
    bool used = false;
    uint16_t gen = 1;
    int kind = 0, body = -1;
};

Vec3 pointVel(const Body& b, RVec3Arg p) { return b.IsStatic() ? Vec3::sZero() : b.GetPointVelocity(p); }
float clampf(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }

int shapeCode(const Shape* sh) {
    switch (sh->GetSubType()) {
        case EShapeSubType::Box: return 0;
        case EShapeSubType::Sphere: return 1;
        case EShapeSubType::Capsule: return 2;
        case EShapeSubType::Cylinder: return 3;
        case EShapeSubType::ConvexHull: return 4;
        case EShapeSubType::StaticCompound:
        case EShapeSubType::MutableCompound: return 5;
        case EShapeSubType::Mesh: return 6;
        case EShapeSubType::RotatedTranslated: return 8;
        default: return 7;
    }
}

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
        // 12.2.0 beta 86: vehicles and constraints leave the world before the bodies they hold are destroyed
        for (VehSlot& v : vehs_) if (v.used && v.vc != nullptr) { sys_.RemoveStepListener(v.vc.GetPtr()); sys_.RemoveConstraint(v.vc.GetPtr()); v.vc = nullptr; v.used = false; }
        for (ConSlot& c : cons_) if (c.used && c.c != nullptr) { sys_.RemoveConstraint(c.c.GetPtr()); c.c = nullptr; c.used = false; }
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
        s.first = nullptr;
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
        ShapeRefC shape = boxesShape(d, n);
        return shape == nullptr ? -1 : addStatic(shape, friction, restitution);
    }

    // 12.3.0 beta 51: a static body gets a new shape and keeps its id, so that scenery follows what the creator moved
    bool replaceShape(int id, const ShapeRefC& shape) {
        Slot* s = getAny(id);
        if (!s || s->kind != kBody || shape == nullptr) return false;
        BodyInterface& bi = sys_.GetBodyInterface();
        if (bi.GetMotionType(s->body) != EMotionType::Static) return false;
        AABox before = bi.GetTransformedShape(s->body).GetWorldSpaceBounds();
        bi.SetShape(s->body, shape.GetPtr(), false, EActivation::DontActivate);
        wake(before);
        wake(bi.GetTransformedShape(s->body).GetWorldSpaceBounds());
        dirty_ = true;
        return true;
    }

    // what rested on the old or rests in the new place is woken
    void wake(const AABox& box) {
        sys_.GetBodyInterface().ActivateBodiesInAABox(box, BroadPhaseLayerFilter(), ObjectLayerFilter());
    }

    bool replaceBoxes(int id, const float* d, int n) { return replaceShape(id, boxesShape(d, n)); }

    bool replaceMesh(int id, const float* v, int nv, const int* idx, int nt) {
        if (!v || !idx || nv < 3 || nt < 1 || nv > Limits::kMaxVerts || nt > Limits::kMaxTris) return false;
        VertexList verts;
        IndexedTriangleList tris;
        for (int i = 0; i < nv; i++) {
            if (!fin3(v[i * 3], v[i * 3 + 1], v[i * 3 + 2])) return false;
            verts.push_back(Float3(v[i * 3], v[i * 3 + 1], v[i * 3 + 2]));
        }
        for (int i = 0; i < nt; i++) {
            int a = idx[i * 3], b = idx[i * 3 + 1], c = idx[i * 3 + 2];
            if (a < 0 || b < 0 || c < 0 || a >= nv || b >= nv || c >= nv) return false;
            if (a == b || b == c || a == c) continue;
            tris.push_back(IndexedTriangle((uint32)a, (uint32)b, (uint32)c));
        }
        if (tris.empty()) return false;
        MeshShapeSettings ms(verts, tris);
        ShapeSettings::ShapeResult r = ms.Create();
        return !r.HasError() && replaceShape(id, r.Get().GetPtr());
    }

    // position, size factors and turn of a static body, always counted from the shape the script made
    bool poseStatic(int id, const float* d) {
        Slot* s = getAny(id);
        if (!s || s->kind != kBody || !d) return false;
        for (int k = 0; k < 9; k++) if (!fin(d[k])) return false;
        BodyInterface& bi = sys_.GetBodyInterface();
        if (bi.GetMotionType(s->body) != EMotionType::Static) return false;
        if (s->first == nullptr) s->first = bi.GetShape(s->body);
        ShapeRefC shape = s->first;
        Vec3 scale(d[3], d[4], d[5]);
        if (!scale.IsClose(Vec3::sReplicate(1.0f))) {
            shape = stretched(s->first, scale);
            if (shape == nullptr) return false;
        }
        wake(bi.GetTransformedShape(s->body).GetWorldSpaceBounds());
        bi.SetShape(s->body, shape.GetPtr(), false, EActivation::DontActivate);
        bi.SetPositionAndRotation(s->body, RVec3(d[0], d[1], d[2]), eulerQuat(d[6], d[7], d[8]), EActivation::DontActivate);
        wake(bi.GetTransformedShape(s->body).GetWorldSpaceBounds());
        dirty_ = true;
        return true;
    }

    // a shape stretched by any factors. Where Jolt cannot scale it (an uneven ball or capsule, a turned part), each part is
    // rebuilt as a solid hull of its stretched surface
    static ShapeRefC stretched(const Shape* sh, Vec3 scale) {
        if (sh->IsValidScale(scale)) {
            auto r = sh->ScaleShape(scale);
            if (!r.HasError()) return r.Get();
        }
        AllHitCollisionCollector<TransformedShapeCollector> parts;
        sh->CollectTransformedShapes(AABox::sBiggest(), sh->GetCenterOfMass(), Quat::sIdentity(), Vec3::sReplicate(1.0f), SubShapeIDCreator(), parts, ShapeFilter());
        StaticCompoundShapeSettings all;
        ShapeRefC only;
        int made = 0;
        for (const TransformedShape& part : parts.mHits) {
            const Shape* leaf = part.mShape.GetPtr();
            Vec3 at = Vec3(part.mShapePositionCOM);
            Quat turn = part.mShapeRotation;
            Array<Vec3> points;
            EShapeSubType type = leaf->GetSubType();
            if (type == EShapeSubType::Sphere || type == EShapeSubType::Capsule) {
                float radius, half = 0.0f;
                if (type == EShapeSubType::Sphere) radius = static_cast<const SphereShape*>(leaf)->GetRadius();
                else {
                    radius = static_cast<const CapsuleShape*>(leaf)->GetRadius();
                    half = static_cast<const CapsuleShape*>(leaf)->GetHalfHeightOfCylinder();
                }
                // 200 points spread evenly over a ball; a capsule is the same ball at both ends
                const int n = 200;
                for (int i = 0; i < n; i++) {
                    float y = 1.0f - 2.0f * (i + 0.5f) / n;
                    float ring = std::sqrt(std::max(0.0f, 1.0f - y * y));
                    float a = 2.399963f * i;
                    Vec3 p(std::cos(a) * ring * radius, y * radius, std::sin(a) * ring * radius);
                    if (half > 0.0f) p += Vec3(0, y >= 0 ? half : -half, 0);
                    points.push_back(at + turn * p);
                }
            } else {
                Shape::GetTrianglesContext ctx;
                leaf->GetTrianglesStart(ctx, AABox::sBiggest(), at, turn, Vec3::sReplicate(1.0f));
                Float3 tri[3 * Shape::cGetTrianglesMinTrianglesRequested];
                for (;;) {
                    int n = leaf->GetTrianglesNext(ctx, Shape::cGetTrianglesMinTrianglesRequested, tri);
                    if (n <= 0) break;
                    for (int i = 0; i < n * 3; i++) points.push_back(Vec3(tri[i]));
                }
            }
            for (Vec3& p : points) p *= scale;
            if (points.size() < 4) return nullptr;
            ConvexHullShapeSettings hull(points, 0.005f);
            auto r = hull.Create();
            if (r.HasError()) return nullptr;
            only = r.Get();
            all.AddShape(Vec3::sZero(), Quat::sIdentity(), only.GetPtr());
            made++;
        }
        if (made == 0) return nullptr;
        if (made == 1) return only;
        auto r = all.Create();
        return r.HasError() ? nullptr : ShapeRefC(r.Get());
    }

    // centre and half sizes of what a static body fills
    bool staticBounds(int id, float* out) {
        Slot* s = getAny(id);
        if (!s || s->kind != kBody) return false;
        BodyInterface& bi = sys_.GetBodyInterface();
        if (bi.GetMotionType(s->body) != EMotionType::Static) return false;
        AABox box = bi.GetTransformedShape(s->body).GetWorldSpaceBounds();
        Vec3 c = box.GetCenter(), e = box.GetExtent();
        out[0] = c.GetX(); out[1] = c.GetY(); out[2] = c.GetZ();
        out[3] = e.GetX(); out[4] = e.GetY(); out[5] = e.GetZ();
        return true;
    }

    ShapeRefC boxesShape(const float* d, int n) {
        if (!d || n < 1 || n > Limits::kMaxBoxes) return nullptr;
        StaticCompoundShapeSettings cs;
        Ref<Shape> single;
        for (int i = 0; i < n; i++) {
            const float* b = d + i * 9;
            for (int k = 0; k < 9; k++) if (!fin(b[k])) return nullptr;
            if (!size(b[3]) || !size(b[4]) || !size(b[5])) return nullptr;
            Vec3 half(b[3], b[4], b[5]);
            BoxShapeSettings bs(half, std::min(cDefaultConvexRadius, half.ReduceMin()));
            ShapeSettings::ShapeResult r = bs.Create();
            if (r.HasError()) return nullptr;
            Quat q = eulerQuat(b[6], b[7], b[8]);
            if (n == 1) {
                RotatedTranslatedShapeSettings rt(Vec3(b[0], b[1], b[2]), q, r.Get());
                ShapeSettings::ShapeResult rr = rt.Create();
                if (rr.HasError()) return nullptr;
                single = rr.Get();
            } else {
                cs.AddShape(Vec3(b[0], b[1], b[2]), q, r.Get());
            }
        }
        if (n == 1) return single.GetPtr();
        ShapeSettings::ShapeResult r = cs.Create();
        if (r.HasError()) return nullptr;
        return r.Get().GetPtr();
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
        return makeBody(sh.GetPtr(), motion, pos, rot, p);
    }

    // the body of any shape: params as addBody
    int makeBody(const Shape* sh, int motion, const float* pos, const float* rot, const float* p) {
        if (!sh || !pos || !rot || !p) return -1;
        if (!fin3(pos[0], pos[1], pos[2]) || !fin3(rot[0], rot[1], rot[2]) || motion < 0 || motion > 2) return -1;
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
        dropLinksOf(id);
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
        RVec3 p = m.GetWorldSpaceContactPointOn1(0);
        Vec3 n = m.mWorldSpaceNormal;
        float speed = (pointVel(a, p) - pointVel(b, p)).Dot(n);
        Contact c{(int)a.GetUserData(), (int)b.GetUserData(), (float)p.GetX(), (float)p.GetY(), (float)p.GetZ(),
                  n.GetX(), n.GetY(), n.GetZ(), m.mPenetrationDepth, speed};
        // the ring for MCP (never drained by a script)
        if ((int)recent_.size() < Limits::kMaxRecent) recent_.push_back(c);
        else recent_[recentPos_++ % Limits::kMaxRecent] = c;
        if ((int)contacts_.size() >= Limits::kMaxContacts) return;
        contacts_.push_back(c);
    }

    // ======== 12.2.0 beta 86: the rest of Jolt for mods and for MCP ========

    Body* bodyPtr(int id) {
        Slot* s = get(id, kBody);
        if (!s) return nullptr;
        return sys_.GetBodyLockInterfaceNoLock().TryGetBody(s->body);
    }

    bool info(int id, float* o) {
        if (!o) return false;
        Slot* s = getAny(id);
        if (!s) return false;
        std::memset(o, 0, Limits::kInfoFloats * sizeof(float));
        if (s->kind == kChar) {
            RVec3 p = s->ch->GetPosition();
            Vec3 v = s->ch->GetLinearVelocity();
            o[0] = 2.f; o[1] = 1.f; o[2] = 2.f; o[3] = 70.f;
            o[4] = (float)p.GetX(); o[5] = (float)p.GetY(); o[6] = (float)p.GetZ();
            o[10] = 1.f;
            o[11] = v.GetX(); o[12] = v.GetY(); o[13] = v.GetZ();
            o[17] = 1.f;
            return true;
        }
        if (s->kind != kBody) return false;
        BodyLockRead lock(sys_.GetBodyLockInterface(), s->body);
        if (!lock.Succeeded()) return false;
        const Body& b = lock.GetBody();
        o[0] = 1.f;
        o[1] = b.IsStatic() ? 0.f : (b.IsDynamic() ? 1.f : 2.f);
        o[2] = (float)shapeCode(b.GetShape());
        if (!b.IsStatic()) {
            const MotionProperties* mp = b.GetMotionProperties();
            float inv = mp->GetInverseMass();
            o[3] = inv > 0.f ? 1.f / inv : 0.f;
            o[24] = mp->GetLinearDamping(); o[25] = mp->GetAngularDamping(); o[26] = mp->GetGravityFactor();
        }
        RVec3 p = b.GetPosition();
        Quat q = b.GetRotation();
        Vec3 lv = b.GetLinearVelocity(), av = b.GetAngularVelocity();
        o[4] = (float)p.GetX(); o[5] = (float)p.GetY(); o[6] = (float)p.GetZ();
        o[7] = q.GetX(); o[8] = q.GetY(); o[9] = q.GetZ(); o[10] = q.GetW();
        o[11] = lv.GetX(); o[12] = lv.GetY(); o[13] = lv.GetZ();
        o[14] = av.GetX(); o[15] = av.GetY(); o[16] = av.GetZ();
        o[17] = b.IsActive() ? 1.f : 0.f;
        o[18] = b.IsSensor() ? 1.f : 0.f;
        o[19] = b.GetFriction(); o[20] = b.GetRestitution();
        Vec3 ext = b.GetShape()->GetLocalBounds().GetExtent();
        o[21] = ext.GetX(); o[22] = ext.GetY(); o[23] = ext.GetZ();
        return true;
    }

    int snapshot(int* ids, float* out, int max) {
        if (!ids || !out || max < 1) return 0;
        int n = 0;
        for (int i = 0; i < cap_ && n < max; i++) {
            if (slots_[i].kind != kBody && slots_[i].kind != kChar) continue;
            int id = idOf(i);
            if (!info(id, out + n * Limits::kInfoFloats)) continue;
            ids[n++] = id;
        }
        return n;
    }

    bool setProp(int id, int prop, float x, float y, float z) {
        Slot* s = get(id, kBody);
        if (!s || !fin3(x, y, z)) return false;
        BodyInterface& bi = sys_.GetBodyInterface();
        const bool dyn = bi.GetMotionType(s->body) == EMotionType::Dynamic;
        const bool stat = bi.GetMotionType(s->body) == EMotionType::Static;
        switch (prop) {
            case 0: bi.SetFriction(s->body, clampf(x, 0.f, 10.f)); return true;
            case 1: bi.SetRestitution(s->body, clampf(x, 0.f, 1.f)); return true;
            case 4: if (stat) return false; bi.SetGravityFactor(s->body, clampf(x, -10.f, 10.f)); return true;
            case 5: if (stat) return false; bi.SetAngularVelocity(s->body, Vec3(x, y, z)); return true;
            case 6: if (!dyn) return false; bi.AddForce(s->body, Vec3(x, y, z)); return true;
            case 7: if (!dyn) return false; bi.AddTorque(s->body, Vec3(x, y, z)); return true;
            case 8: if (!dyn) return false; bi.AddAngularImpulse(s->body, Vec3(x, y, z)); return true;
            case 9: if (stat) return false; if (x > 0.5f) bi.ActivateBody(s->body); else bi.DeactivateBody(s->body); return true;
            case 10: bi.SetRotation(s->body, eulerQuat(x, y, z), EActivation::Activate); return true;
            case 15: {
                int m = (int)x;
                if (m < 0 || m > 2) return false;
                bi.SetMotionType(s->body, m == 0 ? EMotionType::Static : (m == 1 ? EMotionType::Dynamic : EMotionType::Kinematic), EActivation::Activate);
                if (m == 0) dirty_ = true;
                return true;
            }
            default: break;
        }
        if (prop == 2 || prop == 3 || prop == 11 || prop == 12 || prop == 13 || prop == 14) {
            BodyLockWrite lock(sys_.GetBodyLockInterface(), s->body);
            if (!lock.Succeeded()) return false;
            Body& b = lock.GetBody();
            if (prop == 14) { b.SetIsSensor(x > 0.5f); return true; }
            if (prop == 11) { b.SetAllowSleeping(x > 0.5f); return true; }
            if (b.IsStatic()) return false;
            MotionProperties* mp = b.GetMotionProperties();
            if (prop == 2) mp->SetLinearDamping(clampf(x, 0.f, 100.f));
            else if (prop == 3) mp->SetAngularDamping(clampf(x, 0.f, 100.f));
            else if (prop == 12) mp->SetMaxLinearVelocity(clampf(x, 0.1f, 10000.f));
            else mp->SetMaxAngularVelocity(clampf(x, 0.1f, 10000.f));
            return true;
        }
        return false;
    }

    bool forceAt(int id, const float* f, const float* p, bool impulse) {
        Slot* s = get(id, kBody);
        if (!s || !f || !p || !fin3(f[0], f[1], f[2]) || !fin3(p[0], p[1], p[2])) return false;
        BodyInterface& bi = sys_.GetBodyInterface();
        if (bi.GetMotionType(s->body) != EMotionType::Dynamic) return false;
        if (impulse) bi.AddImpulse(s->body, Vec3(f[0], f[1], f[2]), RVec3(p[0], p[1], p[2]));
        else bi.AddForce(s->body, Vec3(f[0], f[1], f[2]), RVec3(p[0], p[1], p[2]));
        return true;
    }

    static void putContact(const Contact& c, int* ids, float* v, int i) {
        ids[i * 2] = c.a; ids[i * 2 + 1] = c.b;
        float* o = v + i * 8;
        o[0] = c.x; o[1] = c.y; o[2] = c.z; o[3] = c.nx; o[4] = c.ny; o[5] = c.nz; o[6] = c.depth; o[7] = c.speed;
    }
    int drainContactsEx(int* ids, float* vals, int max) {
        int n = std::min<int>((int)contacts_.size(), max);
        for (int i = 0; i < n; i++) putContact(contacts_[i], ids, vals, i);
        contacts_.clear();
        return n;
    }
    int recentContacts(int* ids, float* vals, int max) {
        int total = (int)recent_.size();
        if (total == 0 || max < 1) return 0;
        int start = total < Limits::kMaxRecent ? 0 : (int)(recentPos_ % Limits::kMaxRecent);
        int skip = total > max ? total - max : 0;
        int n = 0;
        for (int k = skip; k < total; k++) putContact(recent_[(start + k) % total], ids, vals, n++);
        return n;
    }

    int raycastAll(const float* o, const float* d, float maxDist, int* ids, float* out, int max) {
        if (!o || !d || !ids || !out || max < 1 || !fin3(o[0], o[1], o[2]) || !fin3(d[0], d[1], d[2])) return 0;
        if (!std::isfinite(maxDist) || maxDist <= 0.f) return 0;
        settleAll();
        Vec3 dir(d[0], d[1], d[2]);
        float len = dir.Length();
        if (len < 1.0e-6f) return 0;
        dir = dir / len;
        maxDist = std::fmin(maxDist, Limits::kMaxCoord);
        RRayCast ray(RVec3(o[0], o[1], o[2]), dir * maxDist);
        RayCastSettings rs;
        AllHitCollisionCollector<CastRayCollector> col;
        sys_.GetNarrowPhaseQuery().CastRay(ray, rs, col);
        if (col.mHits.empty()) return 0;
        col.Sort();
        int n = 0;
        for (const RayCastResult& hit : col.mHits) {
            if (n >= max) break;
            RVec3 point = ray.GetPointOnRay(hit.mFraction);
            Vec3 normal = Vec3::sAxisY();
            {
                BodyLockRead lock(sys_.GetBodyLockInterface(), hit.mBodyID);
                if (lock.Succeeded()) normal = lock.GetBody().GetWorldSpaceSurfaceNormal(hit.mSubShapeID2, point);
            }
            float* r = out + n * 7;
            r[0] = hit.mFraction * maxDist;
            r[1] = normal.GetX(); r[2] = normal.GetY(); r[3] = normal.GetZ();
            r[4] = (float)point.GetX(); r[5] = (float)point.GetY(); r[6] = (float)point.GetZ();
            ids[n++] = (int)sys_.GetBodyInterface().GetUserData(hit.mBodyID);
        }
        return n;
    }

    int overlapSphere(float x, float y, float z, float r, int* ids, int max) {
        if (!ids || max < 1 || !fin3(x, y, z) || !size(r)) return 0;
        settleAll();
        Ref<Shape> sh = new SphereShape(r);
        CollideShapeSettings cs;
        AllHitCollisionCollector<CollideShapeCollector> col;
        sys_.GetNarrowPhaseQuery().CollideShape(sh.GetPtr(), Vec3::sReplicate(1.0f), RMat44::sTranslation(RVec3(x, y, z)), cs, RVec3::sZero(), col);
        int n = 0;
        for (const CollideShapeResult& h : col.mHits) {
            if (n >= max) break;
            int id = (int)sys_.GetBodyInterface().GetUserData(h.mBodyID2);
            bool seen = false;
            for (int k = 0; k < n; k++) if (ids[k] == id) { seen = true; break; }
            if (!seen) ids[n++] = id;
        }
        return n;
    }

    int addHull(const float* pts, int n, int motion, const float* pos, const float* rot, const float* p) {
        if (!pts || n < 4 || n > 4096) return -1;
        ConvexHullShapeSettings hs;
        for (int i = 0; i < n; i++) {
            if (!fin3(pts[i * 3], pts[i * 3 + 1], pts[i * 3 + 2])) return -1;
            hs.mPoints.push_back(Vec3(pts[i * 3], pts[i * 3 + 1], pts[i * 3 + 2]));
        }
        ShapeSettings::ShapeResult r = hs.Create();
        if (r.HasError()) return -1;
        return makeBody(r.Get().GetPtr(), motion, pos, rot, p);
    }

    int addCompound(const float* d, int n, int motion, const float* pos, const float* rot, const float* p) {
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
        if (n == 1) return makeBody(single.GetPtr(), motion, pos, rot, p);
        ShapeSettings::ShapeResult r = cs.Create();
        if (r.HasError()) return -1;
        return makeBody(r.Get().GetPtr(), motion, pos, rot, p);
    }

    // ---- constraints
    int conId(int slot) const { return (int)(((uint32_t)cons_[slot].gen << 16) | (uint32_t)slot); }
    ConSlot* conGet(int id) {
        if (id < 0) return nullptr;
        int slot = id & 0xFFFF;
        if (slot >= (int)cons_.size()) return nullptr;
        ConSlot& c = cons_[slot];
        if (!c.used || (int)c.gen != (id >> 16)) return nullptr;
        return &c;
    }
    void conFree(ConSlot& c) {
        if (c.c != nullptr) sys_.RemoveConstraint(c.c.GetPtr());
        c.c = nullptr; c.used = false;
        c.gen = (uint16_t)((c.gen + 1) & 0x7FFF);
        if (c.gen == 0) c.gen = 1;
    }

    int addConstraint(int type, int ia, int ib, const float* p) {
        if (!p || type < 0 || type > 6) return -1;
        for (int k = 0; k < 16; k++) if (!std::isfinite(p[k])) return -1;
        Body* A = bodyPtr(ia);
        if (!A) return -1;
        Body* B = ib < 0 ? &Body::sFixedToWorld : bodyPtr(ib);
        if (!B || A == B) return -1;
        if (!A->IsDynamic() && !B->IsDynamic()) return -1;
        int slot = -1;
        for (int i = 0; i < (int)cons_.size(); i++) if (!cons_[i].used) { slot = i; break; }
        if (slot < 0) return -1;
        const int fl = (int)p[15];
        RVec3 pt(p[0], p[1], p[2]);
        RVec3 pt2 = (fl & 2) ? RVec3(p[12], p[13], p[14]) : pt;
        Vec3 ax(p[3], p[4], p[5]);
        if (ax.LengthSq() < 1.0e-8f) ax = Vec3::sAxisY();
        ax = ax.Normalized();
        Vec3 nrm = ax.GetNormalizedPerpendicular();
        const float rad = 0.017453292519943295f;
        TwoBodyConstraint* c = nullptr;
        switch (type) {
            case 0: {
                FixedConstraintSettings s;
                s.mSpace = EConstraintSpace::WorldSpace;
                s.mAutoDetectPoint = true;
                c = s.Create(*A, *B);
                break;
            }
            case 1: {
                PointConstraintSettings s;
                s.mSpace = EConstraintSpace::WorldSpace;
                s.mPoint1 = pt; s.mPoint2 = pt;
                c = s.Create(*A, *B);
                break;
            }
            case 2: {
                HingeConstraintSettings s;
                s.mSpace = EConstraintSpace::WorldSpace;
                s.mPoint1 = pt; s.mPoint2 = pt;
                s.mHingeAxis1 = ax; s.mHingeAxis2 = ax;
                s.mNormalAxis1 = nrm; s.mNormalAxis2 = nrm;
                if (fl & 1) {
                    float lo = clampf(p[9], -180.f, 180.f) * rad, hi = clampf(p[10], -180.f, 180.f) * rad;
                    if (lo > hi) std::swap(lo, hi);
                    s.mLimitsMin = lo; s.mLimitsMax = hi;
                }
                s.mMaxFrictionTorque = std::fmax(p[11], 0.f);
                c = s.Create(*A, *B);
                break;
            }
            case 3: {
                SliderConstraintSettings s;
                s.mSpace = EConstraintSpace::WorldSpace;
                s.mAutoDetectPoint = true;
                s.SetSliderAxis(ax);
                if (fl & 1) { s.mLimitsMin = std::fmin(p[9], 0.f); s.mLimitsMax = std::fmax(p[10], 0.f); }
                s.mMaxFrictionForce = std::fmax(p[11], 0.f);
                c = s.Create(*A, *B);
                break;
            }
            case 4: {
                DistanceConstraintSettings s;
                s.mSpace = EConstraintSpace::WorldSpace;
                s.mPoint1 = pt; s.mPoint2 = pt2;
                if (fl & 1) { s.mMinDistance = std::fmax(p[9], 0.f); s.mMaxDistance = std::fmax(p[10], s.mMinDistance); }
                c = s.Create(*A, *B);
                break;
            }
            case 5: {
                ConeConstraintSettings s;
                s.mSpace = EConstraintSpace::WorldSpace;
                s.mPoint1 = pt; s.mPoint2 = pt;
                s.mTwistAxis1 = ax; s.mTwistAxis2 = ax;
                s.mHalfConeAngle = clampf(p[9], 0.f, 179.f) * rad;
                c = s.Create(*A, *B);
                break;
            }
            default: {
                SwingTwistConstraintSettings s;
                s.mSpace = EConstraintSpace::WorldSpace;
                s.mPosition1 = pt; s.mPosition2 = pt;
                s.mTwistAxis1 = ax; s.mTwistAxis2 = ax;
                s.mPlaneAxis1 = nrm; s.mPlaneAxis2 = nrm;
                s.mNormalHalfConeAngle = clampf(p[9], 0.f, 179.f) * rad;
                s.mPlaneHalfConeAngle = clampf(p[10], 0.f, 179.f) * rad;
                s.mTwistMinAngle = clampf(p[11], -180.f, 180.f) * rad;
                s.mTwistMaxAngle = clampf(p[12], -180.f, 180.f) * rad;
                c = s.Create(*A, *B);
                break;
            }
        }
        if (!c) return -1;
        ConSlot& cs = cons_[slot];
        cs.c = c;
        cs.used = true; cs.type = type; cs.a = ia; cs.b = ib;
        sys_.AddConstraint(c);
        return conId(slot);
    }
    bool removeConstraint(int id) {
        ConSlot* c = conGet(id);
        if (!c) return false;
        conFree(*c);
        return true;
    }
    bool constraintCmd(int id, int cmd, float x) {
        ConSlot* cs = conGet(id);
        if (!cs || !std::isfinite(x)) return false;
        Constraint* c = cs->c.GetPtr();
        if (cmd == 0) { c->SetEnabled(x > 0.5f); return true; }
        if (cs->type == 2) {
            HingeConstraint* h = static_cast<HingeConstraint*>(c);
            if (cmd == 1) { h->SetMotorState(EMotorState::Off); return true; }
            if (cmd == 2) { h->SetMotorState(EMotorState::Velocity); h->SetTargetAngularVelocity(x); return true; }
        } else if (cs->type == 3) {
            SliderConstraint* sl = static_cast<SliderConstraint*>(c);
            if (cmd == 1) { sl->SetMotorState(EMotorState::Off); return true; }
            if (cmd == 2) { sl->SetMotorState(EMotorState::Velocity); sl->SetTargetVelocity(x); return true; }
        }
        return false;
    }
    bool constraintInfo(int id, int* meta, float* val) {
        ConSlot* cs = conGet(id);
        if (!cs || !meta || !val) return false;
        meta[0] = cs->type; meta[1] = cs->a; meta[2] = cs->b; meta[3] = cs->c->GetEnabled() ? 1 : 0;
        *val = 0.f;
        if (cs->type == 2) *val = static_cast<HingeConstraint*>(cs->c.GetPtr())->GetCurrentAngle();
        else if (cs->type == 3) *val = static_cast<SliderConstraint*>(cs->c.GetPtr())->GetCurrentPosition();
        return true;
    }
    int listConstraints(int* ids, int* meta, float* vals, int max) {
        int n = 0;
        for (int i = 0; i < (int)cons_.size() && n < max; i++) {
            if (!cons_[i].used) continue;
            int id = conId(i);
            if (!constraintInfo(id, meta + n * 4, vals + n)) continue;
            ids[n++] = id;
        }
        return n;
    }

    // ---- vehicles
    int vehId(int slot) const { return (int)(((uint32_t)vehs_[slot].gen << 16) | (uint32_t)slot); }
    VehSlot* vehGet(int id) {
        if (id < 0) return nullptr;
        int slot = id & 0xFFFF;
        if (slot >= (int)vehs_.size()) return nullptr;
        VehSlot& v = vehs_[slot];
        if (!v.used || (int)v.gen != (id >> 16)) return nullptr;
        return &v;
    }
    void vehFree(VehSlot& v) {
        if (v.vc != nullptr) { sys_.RemoveStepListener(v.vc.GetPtr()); sys_.RemoveConstraint(v.vc.GetPtr()); }
        v.vc = nullptr; v.used = false;
        v.gen = (uint16_t)((v.gen + 1) & 0x7FFF);
        if (v.gen == 0) v.gen = 1;
    }
    // a body leaves the world: the vehicle it drives and the constraints that hold it go first
    void dropLinksOf(int id) {
        for (VehSlot& v : vehs_) if (v.used && v.body == id) vehFree(v);
        for (ConSlot& c : cons_) if (c.used && (c.a == id || c.b == id)) conFree(c);
    }

    int addVehicle(int bodyId, int kind, const float* wh, int n, const float* pr) {
        if (!wh || !pr || (kind != 0 && kind != 1) || n < 2 || n > Limits::kMaxWheels) return -1;
        for (int i = 0; i < n * 16; i++) if (!std::isfinite(wh[i])) return -1;
        for (int i = 0; i < 3; i++) if (!std::isfinite(pr[i])) return -1;
        Body* body = bodyPtr(bodyId);
        if (!body || !body->IsDynamic()) return -1;
        int slot = -1;
        for (int i = 0; i < (int)vehs_.size(); i++) {
            if (vehs_[i].used && vehs_[i].body == bodyId) return -1;
            if (slot < 0 && !vehs_[i].used) slot = i;
        }
        if (slot < 0) return -1;
        const float rad = 0.017453292519943295f;
        for (int i = 0; i < n; i++) {
            const float* w = wh + i * 16;
            if (!size(w[3]) || !size(w[4]) || w[5] < 0.f || w[6] <= w[5] || w[6] > 100.f) return -1;
        }
        // tracked: both sides need wheels
        int sideCount[2] = {0, 0};
        if (kind == 1) {
            for (int i = 0; i < n; i++) sideCount[wh[i * 16 + 13] > 0.5f ? 1 : 0]++;
            if (sideCount[0] < 1 || sideCount[1] < 1) return -1;
        }
        VehicleConstraintSettings vcs;
        vcs.mUp = Vec3::sAxisY();
        vcs.mForward = Vec3::sAxisZ();
        for (int i = 0; i < n; i++) {
            const float* w = wh + i * 16;
            WheelSettings* ws = nullptr;
            if (kind == 0) {
                WheelSettingsWV* x = new WheelSettingsWV;
                x->mMaxSteerAngle = clampf(w[9], 0.f, 80.f) * rad;
                x->mMaxBrakeTorque = std::fmax(w[10], 0.f);
                x->mMaxHandBrakeTorque = std::fmax(w[11], 0.f);
                ws = x;
            } else {
                ws = new WheelSettingsTV;
            }
            ws->mPosition = Vec3(w[0], w[1], w[2]);
            ws->mRadius = w[3];
            ws->mWidth = w[4];
            ws->mSuspensionMinLength = w[5];
            ws->mSuspensionMaxLength = w[6];
            ws->mSuspensionSpring.mFrequency = clampf(w[7], 0.1f, 50.f);
            ws->mSuspensionSpring.mDamping = clampf(w[8], 0.f, 5.f);
            vcs.mWheels.push_back(ws);
        }
        const float torque = pr[0] > 0.f ? pr[0] : (kind == 0 ? 500.f : 1500.f);
        const float maxRpm = pr[1] > 1000.f ? pr[1] : 6000.f;
        if (kind == 0) {
            int driven = 0;
            for (int i = 0; i < n; i++) if (wh[i * 16 + 12] > 0.5f) driven++;
            const bool byDefault = driven == 0;
            if (byDefault) for (int i = 0; i < n; i++) if (wh[i * 16 + 9] <= 0.f) driven++;
            if (driven == 0) driven = n;
            WheeledVehicleControllerSettings* c = new WheeledVehicleControllerSettings;
            c->mEngine.mMaxTorque = torque;
            c->mEngine.mMaxRPM = maxRpm;
            c->mDifferentials.clear();
            for (int i = 0; i < n; i++) {
                const float* w = wh + i * 16;
                bool isDriven = !byDefault ? w[12] > 0.5f : (w[9] <= 0.f || driven == n);
                if (!isDriven) continue;
                VehicleDifferentialSettings d;
                d.mLeftWheel = i;
                d.mRightWheel = -1;
                d.mDifferentialRatio = pr[2] > 0.f ? pr[2] : 3.42f;
                d.mEngineTorqueRatio = 1.0f / (float)driven;
                c->mDifferentials.push_back(d);
            }
            vcs.mController = c;
        } else {
            TrackedVehicleControllerSettings* c = new TrackedVehicleControllerSettings;
            c->mEngine.mMaxTorque = torque;
            c->mEngine.mMaxRPM = maxRpm;
            for (int side = 0; side < 2; side++) {
                int drivenIdx = -1, firstIdx = -1;
                for (int i = 0; i < n; i++) {
                    const float* w = wh + i * 16;
                    if ((w[13] > 0.5f ? 1 : 0) != side) continue;
                    c->mTracks[side].mWheels.push_back((uint)i);
                    if (firstIdx < 0) firstIdx = i;
                    if (drivenIdx < 0 && w[12] > 0.5f) drivenIdx = i;
                }
                c->mTracks[side].mDrivenWheel = (uint)(drivenIdx >= 0 ? drivenIdx : firstIdx);
                if (pr[2] > 0.f) c->mTracks[side].mDifferentialRatio = pr[2];
            }
            vcs.mController = c;
        }
        Ref<VehicleConstraint> vc = new VehicleConstraint(*body, vcs);
        Ref<VehicleCollisionTester> tester = new VehicleCollisionTesterRay(Layers::kMoving);
        vc->SetVehicleCollisionTester(tester.GetPtr());
        body->SetAllowSleeping(false);
        sys_.AddConstraint(vc.GetPtr());
        sys_.AddStepListener(vc.GetPtr());
        VehSlot& v = vehs_[slot];
        v.vc = vc; v.used = true; v.kind = kind; v.body = bodyId;
        return vehId(slot);
    }
    bool vehicleDrive(int id, float fwd, float steer, float left, float right, float brake, float hand) {
        VehSlot* v = vehGet(id);
        if (!v || !fin(fwd) || !fin(steer) || !fin(left) || !fin(right) || !fin(brake) || !fin(hand)) return false;
        VehicleController* ctl = v->vc->GetController();
        if (!ctl) return false;
        fwd = clampf(fwd, -1.f, 1.f);
        if (v->kind == 0) static_cast<WheeledVehicleController*>(ctl)->SetDriverInput(fwd, clampf(steer, -1.f, 1.f), clampf(brake, 0.f, 1.f), clampf(hand, 0.f, 1.f));
        else {
            // Jolt wants the track ratios to be non-zero (1 = the track follows the throttle, -1 = it runs the other way)
            float l = clampf(left, -1.f, 1.f), r = clampf(right, -1.f, 1.f);
            if (l == 0.f) l = 1.f;
            if (r == 0.f) r = 1.f;
            static_cast<TrackedVehicleController*>(ctl)->SetDriverInput(fwd, l, r, clampf(brake, 0.f, 1.f));
        }
        if (fwd != 0.f || steer != 0.f || left != 0.f || right != 0.f) {
            Slot* s = get(v->body, kBody);
            if (s) sys_.GetBodyInterface().ActivateBody(s->body);
        }
        return true;
    }
    int vehicleState(int id, float* out, int maxWheels) {
        VehSlot* v = vehGet(id);
        if (!v || !out) return -1;
        std::memset(out, 0, Limits::kVehicleStateFloats * sizeof(float));
        VehicleConstraint& vc = *v->vc;
        const VehicleController* ctl = vc.GetController();
        if (ctl) {
            if (v->kind == 0) {
                const WheeledVehicleController* wc = static_cast<const WheeledVehicleController*>(ctl);
                out[0] = wc->GetEngine().GetCurrentRPM(); out[1] = (float)wc->GetTransmission().GetCurrentGear();
            } else {
                const TrackedVehicleController* tc = static_cast<const TrackedVehicleController*>(ctl);
                out[0] = tc->GetEngine().GetCurrentRPM(); out[1] = (float)tc->GetTransmission().GetCurrentGear();
            }
        }
        Slot* s = get(v->body, kBody);
        if (s) out[2] = sys_.GetBodyInterface().GetLinearVelocity(s->body).Length();
        int n = (int)vc.GetWheels().size();
        if (n > maxWheels) n = maxWheels;
        if (n > Limits::kMaxWheels) n = Limits::kMaxWheels;
        out[3] = (float)n;
        for (int i = 0; i < n; i++) {
            const Wheel* w = vc.GetWheel((uint)i);
            RMat44 t = vc.GetWheelWorldTransform((uint)i, Vec3::sAxisX(), Vec3::sAxisY());
            Quat q = t.GetQuaternion();
            RVec3 p = t.GetTranslation();
            float* o = out + 4 + i * 12;
            o[0] = (float)p.GetX(); o[1] = (float)p.GetY(); o[2] = (float)p.GetZ();
            o[3] = q.GetX(); o[4] = q.GetY(); o[5] = q.GetZ(); o[6] = q.GetW();
            o[7] = w->GetRotationAngle(); o[8] = w->GetSteerAngle(); o[9] = w->GetSuspensionLength(); o[10] = w->HasContact() ? 1.f : 0.f;
        }
        return n;
    }
    bool removeVehicle(int id) {
        VehSlot* v = vehGet(id);
        if (!v) return false;
        vehFree(*v);
        return true;
    }
    int listVehicles(int* ids, int* meta, int max) {
        int n = 0;
        for (int i = 0; i < (int)vehs_.size() && n < max; i++) {
            if (!vehs_[i].used) continue;
            ids[n] = vehId(i); meta[n * 2] = vehs_[i].kind; meta[n * 2 + 1] = vehs_[i].body;
            n++;
        }
        return n;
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
    // 12.2.0 beta 86: after sys_ so that they are let go of first
    std::vector<ConSlot> cons_ = std::vector<ConSlot>(Limits::kMaxConstraints);
    std::vector<VehSlot> vehs_ = std::vector<VehSlot>(Limits::kMaxVehicles);
    std::vector<Contact> recent_;
    size_t recentPos_ = 0;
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
bool replaceBoxes(World* w, int id, const float* b, int n) { return w && w->replaceBoxes(id, b, n); }
bool replaceMesh(World* w, int id, const float* v, int nv, const int* i, int nt) { return w && w->replaceMesh(id, v, nv, i, nt); }
bool poseStatic(World* w, int id, const float* data) { return w && w->poseStatic(id, data); }
bool staticBounds(World* w, int id, float* out) { return w && w->staticBounds(id, out); }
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

// ---- 12.2.0 beta 86
bool bodyInfo(World* w, int id, float* o) { return w && w->info(id, o); }
int snapshot(World* w, int* ids, float* out, int max) { return w ? w->snapshot(ids, out, max) : 0; }
bool setProp(World* w, int id, int prop, float x, float y, float z) { return w && w->setProp(id, prop, x, y, z); }
bool forceAt(World* w, int id, const float* f, const float* p, bool imp) { return w && w->forceAt(id, f, p, imp); }
int drainContactsEx(World* w, int* ids, float* v, int max) { return w ? w->drainContactsEx(ids, v, max) : 0; }
int recentContacts(World* w, int* ids, float* v, int max) { return w ? w->recentContacts(ids, v, max) : 0; }
int raycastAll(World* w, const float* o, const float* d, float m, int* ids, float* out, int max) { return w ? w->raycastAll(o, d, m, ids, out, max) : 0; }
int overlapSphere(World* w, float x, float y, float z, float r, int* ids, int max) { return w ? w->overlapSphere(x, y, z, r, ids, max) : 0; }
int addHull(World* w, const float* pts, int n, int m, const float* p, const float* r, const float* pr) { return w ? w->addHull(pts, n, m, p, r, pr) : -1; }
int addCompound(World* w, const float* b, int n, int m, const float* p, const float* r, const float* pr) { return w ? w->addCompound(b, n, m, p, r, pr) : -1; }
int addConstraint(World* w, int t, int a, int b, const float* p) { return w ? w->addConstraint(t, a, b, p) : -1; }
bool removeConstraint(World* w, int id) { return w && w->removeConstraint(id); }
bool constraintCmd(World* w, int id, int cmd, float x) { return w && w->constraintCmd(id, cmd, x); }
bool constraintInfo(World* w, int id, int* meta, float* val) { return w && w->constraintInfo(id, meta, val); }
int listConstraints(World* w, int* ids, int* meta, float* vals, int max) { return w ? w->listConstraints(ids, meta, vals, max) : 0; }
int addVehicle(World* w, int body, int kind, const float* wh, int n, const float* pr) { return w ? w->addVehicle(body, kind, wh, n, pr) : -1; }
bool vehicleDrive(World* w, int id, float f, float s, float l, float r, float b, float h) { return w && w->vehicleDrive(id, f, s, l, r, b, h); }
int vehicleState(World* w, int id, float* out, int maxWheels) { return w ? w->vehicleState(id, out, maxWheels) : -1; }
bool removeVehicle(World* w, int id) { return w && w->removeVehicle(id); }
int listVehicles(World* w, int* ids, int* meta, int max) { return w ? w->listVehicles(ids, meta, max) : 0; }

}  // namespace kbp
