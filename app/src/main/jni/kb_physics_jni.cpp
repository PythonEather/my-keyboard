// JNI side of kb_physics: com.expressive.keyboard.PhysicsNative. Arrays are copied in and out (no pinning, no raw pointers kept).
#include <jni.h>
#include <algorithm>
#include <cmath>
#include <vector>
#include "kb_physics.h"

#define FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_expressive_keyboard_PhysicsNative_##name
static inline kbp::World* W(jlong h) { return reinterpret_cast<kbp::World*>(h); }

namespace {
bool floats(JNIEnv* e, jfloatArray a, int need, std::vector<float>& out) {
    if (!a || e->GetArrayLength(a) < need) return false;
    out.resize(need);
    e->GetFloatArrayRegion(a, 0, need, out.data());
    return true;
}
bool ints(JNIEnv* e, jintArray a, int need, std::vector<int>& out) {
    if (!a || e->GetArrayLength(a) < need) return false;
    out.resize(need);
    e->GetIntArrayRegion(a, 0, need, out.data());
    return true;
}

// 12.1.0 beta 37: a list of script numbers (doubles) as floats, in chunks so that no second big copy is made. False when one is not finite.
bool floatsFromDoubles(JNIEnv* e, jdoubleArray a, jsize n, std::vector<float>& out) {
    out.resize(n);
    double buf[4096];
    for (jsize from = 0; from < n; from += 4096) {
        const jsize len = std::min<jsize>(4096, n - from);
        e->GetDoubleArrayRegion(a, from, len, buf);
        for (jsize k = 0; k < len; k++) {
            const float f = static_cast<float>(buf[k]);
            if (!std::isfinite(f)) return false;
            out[from + k] = f;
        }
    }
    return true;
}
// the same for whole numbers (mesh indices); a number outside the int range is cut to it, as Kotlin's Double.toInt does
bool intsFromDoubles(JNIEnv* e, jdoubleArray a, jsize n, std::vector<int>& out) {
    out.resize(n);
    double buf[4096];
    for (jsize from = 0; from < n; from += 4096) {
        const jsize len = std::min<jsize>(4096, n - from);
        e->GetDoubleArrayRegion(a, from, len, buf);
        for (jsize k = 0; k < len; k++) {
            const double x = buf[k];
            if (!std::isfinite(x)) return false;
            out[from + k] = x >= 2147483647.0 ? 2147483647 : (x <= -2147483648.0 ? static_cast<int>(-2147483647 - 1) : static_cast<int>(x));
        }
    }
    return true;
}
}  // namespace

FN(jlong, create)(JNIEnv*, jclass, jint maxBodies, jfloat gx, jfloat gy, jfloat gz) {
    return reinterpret_cast<jlong>(kbp::create(maxBodies, gx, gy, gz));
}
FN(void, destroy)(JNIEnv*, jclass, jlong h) { kbp::destroy(W(h)); }
FN(void, setBackground)(JNIEnv*, jclass, jlong h, jboolean on) { kbp::setBackground(W(h), on != JNI_FALSE); }
FN(void, setSkipWait)(JNIEnv*, jclass, jlong h, jboolean on) { kbp::setSkipWait(W(h), on != JNI_FALSE); }
FN(void, setGravity)(JNIEnv*, jclass, jlong h, jfloat x, jfloat y, jfloat z) { kbp::setGravity(W(h), x, y, z); }

