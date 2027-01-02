// JNI side of kb_nav: com.expressive.keyboard.NavNative. Arrays are copied in and out; no raw pointer is kept after a call.
#include <jni.h>

#include <string>
#include <vector>

#include "kb_nav.h"

#define FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_expressive_keyboard_NavNative_##name

static inline kbn::Ref* R(jlong h) { return reinterpret_cast<kbn::Ref*>(h); }
static inline kbn::Nav* N(jlong h) {
    kbn::Ref* r = R(h);
    return (r && *r) ? r->get() : nullptr;
}

namespace {
// the first `need` floats of an array, false when it is shorter
bool floats(JNIEnv* e, jfloatArray a, int need, std::vector<float>& out) {
    if (!a || e->GetArrayLength(a) < need) return false;
    out.resize(static_cast<size_t>(need));
    e->GetFloatArrayRegion(a, 0, need, out.data());
    return true;
}
}  // namespace

// cfg: cell, cellHeight, radius, height, climb, slope, tileSize, maxNodes, minRegion, mergeRegion, edgeLen, edgeError, detail (0 or 1)
FN(jlong, create)(JNIEnv* e, jclass, jfloatArray cfg) {
    std::vector<float> v;
    if (!floats(e, cfg, 13, v)) return 0;
    kbn::Config c;
    c.cell = v[0];
    c.cellHeight = v[1];
    c.radius = v[2];
    c.height = v[3];
    c.climb = v[4];
    c.slope = v[5];
    c.tileSize = static_cast<int>(v[6]);
    c.maxNodes = static_cast<int>(v[7]);
    c.minRegion = static_cast<int>(v[8]);
    c.mergeRegion = static_cast<int>(v[9]);
    c.edgeLen = v[10];
    c.edgeError = v[11];
    c.detail = v[12] != 0.f;
    return reinterpret_cast<jlong>(kbn::create(c));
}

FN(void, destroy)(JNIEnv*, jclass, jlong h) { kbn::destroy(R(h)); }

// The script's two flat lists as they are (doubles), checked and converted in native code. 0 ok, -1 bad, -2 baking, -3 limit.
FN(jint, addMeshD)(JNIEnv* e, jclass, jlong h, jdoubleArray verts, jdoubleArray idx) {
    kbn::Nav* n = N(h);
    if (!n || !verts || !idx) return -1;
    const jsize nv = e->GetArrayLength(verts);
    const jsize ni = e->GetArrayLength(idx);
    if (nv < 9 || nv % 3 != 0 || ni < 3 || ni % 3 != 0) return -1;
    jdouble* v = e->GetDoubleArrayElements(verts, nullptr);
    jdouble* i = e->GetDoubleArrayElements(idx, nullptr);
    int rc = -1;
    if (v && i) rc = kbn::addMeshD(*n, v, nv / 3, i, ni);
    if (v) e->ReleaseDoubleArrayElements(verts, v, JNI_ABORT);
    if (i) e->ReleaseDoubleArrayElements(idx, i, JNI_ABORT);
    return rc;
}

FN(jint, addBoxes)(JNIEnv* e, jclass, jlong h, jfloatArray data, jint count) {
    kbn::Nav* n = N(h);
    if (!n || count < 1 || count > kbn::Limits::kMaxBoxes) return -1;
    std::vector<float> d;
    if (!floats(e, data, count * 9, d)) return -1;
    return kbn::addBoxes(*n, d.data(), count);
}

FN(jint, addBlockers)(JNIEnv* e, jclass, jlong h, jfloatArray data, jint count) {
    kbn::Nav* n = N(h);
    if (!n || count < 1 || count > kbn::Limits::kMaxBoxes) return -1;
    std::vector<float> d;
    if (!floats(e, data, count * 10, d)) return -1;
    return kbn::addBlockers(*n, d.data(), count);
}

