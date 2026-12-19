#include "kb_nav.h"
#include <cstdio>
#include <cmath>
#include <vector>
#include <thread>
#include <chrono>
using namespace kbn;
static int fails = 0;
#define CHECK(c) do { if (!(c)) { printf("FAIL line %d: %s\n", __LINE__, #c); fails++; } } while (0)

int main() {
    Config c; c.cell = 0.5f; c.cellHeight = 0.25f; c.radius = 0.4f; c.height = 1.8f; c.climb = 0.5f;
    Ref* h = create(c);
    Nav& n = **h;
    // ground 100 x 100 at y = 0 as a mesh (2 triangles), indices 0-based
    double gv[] = {-50,0,-50,  50,0,-50,  50,0,50,  -50,0,50};
    double gi[] = {0,2,1, 0,3,2};   // upward normal? check via walkable
    CHECK(addMeshD(n, gv, 4, gi, 6) == 0);
    // a wall of boxes across x = 0 from z = -50 .. z = 20 (gap from z = 20 .. 50), 6 high
    float boxes[] = { 0,3,-15,  0.5f,3,35,  0,0,0 };   // centre z = -15, half z 35 -> z in [-50, 20]
    CHECK(addBoxes(n, boxes, 1) == 0);
    // a small building at (20, 20) 4 x 4
    float b2[] = { 20,2,20,  2,2,2,  0,30,0 };
    CHECK(addBoxes(n, b2, 1) == 0);
    // bad input
    double bad[] = {0,0,0, 1,0,0, 0,0,1}; double badi[] = {0,1,5};
    CHECK(addMeshD(n, bad, 3, badi, 3) == -1);
    CHECK(bake(*h, true) == 0);
    int st, done, total, ms; status(n, &st, &done, &total, &ms);
    printf("state %d tiles %d/%d bake %d ms err='%s'\n", st, done, total, ms, error(n).c_str());
    CHECK(st == kReady);
    int s[5]; stats(n, s); printf("tiles %d polys %d verts %d tris %d memKB %d\n", s[0], s[1], s[2], s[3], s[4]);
    CHECK(s[1] > 0);

    float ext[3] = {2, 4, 2};
    float pts[64 * 3]; int cnt; float len;
    float a[3] = {-30, 0, 0}, b[3] = {30, 0, 0};
    int r = find(n, a, b, ext, 64, pts, &cnt, &len);
    printf("find r=%d points=%d length=%.2f\n", r, cnt, len);
    CHECK(r == kOk);
    CHECK(cnt >= 3);          // must go around the wall (through z > 20)
    float maxz = -1e9;
    for (int i = 0; i < cnt; i++) { printf("  %.2f %.2f %.2f\n", pts[i*3], pts[i*3+1], pts[i*3+2]); if (pts[i*3+2] > maxz) maxz = pts[i*3+2]; }
    CHECK(maxz > 19.5f);
    CHECK(len > 65.f);
    // no point of the path stands inside the wall (|x| < 0.5 + radius for z < 20)
    for (int i = 0; i < cnt; i++) CHECK(!(std::fabs(pts[i*3]) < 0.85f && pts[i*3+2] < 19.5f));

    // start inside the wall's solid: off mesh
    float inwall[3] = {0, 3, -20}; float far3[3] = {500, 0, 500};
    CHECK(find(n, far3, b, ext, 64, pts, &cnt, &len) == kStartOff);
    // goal on top of the wall box (a roof at y = 6: not reachable, but is it on mesh? ext y 4 -> maybe) just run
    float roof[3] = {0, 6, -15};
    r = find(n, a, roof, ext, 64, pts, &cnt, &len); printf("to roof r=%d\n", r);

    // nearest, random, walk
    float out[3];
    CHECK(nearest(n, inwall, ext, out)); printf("nearest to inwall %.2f %.2f %.2f\n", out[0], out[1], out[2]);
    int rnd = 0; for (int i = 0; i < 200; i++) { if (!randomPoint(n, a, 10.f, ext, out)) continue; rnd++; CHECK(std::hypot(out[0]-a[0], out[2]-a[2]) <= 10.5f); }
    printf("random near ok %d of 200\n", rnd); CHECK(rnd > 150); CHECK(randomPoint(n, a, 0.f, ext, out));
    float w[4];
    CHECK(walk(n, a, b, ext, w) == kOk); printf("walk through wall reached=%.0f end %.2f %.2f %.2f\n", w[0], w[1], w[2], w[3]);
    CHECK(w[0] == 0.f); CHECK(w[1] < 0.f);   // stopped before the wall
    float c1[3] = {-30, 0, 30}, c2[3] = {30, 0, 30};
    CHECK(walk(n, c1, c2, ext, w) == kOk); CHECK(w[0] == 1.f);

    // rebake while querying + async + destroy during bake
    CHECK(addBoxes(n, b2, 1) == 0);
    CHECK(bake(*h, false) == 0);
    CHECK(bake(*h, false) == -2);
    CHECK(addBoxes(n, b2, 1) == -2);
    int k = 0; while (true) { status(n, &st, &done, &total, &ms); r = find(n, a, b, ext, 64, pts, &cnt, &len); CHECK(r == kOk); if (st != kBaking) break; std::this_thread::sleep_for(std::chrono::milliseconds(2)); k++; }
    printf("async rebake done after %d polls, state %d\n", k, st);
    CHECK(st == kReady);

    // big map: 400 x 400 m of ground + 300 boxes, bake time
    Config cfgBig; cfgBig.cell = 0.5f;
    Ref* h2 = create(cfgBig); Nav& n2 = **h2;
    double gv2[] = {-200,0,-200, 200,0,-200, 200,0,200, -200,0,200};
    CHECK(addMeshD(n2, gv2, 4, gi, 6) == 0);
    std::vector<float> bx;
    for (int i = 0; i < 300; i++) { float x = -190 + (i % 20) * 19.f, z = -190 + (i / 20) * 25.f; float t[9] = {x, 3, z, 4, 3, 5, 0, (float)(i*7 % 90), 0}; bx.insert(bx.end(), t, t + 9); }
    CHECK(addBoxes(n2, bx.data(), 300) == 0);
    auto t0 = std::chrono::steady_clock::now();
    CHECK(bake(*h2, true) == 0);
    auto t1 = std::chrono::steady_clock::now();
    status(n2, &st, &done, &total, &ms); stats(n2, s);
    printf("big: state %d tiles %d/%d bake %d ms (wall %.0f) polys %d memKB %d err='%s'\n", st, done, total, ms, std::chrono::duration<double, std::milli>(t1 - t0).count(), s[1], s[4], error(n2).c_str());
    CHECK(st == kReady);
    float p1[3] = {-195, 0, -195}, p2[3] = {195, 0, 195};
    auto q0 = std::chrono::steady_clock::now();
    for (int i = 0; i < 100; i++) r = find(n2, p1, p2, ext, 64, pts, &cnt, &len);
    auto q1 = std::chrono::steady_clock::now();
    printf("big find r=%d points=%d len=%.1f, %.3f ms per query\n", r, cnt, len, std::chrono::duration<double, std::milli>(q1 - q0).count() / 100);
    CHECK(r == kOk || r == kPartial);
    destroy(h2);   // destroy while idle

    // destroy during an async bake: must not crash (run under ASan)
    Ref* h3 = create(cfgBig); Nav& n3 = **h3;
    CHECK(addMeshD(n3, gv2, 4, gi, 6) == 0);
    CHECK(addBoxes(n3, bx.data(), 300) == 0);
    CHECK(bake(*h3, false) == 0);
    std::this_thread::sleep_for(std::chrono::milliseconds(30));
    destroy(h3);
    std::this_thread::sleep_for(std::chrono::milliseconds(800));

    // errors
    Ref* h4 = create(cfgBig); Nav& n4 = **h4;
    CHECK(bake(*h4, true) == -1);
    CHECK(find(n4, a, b, ext, 64, pts, &cnt, &len) == kNotReady);
    destroy(h4);
    destroy(h);
    printf(fails ? "FAILED %d\n" : "ALL OK\n", fails);
    return fails ? 1 : 0;
}