FN(jint, addBoxes)(JNIEnv* e, jclass, jlong h, jfloatArray data, jint count, jfloat friction, jfloat rest) {
    if (count < 1 || count > kbp::Limits::kMaxBoxes) return -1;
    std::vector<float> d;
    if (!floats(e, data, count * 9, d)) return -1;
    return kbp::addBoxes(W(h), d.data(), count, friction, rest);
}
FN(jboolean, replaceBoxes)(JNIEnv* e, jclass, jlong h, jint id, jfloatArray data, jint count) {
    if (count < 1 || count > kbp::Limits::kMaxBoxes) return JNI_FALSE;
    std::vector<float> d;
    if (!floats(e, data, count * 9, d)) return JNI_FALSE;
    return kbp::replaceBoxes(W(h), id, d.data(), count) ? JNI_TRUE : JNI_FALSE;
}
FN(jboolean, replaceMesh)(JNIEnv* e, jclass, jlong h, jint id, jfloatArray verts, jint nVerts, jintArray idx, jint nTris) {
    if (nVerts < 3 || nVerts > kbp::Limits::kMaxVerts || nTris < 1 || nTris > kbp::Limits::kMaxTris) return JNI_FALSE;
    std::vector<float> v;
    std::vector<int> i;
    if (!floats(e, verts, nVerts * 3, v) || !ints(e, idx, nTris * 3, i)) return JNI_FALSE;
    return kbp::replaceMesh(W(h), id, v.data(), nVerts, i.data(), nTris) ? JNI_TRUE : JNI_FALSE;
}
FN(jboolean, poseStatic)(JNIEnv* e, jclass, jlong h, jint id, jfloatArray data) {
    std::vector<float> d;
    if (!floats(e, data, 9, d)) return JNI_FALSE;
    return kbp::poseStatic(W(h), id, d.data()) ? JNI_TRUE : JNI_FALSE;
}
FN(jboolean, staticBounds)(JNIEnv* e, jclass, jlong h, jint id, jfloatArray out) {
    float b[6];
    if (!out || e->GetArrayLength(out) < 6 || !kbp::staticBounds(W(h), id, b)) return JNI_FALSE;
    e->SetFloatArrayRegion(out, 0, 6, b);
    return JNI_TRUE;
}
FN(jint, addMesh)(JNIEnv* e, jclass, jlong h, jfloatArray verts, jint nVerts, jintArray idx, jint nTris, jfloat friction, jfloat rest) {
    if (nVerts < 3 || nVerts > kbp::Limits::kMaxVerts || nTris < 1 || nTris > kbp::Limits::kMaxTris) return -1;
    std::vector<float> v;
    std::vector<int> i;
    if (!floats(e, verts, nVerts * 3, v) || !ints(e, idx, nTris * 3, i)) return -1;
    return kbp::addMesh(W(h), v.data(), nVerts, i.data(), nTris, friction, rest);
}
// 12.1.0 beta 37: addMesh that takes the script's lists as they are (doubles) and converts them here. The conversion of 22801 vertices and
// 135000 indices took 251 ms in Kotlin on the Redmi 9C (cold code, 100% processor); here it is a few milliseconds.
// Returns -2 when a number is not finite, -1 for any other failure (the same as addMesh), else the body id.
FN(jint, addMeshD)(JNIEnv* e, jclass, jlong h, jdoubleArray verts, jdoubleArray idx, jfloat friction, jfloat rest) {
    if (!verts || !idx) return -1;
    const jsize nv3 = e->GetArrayLength(verts);
    const jsize ni = e->GetArrayLength(idx);
    if (nv3 % 3 != 0 || ni % 3 != 0) return -1;
    const int nVerts = nv3 / 3;
    const int nTris = ni / 3;
    if (nVerts < 3 || nVerts > kbp::Limits::kMaxVerts || nTris < 1 || nTris > kbp::Limits::kMaxTris) return -1;
    std::vector<float> v;
    std::vector<int> i;
    if (!floatsFromDoubles(e, verts, nv3, v) || !intsFromDoubles(e, idx, ni, i)) return -2;
    return kbp::addMesh(W(h), v.data(), nVerts, i.data(), nTris, friction, rest);
}
FN(jint, addBody)(JNIEnv* e, jclass, jlong h, jint shape, jfloat a, jfloat b, jfloat c, jint motion,
                  jfloatArray pos, jfloatArray rot, jfloatArray params) {
    std::vector<float> p, r, pr;
    if (!floats(e, pos, 3, p) || !floats(e, rot, 3, r) || !floats(e, params, 7, pr)) return -1;
    return kbp::addBody(W(h), shape, a, b, c, motion, p.data(), r.data(), pr.data());
}
FN(jint, addCharacter)(JNIEnv* e, jclass, jlong h, jfloat radius, jfloat height, jfloatArray pos, jfloat slope, jfloat step) {
    std::vector<float> p;
    if (!floats(e, pos, 3, p)) return -1;
    return kbp::addCharacter(W(h), radius, height, p.data(), slope, step);
}
FN(jboolean, remove)(JNIEnv*, jclass, jlong h, jint id) { return kbp::remove(W(h), id); }
FN(jboolean, characterMove)(JNIEnv*, jclass, jlong h, jint id, jfloat vx, jfloat vz, jfloat jump) { return kbp::characterMove(W(h), id, vx, vz, jump); }
FN(jboolean, characterState)(JNIEnv* e, jclass, jlong h, jint id, jfloatArray out) {
    if (!out || e->GetArrayLength(out) < 7) return JNI_FALSE;
    float o[7];
    if (!kbp::characterState(W(h), id, o)) return JNI_FALSE;
    e->SetFloatArrayRegion(out, 0, 7, o);
    return JNI_TRUE;
}
FN(jboolean, teleport)(JNIEnv*, jclass, jlong h, jint id, jfloat x, jfloat y, jfloat z) { return kbp::teleport(W(h), id, x, y, z); }
FN(jboolean, setVelocity)(JNIEnv*, jclass, jlong h, jint id, jfloat x, jfloat y, jfloat z) { return kbp::setVelocity(W(h), id, x, y, z); }
FN(jboolean, getVelocity)(JNIEnv* e, jclass, jlong h, jint id, jfloatArray out) {
    if (!out || e->GetArrayLength(out) < 3) return JNI_FALSE;
    float o[3];
    if (!kbp::getVelocity(W(h), id, o)) return JNI_FALSE;
    e->SetFloatArrayRegion(out, 0, 3, o);
    return JNI_TRUE;
}
FN(jboolean, impulse)(JNIEnv*, jclass, jlong h, jint id, jfloat x, jfloat y, jfloat z) { return kbp::impulse(W(h), id, x, y, z); }
FN(jboolean, moveKinematic)(JNIEnv* e, jclass, jlong h, jint id, jfloatArray pos, jfloatArray rot, jfloat dt) {
    std::vector<float> p, r;
    if (!floats(e, pos, 3, p) || !floats(e, rot, 3, r)) return JNI_FALSE;
    return kbp::moveKinematic(W(h), id, p.data(), r.data(), dt);
}
FN(jint, step)(JNIEnv*, jclass, jlong h, jfloat dt) { return kbp::step(W(h), dt); }
FN(jint, poses)(JNIEnv* e, jclass, jlong h, jintArray ids, jint n, jfloatArray out) {
    if (n < 0 || n > kbp::Limits::kMaxBodies || !out || e->GetArrayLength(out) < n * 7) return 0;
    std::vector<int> i;
    if (!ints(e, ids, n, i)) return 0;
    std::vector<float> o(n * 7);
    int ok = kbp::poses(W(h), i.data(), n, o.data());
    e->SetFloatArrayRegion(out, 0, n * 7, o.data());
    return ok;
}
FN(jint, raycast)(JNIEnv* e, jclass, jlong h, jfloat ox, jfloat oy, jfloat oz, jfloat dx, jfloat dy, jfloat dz, jfloat maxDist, jfloatArray out) {
    if (!out || e->GetArrayLength(out) < 7) return -1;
    float o[3] = {ox, oy, oz}, d[3] = {dx, dy, dz}, r[7];
    int id = kbp::raycast(W(h), o, d, maxDist, r);
    if (id >= 0) e->SetFloatArrayRegion(out, 0, 7, r);
    return id;
}
FN(jint, drainContacts)(JNIEnv* e, jclass, jlong h, jintArray ids, jfloatArray pts, jint max) {
    if (max < 1 || !ids || !pts || e->GetArrayLength(ids) < max * 2 || e->GetArrayLength(pts) < max * 3) return 0;
    std::vector<int> i(max * 2);
    std::vector<float> p(max * 3);
    int n = kbp::drainContacts(W(h), i.data(), p.data(), max);
    if (n > 0) {
        e->SetIntArrayRegion(ids, 0, n * 2, i.data());
        e->SetFloatArrayRegion(pts, 0, n * 3, p.data());
    }
    return n;
}
FN(void, stats)(JNIEnv* e, jclass, jlong h, jintArray out) {
    if (!out || e->GetArrayLength(out) < 3) return;
    int o[3] = {0, 0, 0};
    kbp::stats(W(h), o);
    e->SetIntArrayRegion(out, 0, 3, o);
}