FN(jint, addAreas)(JNIEnv* e, jclass, jlong h, jfloatArray data) {
    kbn::Nav* n = N(h);
    if (!n || !data) return -1;
    const int len = e->GetArrayLength(data);
    std::vector<float> d;
    if (len > 100000 || !floats(e, data, len, d)) return -1;
    return kbn::addAreas(*n, d.data(), len);
}

FN(jint, addLinks)(JNIEnv* e, jclass, jlong h, jfloatArray data, jint count) {
    kbn::Nav* n = N(h);
    std::vector<float> d;
    if (!n || count < 1 || count > 1024 || !floats(e, data, count * 9, d)) return -1;
    return kbn::addLinks(*n, d.data(), count);
}

FN(void, setCosts)(JNIEnv* e, jclass, jlong h, jfloatArray data) {
    kbn::Nav* n = N(h);
    std::vector<float> d;
    if (n && floats(e, data, 8, d)) kbn::setCosts(*n, d.data(), 8);
}

FN(jint, rebake)(JNIEnv*, jclass, jlong h, jfloat minx, jfloat minz, jfloat maxx, jfloat maxz) {
    kbn::Nav* n = N(h);
    return n ? kbn::rebake(*n, minx, minz, maxx, maxz) : -1;
}

FN(jbyteArray, save)(JNIEnv* e, jclass, jlong h) {
    kbn::Nav* n = N(h);
    if (!n) return nullptr;
    const std::vector<unsigned char> v = kbn::save(*n);
    if (v.empty()) return nullptr;
    jbyteArray out = e->NewByteArray(static_cast<jsize>(v.size()));
    if (out) e->SetByteArrayRegion(out, 0, static_cast<jsize>(v.size()), reinterpret_cast<const jbyte*>(v.data()));
    return out;
}

FN(jint, load)(JNIEnv* e, jclass, jlong h, jbyteArray data) {
    kbn::Nav* n = N(h);
    if (!n || !data) return -1;
    const jsize len = e->GetArrayLength(data);
    std::vector<unsigned char> v(static_cast<size_t>(len));
    e->GetByteArrayRegion(data, 0, len, reinterpret_cast<jbyte*>(v.data()));
    return kbn::load(*n, v.data(), v.size());
}

FN(jfloatArray, polygons)(JNIEnv* e, jclass, jlong h) {
    kbn::Nav* n = N(h);
    if (!n) return nullptr;
    std::vector<float> v;
    kbn::polygons(*n, v);
    jfloatArray out = e->NewFloatArray(static_cast<jsize>(v.size()));
    if (out && !v.empty()) e->SetFloatArrayRegion(out, 0, static_cast<jsize>(v.size()), v.data());
    return out;
}

FN(jboolean, clearShapes)(JNIEnv*, jclass, jlong h) {
    kbn::Nav* n = N(h);
    return (n && kbn::clearShapes(*n)) ? JNI_TRUE : JNI_FALSE;
}

FN(jboolean, clear)(JNIEnv*, jclass, jlong h) {
    kbn::Nav* n = N(h);
    return (n && kbn::clear(*n)) ? JNI_TRUE : JNI_FALSE;
}

// 0 started (or done when wait), -1 no geometry, -2 already baking, -3 no thread
FN(jint, bake)(JNIEnv*, jclass, jlong h, jboolean wait) {
    kbn::Ref* r = R(h);
    if (!r || !*r) return -1;
    return kbn::bake(*r, wait != JNI_FALSE);
}

// out: state, tiles done, tiles in total, ms of the last finished bake (-1 none)
FN(void, status)(JNIEnv* e, jclass, jlong h, jintArray out) {
    kbn::Nav* n = N(h);
    if (!n || !out || e->GetArrayLength(out) < 4) return;
    int v[4];
    kbn::status(*n, &v[0], &v[1], &v[2], &v[3]);
    e->SetIntArrayRegion(out, 0, 4, v);
}

