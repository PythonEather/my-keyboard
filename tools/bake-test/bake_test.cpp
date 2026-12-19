// Desktop test of kb_bake.cpp (the lightmap baker behind kb.bake). Run by the workflow "Test lightmap baker".
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <thread>
#include <vector>

#include "kb_bake.h"

static int failures = 0;
#define CHECK(cond, ...) do { if (!(cond)) { failures++; std::printf("FAIL: "); std::printf(__VA_ARGS__); std::printf("\n"); } } while (0)

// A 16 x 16 floor (facing up) with a 4 x 2 x 4 box 1 above it in the middle, and a sun that shines straight down.
static kbb::Ref* scene(int samples, int bounces, int threads, float sky, int side, bool sun) {
    kbb::Config c;
    c.samples = samples;
    c.bounces = bounces;
    c.threads = threads;
    c.smooth = 0;
    for (int i = 0; i < 3; i++) { c.skyTop[i] = sky; c.skyBottom[i] = sky; }
    kbb::Ref* r = kbb::create(c);
    kbb::Bake& b = **r;
    const float o[3] = {-8, 0, 8}, u[3] = {16, 0, 0}, v[3] = {0, 0, -16}, alb[3] = {0.8f, 0.8f, 0.8f};
    CHECK(kbb::addSurface(b, o, u, v, alb, side, side) == 0, "the floor must be accepted");
    const float box[9] = {0, 2, 0, 2, 1, 2, 0, 0, 0};
    const float balb[3] = {0.7f, 0.7f, 0.7f};
    CHECK(kbb::addBoxes(b, box, 1, balb) == 0, "the box must be accepted");
    if (sun) {
        const float d[3] = {0, -1, 0}, col[3] = {1, 1, 1};
        CHECK(kbb::addLight(b, 0, d, col, 0.f) == 0, "the sun must be accepted");
    }
    return r;
}

static std::vector<uint8_t> pixels(kbb::Bake& b, int& w, int& h) {
    std::vector<uint8_t> out;
    w = 0;
    h = 0;
    if (!kbb::surfaceSize(b, 0, &w, &h)) return out;
    out.resize(static_cast<size_t>(w) * static_cast<size_t>(h) * 3u);
    if (!kbb::copyPixels(b, 0, out.data(), static_cast<int>(out.size()))) out.clear();
    return out;
}

static double mean(const std::vector<uint8_t>& p) {
    double s = 0;
    for (uint8_t x : p) s += x;
    return p.empty() ? 0.0 : s / static_cast<double>(p.size());
}

