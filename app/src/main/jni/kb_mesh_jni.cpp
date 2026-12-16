// 12.2.0 beta 41: native mesh tools for the Model editor. xatlas (xatlas/, MIT) packs UV islands, see MeshAtlas.kt.
// 12.2.0 beta 42: meshoptimizer (meshoptimizer/, MIT) reduces triangles, see MeshReduce.kt.
#include <jni.h>
#include <stdint.h>
#include <vector>
#include "xatlas.h"
#include "kb_reduce.h"

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_expressive_keyboard_MeshAtlas_nativePack(JNIEnv *env, jobject, jfloatArray jpoints, jintArray jcounts, jint size, jint padding) {
    const jsize floats = env->GetArrayLength(jpoints);
    const jsize islands = env->GetArrayLength(jcounts);
    if (floats < 6 || islands < 1) return nullptr;
    std::vector<float> uv(floats);
    env->GetFloatArrayRegion(jpoints, 0, floats, uv.data());
    std::vector<jint> counts(islands);
    env->GetIntArrayRegion(jcounts, 0, islands, counts.data());

    // every outline is convex, so a fan of triangles covers it
    std::vector<uint32_t> indices, material;
    uint32_t first = 0;
    for (jsize i = 0; i < islands; i++) {
        const uint32_t n = (uint32_t)counts[i];
        if (counts[i] < 3 || (first + n) * 2 > (uint32_t)floats) return nullptr;
        for (uint32_t k = 1; k + 1 < n; k++) {
            indices.push_back(first);
            indices.push_back(first + k);
            indices.push_back(first + k + 1);
            material.push_back((uint32_t)i);
        }
        first += n;
    }
    if (first * 2 != (uint32_t)floats) return nullptr;

    xatlas::Atlas *atlas = xatlas::Create();
    xatlas::UvMeshDecl decl;
    decl.vertexUvData = uv.data();
    decl.vertexStride = 2 * sizeof(float);
    decl.vertexCount = first;
    decl.indexData = indices.data();
    decl.indexCount = (uint32_t)indices.size();
    decl.indexFormat = xatlas::IndexFormat::UInt32;
    decl.faceMaterialData = material.data();

    jfloatArray result = nullptr;
    if (xatlas::AddUvMesh(atlas, decl) == xatlas::AddMeshError::Success) {
        xatlas::ComputeCharts(atlas);
        xatlas::PackOptions options;
        options.padding = (uint32_t)padding;
        options.texelsPerUnit = 1.0f;
        // make everything smaller until it fits one picture
        for (int attempt = 0; attempt < 60; attempt++) {
            xatlas::PackCharts(atlas, options);
            if (atlas->meshCount == 1 && atlas->width <= (uint32_t)size && atlas->height <= (uint32_t)size) {
                const xatlas::Mesh &mesh = atlas->meshes[0];
                bool placed = mesh.vertexCount == first;
                for (uint32_t v = 0; placed && v < first; v++) {
                    placed = mesh.vertexArray[v].chartIndex >= 0;
                    uv[v * 2] = mesh.vertexArray[v].uv[0];
                    uv[v * 2 + 1] = mesh.vertexArray[v].uv[1];
                }
                if (placed) {
                    result = env->NewFloatArray(floats);
                    if (result != nullptr) env->SetFloatArrayRegion(result, 0, floats, uv.data());
                }
                break;
            }
            options.texelsPerUnit *= 0.93f;
        }
    }
    xatlas::Destroy(atlas);
    return result;
}

// tris: a, b, c of every triangle. groups: the group number of every triangle. Gives a, b, c, group for every triangle that is left, or null.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_expressive_keyboard_MeshReduce_nativeReduce(JNIEnv *env, jobject, jfloatArray jpos, jint pointCount, jintArray jtris, jintArray jgroups, jint groupCount, jfloat ratio) {
    const jsize floats = env->GetArrayLength(jpos);
    const jsize ints = env->GetArrayLength(jtris);
    const jsize triCount = env->GetArrayLength(jgroups);
    if (pointCount < 1 || (jlong)pointCount * 3 > floats || triCount < 1 || ints != triCount * 3 || groupCount < 1) return nullptr;
    std::vector<float> pos((size_t)pointCount * 3);
    env->GetFloatArrayRegion(jpos, 0, pointCount * 3, pos.data());
    std::vector<uint32_t> tris(ints), groups(triCount);
    env->GetIntArrayRegion(jtris, 0, ints, (jint *)tris.data());
    env->GetIntArrayRegion(jgroups, 0, triCount, (jint *)groups.data());
    std::vector<uint32_t> out;
    if (!kbReduce(pos.data(), (uint32_t)pointCount, tris.data(), (uint32_t)triCount, groups.data(), (uint32_t)groupCount, ratio, out)) return nullptr;
    jintArray result = env->NewIntArray((jsize)out.size());
    if (result != nullptr) env->SetIntArrayRegion(result, 0, (jsize)out.size(), (const jint *)out.data());
    return result;
}
