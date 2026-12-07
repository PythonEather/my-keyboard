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
