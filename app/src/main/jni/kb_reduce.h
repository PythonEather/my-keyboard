// 12.2.0 beta 42: triangle reduction for the Model editor. meshoptimizer (meshoptimizer/, MIT) does the work, see MeshReduce.kt.
// Plain C++ with no JNI, so a desktop test can build it.
#pragma once
#include <stddef.h>
#include <stdint.h>
#include <math.h>
#include <vector>
#include "meshoptimizer.h"

// pos: x, y, z of every point. tris: a, b, c of every triangle. group: one number from 0 to groupCount - 1 for every triangle (the part and
// the colour the triangle belongs to). Each group is reduced on its own, to about ratio of its triangles, and its border stays where it is,
// so two groups never pull apart. out gets a, b, c, group for every triangle that is left. False when the input is not valid.
inline bool kbReduce(const float *pos, uint32_t pointCount, const uint32_t *tris, uint32_t triCount, const uint32_t *group, uint32_t groupCount, float ratio, std::vector<uint32_t> &out)
{
    out.clear();
    if (pointCount == 0 || triCount == 0 || groupCount == 0 || !(ratio > 0.0f && ratio <= 1.0f)) return false;
    std::vector<uint32_t> start(groupCount + 1, 0);
    for (uint32_t t = 0; t < triCount; t++) {
        if (group[t] >= groupCount) return false;
        if (tris[t * 3] >= pointCount || tris[t * 3 + 1] >= pointCount || tris[t * 3 + 2] >= pointCount) return false;
        start[group[t] + 1]++;
    }
    for (uint32_t g = 0; g < groupCount; g++) start[g + 1] += start[g];
    std::vector<uint32_t> sorted((size_t)triCount * 3), fill(start.begin(), start.end() - 1);
    for (uint32_t t = 0; t < triCount; t++) {
        const uint32_t at = fill[group[t]]++;
        sorted[(size_t)at * 3] = tris[t * 3];
        sorted[(size_t)at * 3 + 1] = tris[t * 3 + 1];
        sorted[(size_t)at * 3 + 2] = tris[t * 3 + 2];
    }
    out.reserve((size_t)triCount * 4);
    std::vector<uint32_t> dst;
    for (uint32_t g = 0; g < groupCount; g++) {
        const size_t n = start[g + 1] - start[g];
        if (n == 0) continue;
        const uint32_t *src = &sorted[(size_t)start[g] * 3];
        size_t kept = n * 3;
        if (n >= 4 && ratio < 1.0f) {
            size_t want = (size_t)floorf((float)n * ratio + 0.5f);
            if (want < 1) want = 1;
            dst.assign(n * 3, 0);
            float error = 0.0f;
            // the border of the group is locked. The error stops it early, so a round shape is not flattened just to reach the ratio
            kept = meshopt_simplify(dst.data(), src, n * 3, pos, pointCount, 3 * sizeof(float), want * 3, 0.1f, meshopt_SimplifyLockBorder | meshopt_SimplifySparse, &error);
            if (kept > n * 3 || kept % 3 != 0) return false;
            src = dst.data();
        }
        for (size_t i = 0; i < kept; i += 3) {
            out.push_back(src[i]);
            out.push_back(src[i + 1]);
            out.push_back(src[i + 2]);
            out.push_back(g);
        }
    }
    return true;
}
