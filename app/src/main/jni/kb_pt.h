// kb_pt: a tiny path tracer used only as a benchmark (Diagnostics, "Path tracing test"). No JNI in this file, so it can be tested on a
// desktop. It traces a small Cornell box made of triangles (about 3,700) through a BVH, 160 x 90 pixels, 1 sample a pixel, up to 4
// bounces, each bounce with one shadow ray to the light. It makes no picture; it counts rays and keeps one brightness number as a sanity
// check. The point is a rays-per-second number for the phone that a future lightmap baker can be planned on.
#pragma once

namespace kbpt {

constexpr int kMaxSeconds = 120;
constexpr int kOutHead = 10;
constexpr int kOutLen = kOutHead + 2 * kMaxSeconds;

// run() fills `out` (outLen doubles, at least kOutLen):
//   [0] rays traced      [1] seconds (measured)   [2] frames (rows done / 90)   [3] mean brightness per colour channel
//   [4] triangles        [5] BVH nodes            [6] threads used              [7] scene build time, ms
//   [8] n, the number of whole seconds sampled    [9] pixels that came out as not-a-number (should be 0)
//   [kOutHead + 2 i] million rays per second during second i,   [kOutHead + 2 i + 1] frames per second during second i
// Returns 0 when the time ran out, 1 when cancel() ended it early (the numbers so far are valid), -1 for bad arguments, -2 when
// another run is in progress.
int run(int seconds, int threads, double* out, int outLen);

// Ends a run in progress as soon as the threads notice (within a row of pixels).
void cancel();

// Milliseconds since the run in progress started; 0 when none is running.
long long elapsedMs();

}  // namespace kbpt
