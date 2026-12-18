// 12.2.0 beta 61: GPU-friendly meshes and lower-detail copies for the 3D engine. meshoptimizer (meshoptimizer/, MIT) does the work, see MeshOptimize.kt.
// Plain C++ with no JNI, so a desktop test can build it.
#pragma once
#include <stddef.h>
#include <stdint.h>
#include <string.h>
#include <math.h>
#include <vector>
#include "meshoptimizer.h"

// vb: vertexCount vertices of strideFloats floats each (8: position 3, normal 3, uv 2; or 16: the same plus joints 4 and weights 4). idx: indexCount indices
// of triangles. Position is at float 0, normal and uv at floats 3 to 7.
// reorder: the triangles are put in the order the GPU's vertex cache likes, then the vertices in the order they are first used (vertices no triangle
// uses are dropped). vb and idx are changed in place, newCount is the number of vertices that are left. Not for a see-through part: the order of its
// triangles is part of how it looks.
// levels > 0: for every level, a copy of the triangles with about keep[level] of them (never more than 85% of the level before), using the vertices of
// vb after the reorder. error[level] is the most it may change the shape, as a share of the size of the model. lods[level] is empty when the level
// could not be made. False when the input is not valid.
inline bool kbOptimize(float *vb, uint32_t vertexCount, uint32_t strideFloats, uint32_t *idx, uint32_t indexCount, bool reorder,
                       uint32_t levels, const float *keep, const float *error, uint32_t &newCount, std::vector<std::vector<uint32_t> > &lods)
{
    lods.clear();
    newCount = vertexCount;
    if (vertexCount == 0 || indexCount == 0 || indexCount % 3 != 0 || levels > 4) return false;
    if (strideFloats != 8 && strideFloats != 16) return false;
    for (uint32_t i = 0; i < indexCount; i++) if (idx[i] >= vertexCount) return false;
    const size_t strideBytes = (size_t)strideFloats * sizeof(float);

    if (reorder) {
        std::vector<uint32_t> cached(indexCount);
        meshopt_optimizeVertexCache(cached.data(), idx, indexCount, vertexCount);
        memcpy(idx, cached.data(), (size_t)indexCount * sizeof(uint32_t));
        std::vector<float> fetched((size_t)vertexCount * strideFloats);
        // changes idx to the new vertex numbers, and puts the vertices in the order of their first use
        const size_t unique = meshopt_optimizeVertexFetch(fetched.data(), idx, indexCount, vb, vertexCount, strideBytes);
        if (unique == 0 || unique > vertexCount) return false;
        memcpy(vb, fetched.data(), unique * strideBytes);
        newCount = (uint32_t)unique;
    }

    lods.resize(levels);
    // normal (3) and uv (2) follow the position, so they are five attributes in a row. A normal counts less than a position, a uv less than a normal
    static const float weights[5] = { 0.5f, 0.5f, 0.5f, 0.2f, 0.2f };
    size_t previous = indexCount;
    std::vector<uint32_t> dst(indexCount), cached(indexCount);
    for (uint32_t level = 0; level < levels; level++) {
        size_t target = (size_t)floorf((float)(indexCount / 3) * keep[level]) * 3;
        if (target < 3) target = 3;
        float resultError = 0.0f;
        const size_t n = meshopt_simplifyWithAttributes(dst.data(), idx, indexCount, vb, newCount, strideBytes, vb + 3, strideBytes, weights, 5, NULL,
                                                        target, error[level], meshopt_SimplifyPermissive, &resultError);
        // fewer than 15% saved is not worth another copy on the GPU
        if (n < 3 || n % 3 != 0 || n > indexCount || (double)n > (double)previous * 0.85) continue;
        meshopt_optimizeVertexCache(cached.data(), dst.data(), n, newCount);
        lods[level].assign(cached.begin(), cached.begin() + n);
        previous = n;
    }
    return true;
}
