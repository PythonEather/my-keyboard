// JNI side of kb_bake: com.expressive.keyboard.BakeNative. Arrays are copied in and out; no raw pointer is kept after a call.
#include <jni.h>

#include <string>
#include <vector>

#include "kb_bake.h"

#define FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_expressive_keyboard_BakeNative_##name

static inline kbb::Ref* R(jlong h) { return reinterpret_cast<kbb::Ref*>(h); }
static inline kbb::Bake* B(jlong h) {
    kbb::Ref* r = R(h);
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

// cfg: samples, bounces, threads, smooth, skyTop xyz, skyBottom xyz, ambient xyz, exposure
FN(jlong, create)(JNIEnv* e, jclass, jfloatArray cfg) {
    std::vector<float> v;
    if (!floats(e, cfg, 14, v)) return 0;
    kbb::Config c;
    c.samples = static_cast<int>(v[0]);
    c.bounces = static_cast<int>(v[1]);
    c.threads = static_cast<int>(v[2]);
    c.smooth = static_cast<int>(v[3]);
    for (int i = 0; i < 3; i++) {
        c.skyTop[i] = v[4 + i];
        c.skyBottom[i] = v[7 + i];
        c.ambient[i] = v[10 + i];
    }
    c.exposure = v[13];
    return reinterpret_cast<jlong>(kbb::create(c));
}

FN(void, destroy)(JNIEnv*, jclass, jlong h) { kbb::destroy(R(h)); }

// data: origin xyz, u xyz, v xyz, albedo rgb. Returns the surface number, or -1 bad, -2 baking, -3 limit.
FN(jint, addSurface)(JNIEnv* e, jclass, jlong h, jfloatArray data, jint w, jint ht) {
    kbb::Bake* b = B(h);
    std::vector<float> d;
    if (!b || !floats(e, data, 12, d)) return -1;
    return kbb::addSurface(*b, &d[0], &d[3], &d[6], &d[9], w, ht);
}

FN(jint, addBoxes)(JNIEnv* e, jclass, jlong h, jfloatArray data, jint count, jfloatArray albedo) {
    kbb::Bake* b = B(h);
    std::vector<float> d, a;
    if (!b || count < 1 || count > kbb::Limits::kMaxBoxes) return -1;
    if (!floats(e, data, count * 9, d) || !floats(e, albedo, 3, a)) return -1;
    return kbb::addBoxes(*b, d.data(), count, a.data());
}

// The script's two flat lists as they are (doubles), checked and converted in native code.
FN(jint, addMeshD)(JNIEnv* e, jclass, jlong h, jdoubleArray verts, jdoubleArray idx, jfloatArray albedo) {
    kbb::Bake* b = B(h);
    std::vector<float> a;
    if (!b || !verts || !idx || !floats(e, albedo, 3, a)) return -1;
    const jsize nv = e->GetArrayLength(verts);
    const jsize ni = e->GetArrayLength(idx);
    if (nv < 9 || nv % 3 != 0 || ni < 3 || ni % 3 != 0) return -1;
    jdouble* v = e->GetDoubleArrayElements(verts, nullptr);
    jdouble* i = e->GetDoubleArrayElements(idx, nullptr);
    int rc = -1;
    if (v && i) rc = kbb::addMeshD(*b, v, nv / 3, i, ni, a.data());
    if (v) e->ReleaseDoubleArrayElements(verts, v, JNI_ABORT);
    if (i) e->ReleaseDoubleArrayElements(idx, i, JNI_ABORT);
    return rc;
}

// vec and color: three floats each
FN(jint, addLight)(JNIEnv* e, jclass, jlong h, jint type, jfloatArray vec, jfloatArray color, jfloat range) {
    kbb::Bake* b = B(h);
    std::vector<float> v, c;
    if (!b || !floats(e, vec, 3, v) || !floats(e, color, 3, c)) return -1;
    return kbb::addLight(*b, type, v.data(), c.data(), range);
}

FN(jboolean, clear)(JNIEnv*, jclass, jlong h) {
    kbb::Bake* b = B(h);
    return (b && kbb::clear(*b)) ? JNI_TRUE : JNI_FALSE;
}

// 0 started (or done when wait), -1 nothing to bake, -2 already running, -3 no thread
FN(jint, start)(JNIEnv*, jclass, jlong h, jboolean wait) {
    kbb::Ref* r = R(h);
    if (!r || !*r) return -1;
    return kbb::start(*r, wait != JNI_FALSE);
}

FN(void, cancel)(JNIEnv*, jclass, jlong h) {
    kbb::Bake* b = B(h);
    if (b) kbb::cancel(*b);
}

// out: state, tiles done, tiles in total, ms of the last finished bake (-1 none)
FN(void, status)(JNIEnv* e, jclass, jlong h, jintArray out) {
    kbb::Bake* b = B(h);
    if (!b || !out || e->GetArrayLength(out) < 4) return;
    int v[4];
    kbb::status(*b, &v[0], &v[1], &v[2], &v[3]);
    e->SetIntArrayRegion(out, 0, 4, v);
}

FN(jstring, errorText)(JNIEnv* e, jclass, jlong h) {
    kbb::Bake* b = B(h);
    if (!b) return nullptr;
    const std::string s = kbb::error(*b);
    return s.empty() ? nullptr : e->NewStringUTF(s.c_str());
}

// out: width, height
FN(jboolean, surfaceSize)(JNIEnv* e, jclass, jlong h, jint i, jintArray out) {
    kbb::Bake* b = B(h);
    if (!b || !out || e->GetArrayLength(out) < 2) return JNI_FALSE;
    int w = 0, ht = 0;
    if (!kbb::surfaceSize(*b, i, &w, &ht)) return JNI_FALSE;
    const int v[2] = {w, ht};
    e->SetIntArrayRegion(out, 0, 2, v);
    return JNI_TRUE;
}

// out: width * height * 3 bytes, the first row is the bottom of the picture
FN(jboolean, copyPixels)(JNIEnv* e, jclass, jlong h, jint i, jbyteArray out) {
    kbb::Bake* b = B(h);
    if (!b || !out) return JNI_FALSE;
    const jsize len = e->GetArrayLength(out);
    std::vector<uint8_t> tmp(static_cast<size_t>(len));
    if (!kbb::copyPixels(*b, i, tmp.data(), len)) return JNI_FALSE;
    e->SetByteArrayRegion(out, 0, len, reinterpret_cast<const jbyte*>(tmp.data()));
    return JNI_TRUE;
}

// out: rays, triangles, BVH nodes, threads, ms, surfaces
FN(void, stats)(JNIEnv* e, jclass, jlong h, jdoubleArray out) {
    kbb::Bake* b = B(h);
    if (!b || !out || e->GetArrayLength(out) < 6) return;
    double v[6];
    kbb::stats(*b, v);
    e->SetDoubleArrayRegion(out, 0, 6, v);
}
