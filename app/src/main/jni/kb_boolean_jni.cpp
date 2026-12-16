// 12.2.0 beta 43: cut, join and intersect two parts with Manifold (manifold/, Apache-2.0), see MeshBoolean.kt.
#include <jni.h>
#include <stdint.h>
#include <string.h>
#include <exception>
#include <vector>
#include "manifold/manifold.h"

namespace {

// the first number of the answer; MeshBoolean.kt has the words for each
enum { KB_OK = 0, KB_OPEN_A = 1, KB_OPEN_B = 2, KB_APART = 3, KB_NOTHING = 4, KB_BIG = 5, KB_INSIDE_A = 6, KB_INSIDE_B = 7, KB_FAILED = 8 };

jintArray answer(JNIEnv *env, const std::vector<jint> &values) {
    jintArray result = env->NewIntArray((jsize)values.size());
    if (result != nullptr) env->SetIntArrayRegion(result, 0, (jsize)values.size(), values.data());
    return result;
}

jintArray status(JNIEnv *env, int code) { return answer(env, std::vector<jint>{code}); }

bool readShape(JNIEnv *env, jfloatArray jpos, jintArray jtris, jintArray jids, manifold::MeshGL &mesh) {
    const jsize floats = env->GetArrayLength(jpos);
    const jsize ints = env->GetArrayLength(jtris);
    const jsize tris = env->GetArrayLength(jids);
    if (floats < 9 || floats % 3 != 0 || tris < 1 || ints != tris * 3) return false;
    mesh.numProp = 3;
    mesh.vertProperties.resize(floats);
    env->GetFloatArrayRegion(jpos, 0, floats, mesh.vertProperties.data());
    mesh.triVerts.resize(ints);
    env->GetIntArrayRegion(jtris, 0, ints, (jint *)mesh.triVerts.data());
    mesh.faceID.resize(tris);
    env->GetIntArrayRegion(jids, 0, tris, (jint *)mesh.faceID.data());
    for (uint32_t v : mesh.triVerts) if (v >= (uint32_t)floats / 3) return false;
    return true;
}

} // namespace

// mode: 0 subtract, 1 join, 2 intersect. Answer: {0, point count, x, y, z of every point (float bits), a, b, c, face id of every triangle}, or {error code}.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_expressive_keyboard_MeshBoolean_nativeCombine(JNIEnv *env, jobject, jfloatArray apos, jintArray atris, jintArray aids,
                                                       jfloatArray bpos, jintArray btris, jintArray bids, jint mode, jint maxTris) {
    try {
        manifold::MeshGL meshA, meshB;
        if (!readShape(env, apos, atris, aids, meshA) || !readShape(env, bpos, btris, bids, meshB)) return status(env, KB_FAILED);
        // points in the same place along open edges count as one point
        const manifold::Manifold a(meshA.Merge());
        const manifold::Manifold b(meshB.Merge());
        if (a.Status() != manifold::Manifold::Error::NoError || a.IsEmpty()) return status(env, KB_OPEN_A);
        if (b.Status() != manifold::Manifold::Error::NoError || b.IsEmpty()) return status(env, KB_OPEN_B);
        if (a.Volume() < 0) return status(env, KB_INSIDE_A);
        if (b.Volume() < 0) return status(env, KB_INSIDE_B);
        if (mode != 1 && (a ^ b).IsEmpty()) return status(env, KB_APART);

        const manifold::Manifold made = mode == 0 ? a - b : mode == 1 ? a + b : a ^ b;
        if (made.Status() != manifold::Manifold::Error::NoError) return status(env, KB_FAILED);
        if (made.IsEmpty()) return status(env, KB_NOTHING);
        if (made.NumTri() > (size_t)maxTris) return status(env, KB_BIG);

        const manifold::MeshGL out = made.GetMeshGL();
        const size_t points = out.NumVert();
        const size_t triangles = out.NumTri();
        if (out.faceID.size() != triangles) return status(env, KB_FAILED);
        std::vector<uint32_t> same(points);
        for (size_t i = 0; i < points; i++) same[i] = (uint32_t)i;
        for (size_t i = 0; i < out.mergeFromVert.size(); i++) same[out.mergeFromVert[i]] = out.mergeToVert[i];

        std::vector<jint> values;
        values.reserve(2 + points * 3 + triangles * 4);
        values.push_back(KB_OK);
        values.push_back((jint)points);
        for (size_t i = 0; i < points; i++) {
            for (int k = 0; k < 3; k++) {
                const float x = out.vertProperties[i * out.numProp + k];
                jint bits;
                memcpy(&bits, &x, sizeof(bits));
                values.push_back(bits);
            }
        }
        for (size_t t = 0; t < triangles; t++) {
            for (int k = 0; k < 3; k++) values.push_back((jint)same[out.triVerts[t * 3 + k]]);
            values.push_back((jint)out.faceID[t]);
        }
        return answer(env, values);
    } catch (const std::exception &) {
        return status(env, KB_FAILED);
    } catch (...) {
        return status(env, KB_FAILED);
    }
}