// ---- 12.2.0 beta 86: the rest of Jolt for mods and for MCP ------------------------------------------------------------
FN(jboolean, bodyInfo)(JNIEnv* e, jclass, jlong h, jint id, jfloatArray out) {
    const int n = kbp::Limits::kInfoFloats;
    if (!out || e->GetArrayLength(out) < n) return JNI_FALSE;
    float o[kbp::Limits::kInfoFloats];
    if (!kbp::bodyInfo(W(h), id, o)) return JNI_FALSE;
    e->SetFloatArrayRegion(out, 0, n, o);
    return JNI_TRUE;
}
FN(jint, snapshot)(JNIEnv* e, jclass, jlong h, jintArray ids, jfloatArray out, jint max) {
    const int k = kbp::Limits::kInfoFloats;
    if (max < 1 || max > kbp::Limits::kMaxBodies || !ids || !out || e->GetArrayLength(ids) < max || e->GetArrayLength(out) < max * k) return 0;
    std::vector<int> i(max);
    std::vector<float> o((size_t)max * k);
    int n = kbp::snapshot(W(h), i.data(), o.data(), max);
    if (n > 0) {
        e->SetIntArrayRegion(ids, 0, n, i.data());
        e->SetFloatArrayRegion(out, 0, n * k, o.data());
    }
    return n;
}
FN(jboolean, setProp)(JNIEnv*, jclass, jlong h, jint id, jint prop, jfloat x, jfloat y, jfloat z) { return kbp::setProp(W(h), id, prop, x, y, z); }
FN(jboolean, forceAt)(JNIEnv* e, jclass, jlong h, jint id, jfloat fx, jfloat fy, jfloat fz, jfloat px, jfloat py, jfloat pz, jboolean impulse) {
    (void)e;
    float f[3] = {fx, fy, fz}, p[3] = {px, py, pz};
    return kbp::forceAt(W(h), id, f, p, impulse != JNI_FALSE);
}
static jint contactsOut(JNIEnv* e, jintArray ids, jfloatArray vals, jint max, bool recent, jlong h) {
    if (max < 1 || max > 4096 || !ids || !vals || e->GetArrayLength(ids) < max * 2 || e->GetArrayLength(vals) < max * 8) return 0;
    std::vector<int> i(max * 2);
    std::vector<float> v(max * 8);
    int n = recent ? kbp::recentContacts(W(h), i.data(), v.data(), max) : kbp::drainContactsEx(W(h), i.data(), v.data(), max);
    if (n > 0) {
        e->SetIntArrayRegion(ids, 0, n * 2, i.data());
        e->SetFloatArrayRegion(vals, 0, n * 8, v.data());
    }
    return n;
}
FN(jint, drainContactsEx)(JNIEnv* e, jclass, jlong h, jintArray ids, jfloatArray vals, jint max) { return contactsOut(e, ids, vals, max, false, h); }
FN(jint, recentContacts)(JNIEnv* e, jclass, jlong h, jintArray ids, jfloatArray vals, jint max) { return contactsOut(e, ids, vals, max, true, h); }
FN(jint, raycastAll)(JNIEnv* e, jclass, jlong h, jfloat ox, jfloat oy, jfloat oz, jfloat dx, jfloat dy, jfloat dz, jfloat maxDist, jintArray ids, jfloatArray out, jint max) {
    if (max < 1 || max > 1024 || !ids || !out || e->GetArrayLength(ids) < max || e->GetArrayLength(out) < max * 7) return 0;
    float o[3] = {ox, oy, oz}, d[3] = {dx, dy, dz};
    std::vector<int> i(max);
    std::vector<float> r((size_t)max * 7);
    int n = kbp::raycastAll(W(h), o, d, maxDist, i.data(), r.data(), max);
    if (n > 0) {
        e->SetIntArrayRegion(ids, 0, n, i.data());
        e->SetFloatArrayRegion(out, 0, n * 7, r.data());
    }
    return n;
}
FN(jint, overlapSphere)(JNIEnv* e, jclass, jlong h, jfloat x, jfloat y, jfloat z, jfloat r, jintArray ids, jint max) {
    if (max < 1 || max > 4096 || !ids || e->GetArrayLength(ids) < max) return 0;
    std::vector<int> i(max);
    int n = kbp::overlapSphere(W(h), x, y, z, r, i.data(), max);
    if (n > 0) e->SetIntArrayRegion(ids, 0, n, i.data());
    return n;
}
FN(jint, addHull)(JNIEnv* e, jclass, jlong h, jfloatArray pts, jint n, jint motion, jfloatArray pos, jfloatArray rot, jfloatArray params) {
    if (n < 4 || n > 4096) return -1;
    std::vector<float> v, p, r, pr;
    if (!floats(e, pts, n * 3, v) || !floats(e, pos, 3, p) || !floats(e, rot, 3, r) || !floats(e, params, 7, pr)) return -1;
    return kbp::addHull(W(h), v.data(), n, motion, p.data(), r.data(), pr.data());
}
FN(jint, addCompound)(JNIEnv* e, jclass, jlong h, jfloatArray boxes, jint count, jint motion, jfloatArray pos, jfloatArray rot, jfloatArray params) {
    if (count < 1 || count > kbp::Limits::kMaxBoxes) return -1;
    std::vector<float> d, p, r, pr;
    if (!floats(e, boxes, count * 9, d) || !floats(e, pos, 3, p) || !floats(e, rot, 3, r) || !floats(e, params, 7, pr)) return -1;
    return kbp::addCompound(W(h), d.data(), count, motion, p.data(), r.data(), pr.data());
}
FN(jint, addConstraint)(JNIEnv* e, jclass, jlong h, jint type, jint a, jint b, jfloatArray p) {
    std::vector<float> v;
    if (!floats(e, p, 16, v)) return -1;
    return kbp::addConstraint(W(h), type, a, b, v.data());
}
FN(jboolean, removeConstraint)(JNIEnv*, jclass, jlong h, jint id) { return kbp::removeConstraint(W(h), id); }
FN(jboolean, constraintCmd)(JNIEnv*, jclass, jlong h, jint id, jint cmd, jfloat x) { return kbp::constraintCmd(W(h), id, cmd, x); }
FN(jboolean, constraintInfo)(JNIEnv* e, jclass, jlong h, jint id, jintArray meta, jfloatArray val) {
    if (!meta || !val || e->GetArrayLength(meta) < 4 || e->GetArrayLength(val) < 1) return JNI_FALSE;
    int m[4];
    float v = 0.f;
    if (!kbp::constraintInfo(W(h), id, m, &v)) return JNI_FALSE;
    e->SetIntArrayRegion(meta, 0, 4, m);
    e->SetFloatArrayRegion(val, 0, 1, &v);
    return JNI_TRUE;
}
FN(jint, listConstraints)(JNIEnv* e, jclass, jlong h, jintArray ids, jintArray meta, jfloatArray vals, jint max) {
    if (max < 1 || max > kbp::Limits::kMaxConstraints || !ids || !meta || !vals || e->GetArrayLength(ids) < max || e->GetArrayLength(meta) < max * 4 || e->GetArrayLength(vals) < max) return 0;
    std::vector<int> i(max), m(max * 4);
    std::vector<float> v(max);
    int n = kbp::listConstraints(W(h), i.data(), m.data(), v.data(), max);
    if (n > 0) {
        e->SetIntArrayRegion(ids, 0, n, i.data());
        e->SetIntArrayRegion(meta, 0, n * 4, m.data());
        e->SetFloatArrayRegion(vals, 0, n, v.data());
    }
    return n;
}
FN(jint, addVehicle)(JNIEnv* e, jclass, jlong h, jint body, jint kind, jfloatArray wheels, jint n, jfloatArray params) {
    if (n < 2 || n > kbp::Limits::kMaxWheels) return -1;
    std::vector<float> w, p;
    if (!floats(e, wheels, n * 16, w) || !floats(e, params, 8, p)) return -1;
    return kbp::addVehicle(W(h), body, kind, w.data(), n, p.data());
}
FN(jboolean, vehicleDrive)(JNIEnv*, jclass, jlong h, jint id, jfloat f, jfloat s, jfloat l, jfloat r, jfloat b, jfloat hand) { return kbp::vehicleDrive(W(h), id, f, s, l, r, b, hand); }
FN(jint, vehicleState)(JNIEnv* e, jclass, jlong h, jint id, jfloatArray out, jint maxWheels) {
    const int n = kbp::Limits::kVehicleStateFloats;
    if (!out || e->GetArrayLength(out) < n) return -1;
    float o[kbp::Limits::kVehicleStateFloats];
    int w = kbp::vehicleState(W(h), id, o, maxWheels);
    if (w >= 0) e->SetFloatArrayRegion(out, 0, n, o);
    return w;
}
FN(jboolean, removeVehicle)(JNIEnv*, jclass, jlong h, jint id) { return kbp::removeVehicle(W(h), id); }
FN(jint, listVehicles)(JNIEnv* e, jclass, jlong h, jintArray ids, jintArray meta, jint max) {
    if (max < 1 || max > kbp::Limits::kMaxVehicles || !ids || !meta || e->GetArrayLength(ids) < max || e->GetArrayLength(meta) < max * 2) return 0;
    std::vector<int> i(max), m(max * 2);
    int n = kbp::listVehicles(W(h), i.data(), m.data(), max);
    if (n > 0) {
        e->SetIntArrayRegion(ids, 0, n, i.data());
        e->SetIntArrayRegion(meta, 0, n * 2, m.data());
    }
    return n;
}
