import com.expressive.keyboard.fnl.FastNoiseLite;

/**
 * 12.2.0 beta 74: checks the vendored FastNoiseLite (app/src/main/java/com/expressive/keyboard/fnl/FastNoiseLite.java) on the GitHub runner,
 * with the same settings kb.fnl passes to it: every noise type with every fractal type in 2D and in 3D (all three rotations), and every
 * domain warp type with every fractal type in 2D and 3D. It checks that the numbers are finite, repeat for the same seed, change with the
 * seed and are not flat, and that a warp moves a position. No Android and no Gradle. The time it prints is the runner, not a phone.
 */
public class FnlTest {
    private static int failures = 0;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("FAIL: " + what);
        }
    }

    private static FastNoiseLite make(FastNoiseLite.NoiseType type, FastNoiseLite.FractalType fractal, int seed) {
        FastNoiseLite n = new FastNoiseLite(seed);
        n.SetNoiseType(type);
        n.SetFrequency(0.02f);
        n.SetFractalType(fractal);
        n.SetFractalOctaves(4);
        return n;
    }

    private static void noiseTypes() {
        int combos = 0;
        for (FastNoiseLite.NoiseType type : FastNoiseLite.NoiseType.values()) {
            for (FastNoiseLite.FractalType fractal : FastNoiseLite.FractalType.values()) {
                String name = type + " / " + fractal;
                FastNoiseLite a = make(type, fractal, 42);
                FastNoiseLite b = make(type, fractal, 42);
                FastNoiseLite c = make(type, fractal, 43);
                boolean same = true;
                boolean finite = true;
                boolean bounded = true;
                int differs = 0;
                float min = Float.MAX_VALUE;
                float max = -Float.MAX_VALUE;
                for (int j = 0; j < 48; j++) {
                    for (int i = 0; i < 48; i++) {
                        float x = i * 3.7f;
                        float z = j * 3.7f;
                        float va = a.GetNoise(x, z);
                        float vb = b.GetNoise(x, z);
                        float vc = c.GetNoise(x, z);
                        if (va != vb) same = false;
                        if (!Float.isFinite(va)) finite = false;
                        if (Math.abs(va) > 4f) bounded = false;
                        if (va != vc) differs++;
                        if (va < min) min = va;
                        if (va > max) max = va;
                    }
                }
                check(finite, name + " 2D: every value is finite");
                check(bounded, name + " 2D: no value beyond 4 in size");
                check(same, name + " 2D: the same seed gives the same values");
                check(differs > 100, name + " 2D: another seed gives other values (" + differs + " of 2304 differ)");
                check(max - min > 0.2f, name + " 2D: the values are not flat (" + min + " to " + max + ")");
                for (FastNoiseLite.RotationType3D rot : FastNoiseLite.RotationType3D.values()) {
                    FastNoiseLite d = make(type, fractal, 42);
                    d.SetRotationType3D(rot);
                    FastNoiseLite e = make(type, fractal, 42);
                    e.SetRotationType3D(rot);
                    boolean ok3 = true;
                    boolean same3 = true;
                    for (int m = 0; m < 12; m++) {
                        for (int j = 0; j < 12; j++) {
                            for (int i = 0; i < 12; i++) {
                                float v = d.GetNoise(i * 3.7f, m * 3.7f, j * 3.7f);
                                float w = e.GetNoise(i * 3.7f, m * 3.7f, j * 3.7f);
                                if (!Float.isFinite(v) || Math.abs(v) > 4f) ok3 = false;
                                if (v != w) same3 = false;
                            }
                        }
                    }
                    check(ok3, name + " 3D " + rot + ": every value is finite and not beyond 4 in size");
                    check(same3, name + " 3D " + rot + ": the same seed gives the same values");
                }
                combos++;
            }
        }
        System.out.println("noise: " + combos + " type and fractal combinations checked");
    }

    private static void domainWarp() {
        int combos = 0;
        for (FastNoiseLite.DomainWarpType warp : FastNoiseLite.DomainWarpType.values()) {
            for (FastNoiseLite.FractalType fractal : FastNoiseLite.FractalType.values()) {
                String name = "warp " + warp + " / " + fractal;
                FastNoiseLite n = new FastNoiseLite(7);
                n.SetDomainWarpType(warp);
                n.SetDomainWarpAmp(30f);
                n.SetFrequency(0.02f);
                n.SetFractalType(fractal);
                n.SetFractalOctaves(3);

                FastNoiseLite.Vector2 v2 = new FastNoiseLite.Vector2(100f, 200f);
                FastNoiseLite.Vector2 w2 = new FastNoiseLite.Vector2(100f, 200f);
                n.DomainWarp(v2);
                n.DomainWarp(w2);
                check(Float.isFinite(v2.x) && Float.isFinite(v2.y), name + " 2D: the position is finite");
                check(v2.x != 100f || v2.y != 200f, name + " 2D: the position moved");
                check(v2.x == w2.x && v2.y == w2.y, name + " 2D: the same position gives the same result");

                FastNoiseLite.Vector3 v3 = new FastNoiseLite.Vector3(100f, 50f, 200f);
                FastNoiseLite.Vector3 w3 = new FastNoiseLite.Vector3(100f, 50f, 200f);
                n.DomainWarp(v3);
                n.DomainWarp(w3);
                check(Float.isFinite(v3.x) && Float.isFinite(v3.y) && Float.isFinite(v3.z), name + " 3D: the position is finite");
                check(v3.x != 100f || v3.y != 50f || v3.z != 200f, name + " 3D: the position moved");
                check(v3.x == w3.x && v3.y == w3.y && v3.z == w3.z, name + " 3D: the same position gives the same result");
                combos++;
            }
        }
        System.out.println("warp: " + combos + " warp type and fractal combinations checked");
    }

    private static void timing() {
        FastNoiseLite n = new FastNoiseLite(1);
        n.SetNoiseType(FastNoiseLite.NoiseType.OpenSimplex2);
        n.SetFrequency(0.01f);
        n.SetFractalType(FastNoiseLite.FractalType.FBm);
        n.SetFractalOctaves(5);
        float sum = 0f;
        for (int round = 0; round < 3; round++) {
            long t0 = System.nanoTime();
            for (int j = 0; j < 256; j++) {
                for (int i = 0; i < 256; i++) {
                    sum += n.GetNoise(i * 2f, j * 2f);
                }
            }
            double ms = (System.nanoTime() - t0) / 1000000.0;
            System.out.println("info (this runner, not a phone): 256 x 256 OpenSimplex2 fBm 5 octaves, round " + (round + 1) + ": " + ms + " ms");
        }
        check(Float.isFinite(sum), "timing run: the sum is finite");
    }

    public static void main(String[] args) {
        noiseTypes();
        domainWarp();
        timing();
        if (failures > 0) {
            System.out.println(failures + " check(s) failed");
            System.exit(1);
        }
        System.out.println("FastNoiseLite test: all checks passed");
    }
}