FN(jstring, errorText)(JNIEnv* e, jclass, jlong h) {
    kbn::Nav* n = N(h);
    if (!n) return nullptr;
    const std::string s = kbn::error(*n);
    return s.empty() ? nullptr : e->NewStringUTF(s.c_str());
}

// in: start xyz, goal xyz, half extents xyz. pts gets maxPts points (xyz each); info: how many points, the length.
FN(jint, find)(JNIEnv* e, jclass, jlong h, jfloatArray in, jint maxPts, jfloatArray pts, jfloatArray info) {
    kbn::Nav* n = N(h);
    std::vector<float> v;
    if (!n || !floats(e, in, 9, v) || maxPts < 2 || !pts || !info || e->GetArrayLength(info) < 2) return kbn::kBadArg;
    if (maxPts > kbn::Limits::kMaxPoints) maxPts = kbn::Limits::kMaxPoints;
    if (e->GetArrayLength(pts) < maxPts * 3) return kbn::kBadArg;
    std::vector<float> p(static_cast<size_t>(maxPts) * 3);
    int count = 0;
    float length = 0.f;
    std::vector<unsigned char> kinds(static_cast<size_t>(maxPts), 0);
    const int rc = kbn::find(*n, &v[0], &v[3], &v[6], maxPts, p.data(), &count, &length, kinds.data());
    if (rc == kbn::kOk || rc == kbn::kPartial) {
        e->SetFloatArrayRegion(pts, 0, count * 3, p.data());
        const float meta[2] = {static_cast<float>(count), length};
        e->SetFloatArrayRegion(info, 0, 2, meta);
        if (e->GetArrayLength(info) >= 2 + count) {
            const std::vector<float> k(kinds.begin(), kinds.begin() + count);
            if (count > 0) e->SetFloatArrayRegion(info, 2, count, k.data());
        }
    }
    return rc;
}

// in: x y z, half extents xyz
FN(jboolean, nearest)(JNIEnv* e, jclass, jlong h, jfloatArray in, jfloatArray out) {
    kbn::Nav* n = N(h);
    std::vector<float> v;
    if (!n || !floats(e, in, 6, v) || !out || e->GetArrayLength(out) < 3) return JNI_FALSE;
    float p[3];
    if (!kbn::nearest(*n, &v[0], &v[3], p)) return JNI_FALSE;
    e->SetFloatArrayRegion(out, 0, 3, p);
    return JNI_TRUE;
}

// in: x y z, radius, half extents xyz
FN(jboolean, randomPoint)(JNIEnv* e, jclass, jlong h, jfloatArray in, jfloatArray out) {
    kbn::Nav* n = N(h);
    std::vector<float> v;
    if (!n || !floats(e, in, 7, v) || !out || e->GetArrayLength(out) < 3) return JNI_FALSE;
    float p[3];
    if (!kbn::randomPoint(*n, &v[0], v[3], &v[4], p)) return JNI_FALSE;
    e->SetFloatArrayRegion(out, 0, 3, p);
    return JNI_TRUE;
}

// in: start xyz, goal xyz, half extents xyz. out: reached (1 or 0), then the end point xyz
FN(jint, walk)(JNIEnv* e, jclass, jlong h, jfloatArray in, jfloatArray out) {
    kbn::Nav* n = N(h);
    std::vector<float> v;
    if (!n || !floats(e, in, 9, v) || !out || e->GetArrayLength(out) < 4) return kbn::kBadArg;
    float o[4];
    const int rc = kbn::walk(*n, &v[0], &v[3], &v[6], o);
    if (rc == kbn::kOk) e->SetFloatArrayRegion(out, 0, 4, o);
    return rc;
}

// out: tiles, polygons, geometry vertices, geometry triangles, navmesh KB
FN(void, stats)(JNIEnv* e, jclass, jlong h, jintArray out) {
    kbn::Nav* n = N(h);
    if (!n || !out || e->GetArrayLength(out) < 5) return;
    int v[5];
    kbn::stats(*n, v);
    e->SetIntArrayRegion(out, 0, 5, v);
}