int main() {
    // nothing to bake
    {
        kbb::Ref* e = kbb::create(kbb::Config());
        CHECK(kbb::start(*e, true) == -1, "a bake with no surface must refuse to start");
        kbb::destroy(e);
    }

    // bad arguments are refused and nothing is kept
    {
        kbb::Ref* r = kbb::create(kbb::Config());
        kbb::Bake& b = **r;
        const float o[3] = {0, 0, 0}, u[3] = {1, 0, 0}, v[3] = {0, 1, 0}, alb[3] = {0.5f, 0.5f, 0.5f};
        const float par[3] = {2, 0, 0}, bad[3] = {NAN, 0, 0}, big[3] = {2, 0, 0}, lo[3] = {0, 0, 0};
        const float alb2[3] = {2.f, 0.5f, 0.5f};
        CHECK(kbb::addSurface(b, o, u, par, alb, 8, 8) == -1, "a rectangle with no area must be refused");
        CHECK(kbb::addSurface(b, bad, u, v, alb, 8, 8) == -1, "not-a-number must be refused");
        CHECK(kbb::addSurface(b, o, u, v, alb2, 8, 8) == -1, "a colour above 1 must be refused");
        CHECK(kbb::addSurface(b, o, u, v, alb, 0, 8) == -1, "a width of 0 must be refused");
        CHECK(kbb::addSurface(b, o, u, v, alb, 2000, 8) == -1, "a width of 2000 must be refused");
        const float box0[9] = {0, 0, 0, 0, 1, 1, 0, 0, 0};
        CHECK(kbb::addBoxes(b, box0, 1, alb) == -1, "a box with no size must be refused");
        const double vs[9] = {0, 0, 0, 1, 0, 0, 0, 1, 0};
        const double ix[3] = {0, 1, 5};
        CHECK(kbb::addMeshD(b, vs, 3, ix, 3, alb) == -1, "an index past the vertices must be refused");
        const float col[3] = {1, 1, 1};
        CHECK(kbb::addLight(b, 2, big, col, 0.f) == -1, "an unknown light type must be refused");
        CHECK(kbb::addLight(b, 0, lo, col, 0.f) == -1, "a sun with no direction must be refused");
        for (int i = 0; i < 8; i++) CHECK(kbb::addLight(b, 1, big, col, 0.f) == 0, "light %d must be accepted", i);
        CHECK(kbb::addLight(b, 1, big, col, 0.f) == -3, "the ninth light must pass the limit");
        CHECK(kbb::start(*r, true) == -1, "nothing was added, so nothing starts");
        kbb::destroy(r);
    }

    // the light of the lights only: lit floor, shadow under the box
    {
        kbb::Ref* r = scene(1, 0, 1, 0.f, 64, true);
        kbb::Bake& b = **r;
        CHECK(kbb::start(*r, true) == 0, "the bake must run");
        int s = 0, td = 0, tt = 0, ms = 0;
        kbb::status(b, &s, &td, &tt, &ms);
        CHECK(s == kbb::kReady, "the state must be ready (got %d)", s);
        CHECK(td == tt && tt == 16, "16 tiles of a 64 x 64 picture (got %d of %d)", td, tt);
        int w = 0, h = 0;
        const std::vector<uint8_t> p = pixels(b, w, h);
        CHECK(w == 64 && h == 64 && p.size() == 64u * 64u * 3u, "the picture must be 64 x 64");
        if (!p.empty()) {
            const int lit = p[(static_cast<size_t>(2) * 64 + 2) * 3];
            const int shade = p[(static_cast<size_t>(32) * 64 + 32) * 3];
            std::printf("lit texel %d (0.8 x 255 = 204 expected), texel under the box %d\n", lit, shade);
            CHECK(lit >= 201 && lit <= 207, "a texel in the open must be about 204 (got %d)", lit);
            CHECK(shade == 0, "a texel under the box must be in shadow (got %d)", shade);
        }
        double st[6];
        kbb::stats(b, st);
        CHECK(st[0] > 1000, "shadow rays must be counted (got %.0f)", st[0]);
        CHECK(static_cast<int>(st[1]) == 14, "the floor (2) and the box (12) are 14 triangles (got %.0f)", st[1]);
        CHECK(st[3] >= 1, "threads used");
        CHECK(kbb::addLight(b, 0, nullptr, nullptr, 0.f) == -1, "a missing array must be refused");
        // adding after a finished bake is allowed, and clear forgets the pictures
        CHECK(kbb::clear(b), "clear must work when nothing runs");
        CHECK(!kbb::surfaceSize(b, 0, &w, &h), "no picture after clear");
        kbb::destroy(r);
    }

    // bounces and sky add light, and the picture does not depend on the number of threads
    {
        kbb::Ref* r0 = scene(16, 0, 1, 0.2f, 64, true);
        kbb::Ref* r1 = scene(16, 2, 1, 0.2f, 64, true);
        kbb::Ref* r4 = scene(16, 2, 4, 0.2f, 64, true);
        CHECK(kbb::start(*r0, true) == 0 && kbb::start(*r1, true) == 0 && kbb::start(*r4, true) == 0, "the bakes must run");
        int w = 0, h = 0;
        const std::vector<uint8_t> p0 = pixels(**r0, w, h);
        const std::vector<uint8_t> p1 = pixels(**r1, w, h);
        const std::vector<uint8_t> p4 = pixels(**r4, w, h);
        std::printf("mean 0 bounces %.2f, 2 bounces %.2f\n", mean(p0), mean(p1));
        CHECK(mean(p1) > mean(p0) + 5.0, "bounces and sky must add light (%.2f against %.2f)", mean(p1), mean(p0));
        CHECK(!p1.empty() && p1 == p4, "1 thread and 4 threads must give the same picture");
        double st[6];
        kbb::stats(**r4, st);
        std::printf("4 threads: %.2f million rays in %.0f ms (%.2f million a second), %.0f threads used\n", st[0] / 1e6, st[4], st[0] / (st[4] / 1000.0) / 1e6, st[3]);
        kbb::destroy(r0);
        kbb::destroy(r1);
        kbb::destroy(r4);
    }

    // a bake in the background: adding is refused while it runs, cancel stops it, and there is no picture
    {
        kbb::Ref* r = scene(256, 3, 2, 0.2f, 512, true);
        kbb::Bake& b = **r;
        CHECK(kbb::start(*r, false) == 0, "the background bake must start");
        CHECK(kbb::start(*r, false) == -2, "a second start must be refused");
        const float d[3] = {0, -1, 0}, col[3] = {1, 1, 1};
        CHECK(kbb::addLight(b, 0, d, col, 0.f) == -2, "adding while a bake runs must be refused");
        CHECK(!kbb::clear(b), "clear while a bake runs must be refused");
        std::this_thread::sleep_for(std::chrono::milliseconds(300));
        const auto t0 = std::chrono::steady_clock::now();
        kbb::cancel(b);
        int s = kbb::kRunning, td = 0, tt = 0, ms = 0;
        while (s == kbb::kRunning && std::chrono::steady_clock::now() - t0 < std::chrono::seconds(20)) {
            std::this_thread::sleep_for(std::chrono::milliseconds(20));
            kbb::status(b, &s, &td, &tt, &ms);
        }
        const double took = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        std::printf("cancel took %.2f s, %d of %d tiles were done\n", took, td, tt);
        CHECK(s == kbb::kCancelled, "a cancelled bake must say so (state %d)", s);
        CHECK(td < tt, "a cancelled bake must stop before the end");
        int w = 0, h = 0;
        CHECK(!kbb::surfaceSize(b, 0, &w, &h), "a cancelled bake has no picture");
        kbb::destroy(r);
    }

    // the handle goes while a bake runs: the bake stops by itself and frees its own memory
    {
        kbb::Ref* r = scene(256, 3, 2, 0.2f, 512, true);
        CHECK(kbb::start(*r, false) == 0, "the background bake must start");
        std::this_thread::sleep_for(std::chrono::milliseconds(100));
        kbb::destroy(r);
        std::this_thread::sleep_for(std::chrono::milliseconds(4000));
    }

    if (failures == 0) std::printf("ALL OK\n");
    return failures == 0 ? 0 : 1;
}
