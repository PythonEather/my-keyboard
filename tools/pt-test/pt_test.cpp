// Desktop test of kb_pt.cpp (the path tracer behind the Diagnostics "Path tracing test"). Run by the workflow "Test path tracing".
#include <chrono>
#include <cmath>
#include <cstdio>
#include <thread>
#include <vector>

#include "kb_pt.h"

static int failures = 0;
#define CHECK(cond, ...) do { if (!(cond)) { failures++; std::printf("FAIL: "); std::printf(__VA_ARGS__); std::printf("\n"); } } while (0)

int main() {
    std::vector<double> a(kbpt::kOutLen), b(kbpt::kOutLen);

    // too small an array is refused
    CHECK(kbpt::run(1, 1, a.data(), 5) == -1, "a short array must be refused");

    const int r1 = kbpt::run(2, 1, a.data(), static_cast<int>(a.size()));
    const int r4 = kbpt::run(2, 4, b.data(), static_cast<int>(b.size()));
    CHECK(r1 == 0 && r4 == 0, "runs must finish (got %d and %d)", r1, r4);
    std::printf("1 thread : %.2f Mrays/s, %.1f frames/s, %d triangles, %d nodes, built in %.1f ms, brightness %.3f, %d samples\n",
                a[0] / 1e6 / a[1], a[2] / a[1], static_cast<int>(a[4]), static_cast<int>(a[5]), a[7], a[3], static_cast<int>(a[8]));
    std::printf("4 threads: %.2f Mrays/s, %.1f frames/s, brightness %.3f\n", b[0] / 1e6 / b[1], b[2] / b[1], b[3]);

    CHECK(a[0] > 1000 && b[0] > 1000, "rays must be traced");
    CHECK(a[4] > 3000 && a[4] < 5000, "triangle count %.0f is not the expected 3,700 or so", a[4]);
    CHECK(a[5] > 100, "BVH has too few nodes (%.0f)", a[5]);
    CHECK(a[3] > 0.02 && a[3] < 3.0, "mean brightness %.4f is outside 0.02 to 3 (the picture is black or blown out)", a[3]);
    CHECK(a[9] == 0 && b[9] == 0, "pixels came out as not-a-number");
    CHECK(a[8] >= 1 && b[8] >= 1, "no per-second sample was written");
    CHECK(a[kbpt::kOutHead] > 0.0, "the first second has no rate");
    // the same seeds per pixel and frame: the average picture must not depend on the number of threads
    CHECK(std::fabs(a[3] - b[3]) < 0.05 * a[3], "brightness differs between 1 and 4 threads: %.4f and %.4f", a[3], b[3]);

    // cancel ends a long run early, and the numbers so far are valid
    std::vector<double> c(kbpt::kOutLen);
    int rc = -9;
    std::thread t([&] { rc = kbpt::run(30, 2, c.data(), static_cast<int>(c.size())); });
    std::this_thread::sleep_for(std::chrono::milliseconds(400));
    const auto t0 = std::chrono::steady_clock::now();
    kbpt::cancel();
    t.join();
    const double took = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    CHECK(rc == 1, "a cancelled run must return 1 (got %d)", rc);
    CHECK(took < 3.0, "cancel took %.2f s", took);
    CHECK(c[0] > 0 && c[1] < 5.0, "the numbers of a cancelled run must be valid");
    CHECK(kbpt::elapsedMs() == 0, "elapsedMs must be 0 after a run");

    if (failures == 0) std::printf("ALL OK\n");
    return failures == 0 ? 0 : 1;
}
