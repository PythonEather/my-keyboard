package com.expressive.keyboard

/*
 * The GLSL of the built-in 3D engine (moved out of Scene3dRenderer.kt in 12.1.0 alpha 17, so a computer test and a shader checker can load it
 * without Android). The plain programs are OpenGL ES 2.0 (GLSL 100); the instanced ones (alpha 17) are OpenGL ES 3.0 (GLSL 300 es) and
 * are made from the same fragment shader text, so a change to the lighting is made in one place.
 */
internal object Scene3dShaders {
    const val MAX_LIGHTS = 8

    /**
     * The vertex shader. A skinned part is moved by up to 4 joint matrices before the object's own matrix: [palette] is how many joints
     * the phone's vertex shader can hold (3 rows of a vec4 each), 0 for none. [uSkin] is 0 for plain parts, which do not use the joints.
     */
    fun vert(palette: Int, shadow: Boolean = false, gouraud: Boolean = false): String {
        val skin = palette > 0
        val sb = StringBuilder()
        sb.append("attribute vec3 aPos;\nattribute vec3 aNormal;\nattribute vec2 aUv;\n")
        if (skin) sb.append("attribute vec4 aJoints;\nattribute vec4 aWeights;\nuniform float uSkin;\nuniform vec4 uPal[").append(palette * 3).append("];\n")
        sb.append("uniform mat4 uViewProj;\nuniform mat4 uModel;\nuniform mat3 uNormalMat;\nvarying vec3 vWorld;\nvarying vec3 vNormal;\nvarying vec2 vUv;\nuniform vec2 uUvOff;\n")
        // 12.2.0 beta 94: the sun shadow coordinate is worked out for each vertex and interpolated, not for each pixel
        if (shadow) sb.append("uniform mat4 uShadowMat;\nuniform float uShadowOff;\nvarying vec3 vShadowP;\nvarying vec3 vShadowD;\n")
        if (shadow) sb.append(VFOG_DECL.replace("OUT", "varying"))
        if (shadow && gouraud) sb.append(GOURAUD_DECL.replace("OUT", "varying"))
        sb.append("void main() {\n")
        sb.append("  vec4 lp = vec4(aPos, 1.0);\n  vec3 ln = aNormal;\n")
        if (skin) sb.append(
            "  if (uSkin > 0.5) {\n" +
                "    vec3 sp = vec3(0.0);\n    vec3 sn = vec3(0.0);\n" +
                "    for (int k = 0; k < 4; k++) {\n" +
                "      float wt = aWeights[k];\n" +
                "      if (wt > 0.0) {\n" +
                "        int j = int(aJoints[k] + 0.5) * 3;\n" +
                "        vec4 r0 = uPal[j];\n        vec4 r1 = uPal[j + 1];\n        vec4 r2 = uPal[j + 2];\n" +
                "        sp += wt * vec3(dot(r0, lp), dot(r1, lp), dot(r2, lp));\n" +
                "        sn += wt * vec3(dot(r0.xyz, ln), dot(r1.xyz, ln), dot(r2.xyz, ln));\n" +
                "      }\n    }\n" +
                "    lp = vec4(sp, 1.0);\n    ln = sn;\n  }\n"
        )
        sb.append("  vec4 w = uModel * lp;\n  vWorld = w.xyz;\n")
        if (shadow) sb.append("  vec3 nw = uNormalMat * ln;\n  vNormal = nw;\n").append(SHADOW_COORD) else sb.append("  vNormal = uNormalMat * ln;\n")
        if (shadow) sb.append(VFOG_MAIN)
        if (shadow && gouraud) sb.append(GOURAUD_MAIN)
        sb.append("  vUv = aUv + uUvOff;\n  gl_Position = uViewProj * w;\n}\n")
        return sb.toString()
    }

    /**
     * 12.2.0 beta 94: the sun shadow coordinate for one vertex (the text works in GLSL ES 1.00 and 3.00). It needs `w` (the world position) and `nw` (the
     * normal in the world). vShadowP is the point pushed off the surface along the normal, vShadowD the push itself: a back face of a double-sided object
     * takes vShadowP - 2 * vShadowD, which is the point pushed the other way. Orthographic matrix, so the coordinate is the same when it is
     * interpolated. uShadowOff is 0 when there is no sun shadow this frame.
     */
    private const val SHADOW_COORD = """  if (uShadowOff > 0.0) {
    vec3 shN = normalize(nw);
    vec3 shP = (uShadowMat * vec4(w.xyz, 1.0)).xyz * 0.5 + 0.5;
    vec3 shD = (uShadowMat * vec4(shN, 0.0)).xyz * (0.5 * uShadowOff);
    vShadowP = shP + shD;
    vShadowD = shD;
  } else {
    vShadowP = vec3(0.0);
    vShadowD = vec3(0.0);
  }
"""

    /**
     * 12.3.0 beta 59: vertex fog. kbFogKeep is worked out for each vertex when the fog mode has 10 added to it; -1 tells the fragment
     * shader to work it out itself. A phone without highp in the fragment shader always does the latter (the uniforms would not match).
     */
    private val VFOG_DECL: String
        get() = "OUT float vFogK;\n#ifdef GL_FRAGMENT_PRECISION_HIGH\nuniform vec4 uFog;\nuniform vec3 uCamPos;\n" + FOG_FN + "#endif\n"

    private const val VFOG_MAIN = "  vFogK = -1.0;\n#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
        "  if (uFogP.x > 9.5) vFogK = kbFogKeep(uFog.a, uCamPos, w.xyz);\n#endif\n"

    /**
     * 12.3.0 beta 60: Gouraud lighting, the lights added up at each vertex. The light that casts the shadow is kept apart (vSunLit),
     * so the fragment shader can still darken it. The names and the fall-off are the ones of [FRAG].
     */
    private const val GOURAUD_DECL = "uniform vec4 uLightPos[$MAX_LIGHTS];\nuniform vec4 uLightCol[$MAX_LIGHTS];\nuniform float uLightCount;\n" +
        "uniform vec4 uShadow;\nOUT vec3 vLit;\nOUT vec3 vSunLit;\n"

    private const val GOURAUD_MAIN = """  vLit = vec3(0.0);
  vSunLit = vec3(0.0);
  vec3 gn = normalize(nw);
  for (int i = 0; i < $MAX_LIGHTS; i++) {
    if (float(i) >= uLightCount) break;
    vec3 L = uLightPos[i].xyz;
    float att = 1.0;
    if (uLightPos[i].w >= 0.5) {
      vec3 d = uLightPos[i].xyz - w.xyz;
      float dist = length(d);
      L = d / max(dist, 0.0001);
      float r = uLightCol[i].w;
      if (r > 0.0) {
        float x = clamp(1.0 - (dist * dist) / (r * r), 0.0, 1.0);
        att = x * x;
      } else {
        att = 1.0 / (1.0 + dist * dist);
      }
    }
    vec3 one = uLightCol[i].rgb * (max(dot(gn, L), 0.0) * att);
    if (abs(float(i) - uShadow.z) < 0.5) vSunLit += one; else vLit += one;
  }
"""

    /**
     * 12.2.0 beta 94: the shadow pass of a surface with an alpha cut (leaves, fences): the same packed depth, but a pixel the picture makes
     * see-through is left out, so the shadow has the shape of the picture and not of the whole quad. The alpha is the colour's alpha times
     * the picture's, as in [FRAG].
     */
    const val DEPTH_FRAG_CUT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform vec4 uColor;
uniform float uHasTex;
uniform float uAlphaCut;
uniform sampler2D uTex;
void main() {
  float a = uColor.a;
  if (uHasTex > 0.5) a *= texture2D(uTex, vUv).a;
  if (a < uAlphaCut) discard;
  vec4 e = fract(gl_FragCoord.z * vec4(1.0, 255.0, 65025.0, 16581375.0));
  e -= e.yzww * vec4(1.0 / 255.0, 1.0 / 255.0, 1.0 / 255.0, 0.0);
  gl_FragColor = e;
}
"""

    /** The shadow pass: the depth of the surface, packed into the four colour channels. */
    const val DEPTH_FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
void main() {
  vec4 e = fract(gl_FragCoord.z * vec4(1.0, 255.0, 65025.0, 16581375.0));
  e -= e.yzww * vec4(1.0 / 255.0, 1.0 / 255.0, 1.0 / 255.0, 0.0);
  gl_FragColor = e;
}
"""

    /**
     * 12.3.0 beta 48: how much of a surface stays clear of the fog (1 = no fog). Shared with the particles.
     * uFogP: fog mode (0 exp2, 1 exp, 2 linear), linear start, 1 / (end - start), tonemap. uFogH: height fog amount, its base, its fall-off,
     * exposure minus 1. All zero is the old exp2 fog.
     */
    const val FOG_FN = """
uniform vec4 uFogP;
uniform vec4 uFogH;
uniform vec4 uKbMist; // amount, ground level, two drift phases
float kbFogKeep(float density, vec3 eye, vec3 world) {
  float dist = length(eye - world);
  float t = density * dist;
  float keep;
  float mode = uFogP.x > 9.5 ? uFogP.x - 10.0 : uFogP.x;
  if (mode < 0.5) keep = exp(-t * t);
  else if (mode < 1.5) keep = exp(-t);
  else keep = 1.0 - step(0.0000001, density) * clamp((dist - uFogP.y) * uFogP.z, 0.0, 1.0);
  if (uFogH.x > 0.0) {
    // exponential height fog added up along the line from the eye to the surface
    float dy = (world.y - eye.y) * uFogH.z;
    float atEye = exp(clamp((uFogH.y - eye.y) * uFogH.z, -20.0, 20.0));
    float ray = abs(dy) > 0.01 ? (1.0 - exp(clamp(-dy, -20.0, 20.0))) / dy : 1.0;
    keep *= exp(-min(uFogH.x * dist * atEye * ray, 20.0));
  }
  if (uKbMist.x > 0.0) {
    // patchy mist about 1.25 units deep that drifts; thinner close to the eye
    float low = clamp(1.0 - (world.y - uKbMist.y) * 0.8, 0.0, 1.0);
    float swirl = 0.65 + 0.35 * sin(world.x * 0.7 + uKbMist.z) * sin(world.z * 0.55 + uKbMist.w);
    keep *= 1.0 - uKbMist.x * low * swirl * clamp(dist * 0.12, 0.0, 1.0);
  }
  return keep;
}
"""

    /** 12.3.0 beta 48: exposure, then the tonemap of uFogP.w (0 off, 1 soft, 2 film). */
    private const val TONE_FN = """
vec3 kbTone(vec3 c) {
  c *= 1.0 + uFogH.w;
  if (uFogP.w < 0.5) return c;
  if (uFogP.w < 1.5) return c * (1.0 + c * 0.25) / (1.0 + c);
  return clamp((c * (2.51 * c + 0.03)) / (c * (2.43 * c + 0.59) + 0.14), 0.0, 1.0);
}
"""

    /** 12.3.0 beta 49: uFx: lighting style, rim light, 4-tap shadow (0 or 1), sun colour in the fog. All zero is the old picture. */
    private const val STYLE_FN = """
uniform vec4 uFx;
uniform vec3 uSunDir;
uniform vec3 uSunCol;
float kbWrap(float d) { float w = d * 0.5 + 0.5; return w * w; }
vec3 kbFogColor(vec3 base, vec3 eye, vec3 world) {
  if (uFx.w <= 0.0) return base;
  float s = max(dot(normalize(world - eye), uSunDir), 0.0);
  s *= s; s *= s; s *= s;
  return mix(base, uSunCol, s * uFx.w);
}
uniform float uMatcap;
uniform float uKbEdge;
uniform vec4 uOccA[4];   // x, low end, z, radius of the nearest objects
uniform float uOccTop[4];
uniform vec2 uOccN;      // how many, strength
vec2 kbMatcapUv() {
  vec3 n = normalize(vNormal);
  vec3 v = normalize(uCamPos - vWorld);
  vec3 r = normalize(cross(vec3(0.0, 1.0, 0.0), v + vec3(0.0, 0.0, 0.001)));
  vec3 u = cross(v, r);
  return vec2(dot(n, r), -dot(n, u)) * 0.49 + 0.5;
}
float kbContact(vec3 N, vec3 world) {
  float keep = 1.0;
  for (int i = 0; i < 4; i++) {
    if (float(i) >= uOccN.x) break;
    vec3 d = vec3(uOccA[i].x, clamp(world.y, uOccA[i].y, uOccTop[i]), uOccA[i].z) - world;
    float l2 = max(dot(d, d), 0.0001);
    float o = max(dot(N, d) * inversesqrt(l2), 0.0) * min(uOccA[i].w * uOccA[i].w / l2, 1.0);
    keep *= 1.0 - o * uOccN.y;
  }
  return keep;
}
float kbShadowTap(vec2 uv, float z) {
  vec4 t = texture2D(uShadowMap, uv);
  float d = dot(t, vec4(1.0, 1.0 / 255.0, 1.0 / 65025.0, 1.0 / 16581375.0));
  return (z - 0.0015 > d) ? 1.0 : 0.0;
}
"""

    const val FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#define MAXL 8
varying vec3 vWorld;
varying vec3 vNormal;
varying vec2 vUv;
varying vec3 vShadowP;
varying vec3 vShadowD;
varying float vFogK;
#ifdef KB_GOURAUD
varying vec3 vLit;
varying vec3 vSunLit;
#endif
uniform vec3 uCamPos;
uniform vec3 uAmbient;
uniform vec4 uFog;
uniform vec4 uLightPos[MAXL];
uniform vec4 uLightCol[MAXL];
uniform float uLightCount;
uniform vec4 uColor;
uniform vec3 uEmissive;
uniform vec2 uSpec;
uniform float uHasTex;
uniform float uUnlit;
uniform float uAlphaCut;
uniform sampler2D uTex;
uniform float uGi;
uniform vec3 uSky;
uniform vec3 uGround;
uniform float uReflect;
uniform sampler2D uShadowMap;
uniform vec4 uShadow; // strength, texel, light index (-1: off); the offset is used by the vertex shader (uShadowOff)
uniform vec3 uAo; // strength, ground height, fade height
$FOG_FN$TONE_FN$STYLE_FN
float sunShadow(vec3 N) {
  // beta 94: the coordinate comes from the vertex shader (N is kept so a shader file that calls sunShadow(N) still compiles)
  vec3 p = gl_FrontFacing ? vShadowP : vShadowP - 2.0 * vShadowD;
  if (p.x <= 0.0 || p.x >= 1.0 || p.y <= 0.0 || p.y >= 1.0 || p.z >= 1.0) return 1.0;
#ifdef FAST_SHADOW
  vec4 t0 = texture2D(uShadowMap, p.xy);
  float d0 = dot(t0, vec4(1.0, 1.0 / 255.0, 1.0 / 65025.0, 1.0 / 16581375.0));
  return (p.z - 0.0015 > d0) ? 1.0 - uShadow.x : 1.0;
#else
  if (uShadow.y < 0.0) {
    vec4 t1 = texture2D(uShadowMap, p.xy);
    float d1 = dot(t1, vec4(1.0, 1.0 / 255.0, 1.0 / 65025.0, 1.0 / 16581375.0));
    return (p.z - 0.0015 > d1) ? 1.0 - uShadow.x : 1.0;
  }
  if (uFx.z > 0.5) {
    // four reads on a circle turned differently for each pixel
    float a = 6.2831853 * fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    vec2 o = vec2(cos(a), sin(a)) * (uShadow.y * 1.5);
    vec2 q = vec2(-o.y, o.x);
    float hit = kbShadowTap(p.xy + o, p.z) + kbShadowTap(p.xy - o, p.z) + kbShadowTap(p.xy + q, p.z) + kbShadowTap(p.xy - q, p.z);
    return 1.0 - uShadow.x * hit * 0.25;
  }
  float dark = 0.0;
  for (int x = -1; x <= 1; x++) {
    for (int y = -1; y <= 1; y++) {
      vec4 t = texture2D(uShadowMap, p.xy + vec2(float(x), float(y)) * uShadow.y);
      float d = dot(t, vec4(1.0, 1.0 / 255.0, 1.0 / 65025.0, 1.0 / 16581375.0));
      if (p.z - 0.0015 > d) dark += 1.0;
    }
  }
  return 1.0 - uShadow.x * dark / 9.0;
#endif
}
void main() {
  vec4 base = uColor;
  if (uHasTex > 0.5) {
    vec4 t = texture2D(uTex, vUv);
    if (uMatcap > 0.5) t = texture2D(uTex, kbMatcapUv());
    if (t.a > 0.001) t.rgb = t.rgb / t.a;
    base *= t;
  }
#ifdef KB_CUTOUT
  if (base.a < uAlphaCut) discard;
#endif
  vec3 N = normalize(vNormal);
  if (!gl_FrontFacing) N = -N;
  vec3 V = normalize(uCamPos - vWorld);
  vec3 col;
  if (uUnlit > 0.5) {
    col = base.rgb;
  } else {
    vec3 lit = uAmbient;
    if (uGi > 0.5) lit += mix(uGround, uSky, N.y * 0.5 + 0.5);
    // ambient occlusion by height: less ambient light close to the ground
    lit *= 1.0 - uAo.x * (1.0 - clamp((vWorld.y - uAo.y) / uAo.z, 0.0, 1.0));
    lit *= kbContact(N, vWorld);
    vec3 spec = vec3(0.0);
#ifdef KB_GOURAUD
    if (gl_FrontFacing) {
      lit += vLit;
      if (uShadow.z >= 0.0) lit += vSunLit * sunShadow(N);
    } else
#endif
    for (int i = 0; i < MAXL; i++) {
      if (float(i) >= uLightCount) break;
      vec3 L;
      float att = 1.0;
      if (uLightPos[i].w < 0.5) {
        L = uLightPos[i].xyz;
      } else {
        vec3 d = uLightPos[i].xyz - vWorld;
        float dist = length(d);
        L = d / max(dist, 0.0001);
        float r = uLightCol[i].w;
        if (r > 0.0) {
          float x = clamp(1.0 - (dist * dist) / (r * r), 0.0, 1.0);
          att = x * x;
        } else {
          att = 1.0 / (1.0 + dist * dist);
        }
      }
      if (abs(float(i) - uShadow.z) < 0.5) att *= sunShadow(N);
      float nl = max(dot(N, L), 0.0);
      lit += uLightCol[i].rgb * (nl * att);
      if (nl > 0.0) {
        vec3 H = normalize(L + V);
        spec += uLightCol[i].rgb * (pow(max(dot(N, H), 0.0), uSpec.y) * uSpec.x * att);
      }
      if (uFx.x > 1.5) lit += uLightCol[i].rgb * ((kbWrap(dot(N, L)) - max(dot(N, L), 0.0)) * att); // kb-style
      if (uFx.x > 0.5) spec = vec3(0.0); // kb-style
    }
    if (uKbEdge > 0.0) { float g = 1.0 - max(dot(N, V), 0.0); g *= g; spec *= 1.0 + uKbEdge * 6.0 * g * g; } // kb-style
    col = base.rgb * lit + spec;
  }
  if (uReflect > 0.0 && uUnlit < 0.5) {
    vec3 env = mix(uGround, uSky, smoothstep(-0.2, 0.4, reflect(-V, N).y)) * 1.6;
    float rim = 1.0 - max(dot(N, V), 0.0);
    float edge = rim * rim * rim;
    col = mix(col, env, uReflect * (0.35 + 0.65 * edge));
  }
  if (uFx.y > 0.0 && uUnlit < 0.5) {
    float back = 1.0 - max(dot(N, V), 0.0);
    col += uSky * (back * back * back * uFx.y);
  }
  col += uEmissive;
  if (uUnlit < 0.5) col = kbTone(col);
  float fogK = vFogK >= 0.0 ? vFogK : kbFogKeep(uFog.a, uCamPos, vWorld);
  col = mix(kbFogColor(uFog.rgb, uCamPos, vWorld), col, fogK);
  gl_FragColor = vec4(col * base.a, base.a);
}
"""


    /**
     * 12.1.0 beta 43: [FRAG] with the lighting maths in `mediump` (16 bit) and `highp` kept where a mistake would show: positions, light
     * distances and fall-off, the sun shadow lookup, the height maths and the fog distance. The declarations are the same as in [FRAG], so
     * [instFrag] makes its text the same way. The first test makes the lighting and the highlight as light as possible; what glitches
     * goes back to full precision.
     */
    val FRAG_MP: String = FRAG.substringBefore("void main() {") + """void main() {
  mediump vec4 base = uColor;
  if (uHasTex > 0.5) {
    mediump vec4 t = texture2D(uTex, vUv);
    if (uMatcap > 0.5) t = texture2D(uTex, kbMatcapUv());
    if (t.a > 0.001) t.rgb = t.rgb / t.a;
    base *= t;
  }
#ifdef KB_CUTOUT
  if (base.a < uAlphaCut) discard;
#endif
  vec3 Nh = normalize(vNormal);
  if (!gl_FrontFacing) Nh = -Nh;
  mediump vec3 N = Nh;
  vec3 Vh = normalize(uCamPos - vWorld);
  mediump vec3 V = Vh;
  mediump vec3 col;
  if (uUnlit > 0.5) {
    col = base.rgb;
  } else {
    mediump vec3 gr = uGround;
    mediump vec3 sk = uSky;
    mediump vec2 sp = uSpec;
    mediump vec3 lit = uAmbient;
    if (uGi > 0.5) lit += mix(gr, sk, N.y * 0.5 + 0.5);
    // ambient occlusion by height: less ambient light close to the ground (the height maths stays in full precision)
    float aoHigh = 1.0 - uAo.x * (1.0 - clamp((vWorld.y - uAo.y) / uAo.z, 0.0, 1.0));
    mediump float ao = aoHigh;
    lit *= ao;
    lit *= kbContact(N, vWorld);
    mediump vec3 spec = vec3(0.0);
#ifdef KB_GOURAUD
    if (gl_FrontFacing) {
      lit += vLit;
      if (uShadow.z >= 0.0) lit += vSunLit * sunShadow(Nh);
    } else
#endif
    for (int i = 0; i < MAXL; i++) {
      if (float(i) >= uLightCount) break;
      vec3 L;
      float att = 1.0;
      if (uLightPos[i].w < 0.5) {
        L = uLightPos[i].xyz;
      } else {
        vec3 d = uLightPos[i].xyz - vWorld;
        float dist = length(d);
        L = d / max(dist, 0.0001);
        float r = uLightCol[i].w;
        if (r > 0.0) {
          float x = clamp(1.0 - (dist * dist) / (r * r), 0.0, 1.0);
          att = x * x;
        } else {
          att = 1.0 / (1.0 + dist * dist);
        }
      }
      if (abs(float(i) - uShadow.z) < 0.5) att *= sunShadow(Nh);
      mediump float am = att;
      mediump vec3 Lm = L;
      mediump vec3 lc = uLightCol[i].rgb;
      mediump float nl = max(dot(N, Lm), 0.0);
      lit += lc * (nl * am);
      if (nl > 0.0 && sp.x > 0.0) {
        mediump vec3 H = normalize(Lm + V);
        spec += lc * (pow(max(dot(N, H), 0.0), sp.y) * sp.x * am);
      }
      if (uFx.x > 1.5) lit += lc * ((kbWrap(dot(N, Lm)) - max(dot(N, Lm), 0.0)) * am); // kb-style
      if (uFx.x > 0.5) spec = vec3(0.0); // kb-style
    }
    if (uKbEdge > 0.0) { mediump float g = 1.0 - max(dot(N, V), 0.0); g *= g; spec *= 1.0 + uKbEdge * 6.0 * g * g; } // kb-style
    col = base.rgb * lit + spec;
  }
  if (uReflect > 0.0 && uUnlit < 0.5) {
    mediump vec3 grE = uGround;
    mediump vec3 skE = uSky;
    mediump float rf = uReflect;
    mediump vec3 env = mix(grE, skE, smoothstep(-0.2, 0.4, reflect(-V, N).y)) * 1.6;
    mediump float rim = 1.0 - max(dot(N, V), 0.0);
    mediump float edge = rim * rim * rim;
    col = mix(col, env, rf * (0.35 + 0.65 * edge));
  }
  if (uFx.y > 0.0 && uUnlit < 0.5) {
    float back = 1.0 - max(dot(N, V), 0.0);
    col += uSky * (back * back * back * uFx.y);
  }
  mediump vec3 em = uEmissive;
  col += em;
  if (uUnlit < 0.5) col = kbTone(col);
  float fogK = vFogK >= 0.0 ? vFogK : kbFogKeep(uFog.a, uCamPos, vWorld);
  mediump float fk = fogK;
  mediump vec3 fogRgb = kbFogColor(uFog.rgb, uCamPos, vWorld);
  col = mix(fogRgb, col, fk);
  gl_FragColor = vec4(col * base.a, base.a);
}
"""

    /**
     * 12.1.0 beta 22: [FRAG] with the fast shadow switch applied. Fast shadows read the shadow picture once per pixel instead of nine times
     * (the 3x3 filter): harder edges, a ninth of the reads. The text is the same as [FRAG] unless [fastShadow] is true.
     */
    fun frag(fastShadow: Boolean = false, mediump: Boolean = false, cutout: Boolean = false, gouraud: Boolean = false): String {
        val src = if (mediump) FRAG_MP else FRAG
        // 12.2.0 beta 94: only the cutout variant has the alpha test (`discard`), so a pixel of a solid surface can be hidden before it is shaded
        val defs = (if (fastShadow) "\n#define FAST_SHADOW" else "") + (if (cutout) "\n#define KB_CUTOUT" else "") + (if (gouraud) "\n#define KB_GOURAUD" else "")
        return if (defs.isEmpty()) src else src.replace("#define MAXL 8", "#define MAXL 8$defs")
    }

    // ------------------------------------------------------------------ 12.1.0 alpha 17: the instanced programs (OpenGL ES 3.0)

    /**
     * The vertex shader of an instanced draw: the model matrix, the normal matrix, the colour, the emissive colour and the specular
     * numbers come per instance (attributes with divisor 1, see [InstanceLayout]) instead of as uniforms. Only plain parts: no joints.
     * The colour and the numbers leave as `flat` values, they are the same over a whole triangle.
     */
    fun instVert(gouraud: Boolean = false): String = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = ${InstanceLayout.LOC_MODEL}) in vec4 iM0;
layout(location = ${InstanceLayout.LOC_MODEL + 1}) in vec4 iM1;
layout(location = ${InstanceLayout.LOC_MODEL + 2}) in vec4 iM2;
layout(location = ${InstanceLayout.LOC_MODEL + 3}) in vec4 iM3;
layout(location = ${InstanceLayout.LOC_NORMAL}) in vec3 iN0;
layout(location = ${InstanceLayout.LOC_NORMAL + 1}) in vec3 iN1;
layout(location = ${InstanceLayout.LOC_NORMAL + 2}) in vec3 iN2;
layout(location = ${InstanceLayout.LOC_COLOR}) in vec4 iColor;
layout(location = ${InstanceLayout.LOC_EM_SPEC}) in vec4 iEmSpec;
layout(location = ${InstanceLayout.LOC_SHININESS}) in float iShin;
uniform mat4 uViewProj;
uniform mat4 uShadowMat;
uniform float uShadowOff;
out vec3 vWorld;
out vec3 vNormal;
out vec2 vUv;
out vec3 vShadowP;
out vec3 vShadowD;
flat out vec4 vColor;
flat out vec3 vEmissive;
flat out vec2 vSpec;
${VFOG_DECL.replace("OUT", "out")}${if (gouraud) GOURAUD_DECL.replace("OUT", "out") else ""}void main() {
  vec4 w = mat4(iM0, iM1, iM2, iM3) * vec4(aPos, 1.0);
  vWorld = w.xyz;
  vec3 nw = mat3(iN0, iN1, iN2) * aNormal;
  vNormal = nw;
$SHADOW_COORD$VFOG_MAIN${if (gouraud) GOURAUD_MAIN else ""}  vUv = aUv;
  vColor = iColor;
  vEmissive = iEmSpec.rgb;
  vSpec = vec2(iEmSpec.a, iShin);
  gl_Position = uViewProj * w;
}
"""

    /**
     * The fragment shader of an instanced draw, made from [FRAG] so the lighting exists once: the same text in GLSL ES 3.00 words
     * (`in`, `texture`, an output variable), with the colour, the emissive colour and the specular numbers read from the vertex shader
     * instead of from uniforms. The names are the same as in the plain shader, except those three, which start with `v`.
     */
    fun instFrag(fastShadow: Boolean = false, mediump: Boolean = false, ubo: Boolean = false, cutout: Boolean = false, gouraud: Boolean = false): String =
        instFromPlain(frag(fastShadow, mediump, cutout, gouraud), ubo)

    /**
     * 12.2.0 beta 75: [instFrag]'s change of words as a function of any plain fragment shader text, so the fragment shader of a shader file
     * ([ShaderHook.build]) can be drawn in instanced groups too. The derivatives are part of GLSL ES 3.00, so the extension line goes and the branch
     * that `#ifdef GL_OES_standard_derivatives` guards is always on. `textureCube` becomes `texture`.
     */
    fun instFromPlain(plain: String, ubo: Boolean): String = materialBlock("#version 300 es\n" + plain
        .replace("#extension GL_OES_standard_derivatives : enable\n", "")
        .replace("#ifdef GL_OES_standard_derivatives", "#if 1")
        .replace("varying vec3 vWorld;", "in vec3 vWorld;")
        .replace("varying vec3 vNormal;", "in vec3 vNormal;")
        .replace("varying vec2 vUv;", "in vec2 vUv;")
        .replace("varying vec3 vShadowP;", "in vec3 vShadowP;")
        .replace("varying vec3 vShadowD;", "in vec3 vShadowD;")
        .replace("varying float vFogK;", "in float vFogK;")
        .replace("varying vec3 vLit;", "in vec3 vLit;")
        .replace("varying vec3 vSunLit;", "in vec3 vSunLit;")
        .replace("uniform vec4 uColor;", "flat in vec4 vColor;")
        .replace("uniform vec3 uEmissive;", "flat in vec3 vEmissive;")
        .replace("uniform vec2 uSpec;", "flat in vec2 vSpec;")
        .replace("uColor", "vColor")
        .replace("uEmissive", "vEmissive")
        .replace("uSpec", "vSpec")
        .replace("texture2D(", "texture(")
        .replace("textureCube(", "texture(")
        .replace("#define MAXL 8", "#define MAXL 8\nout vec4 fragColor;")
        .replace("gl_FragColor", "fragColor"),
        ubo)

    /** 12.2.0 beta 60: the block the instanced programs read the settings of a group from (see Scene3dRenderer, the material buffer). */
    const val MATERIAL_BLOCK_NAME = "KbMaterial"

    /**
     * 12.2.0 beta 60: with [ubo], the four per-group numbers (picture yes or no, unlit, alpha cut, reflection) are members of one std140 block
     * instead of four plain uniforms. The names stay the same, so the lighting text is not touched.
     */
    internal fun materialBlock(text: String, ubo: Boolean): String {
        if (!ubo) return text
        val block = "layout(std140) uniform $MATERIAL_BLOCK_NAME {\n  float uHasTex;\n  float uUnlit;\n  float uAlphaCut;\n  float uReflect;\n};"
        return text
            .replace("uniform float uHasTex;", block)
            .replace("uniform float uUnlit;", "")
            .replace("uniform float uAlphaCut;", "")
            .replace("uniform float uReflect;", "")
    }

    /** The shadow pass of the instanced draw: [DEPTH_FRAG] in GLSL ES 3.00 words. */
    fun instDepthFrag(): String = "#version 300 es\n" + DEPTH_FRAG
        .replace("void main()", "out vec4 fragColor;\nvoid main()")
        .replace("gl_FragColor", "fragColor")

    /**
     * 12.2.0 beta 94: the shadow pass of an instanced group with an alpha cut: [DEPTH_FRAG_CUT] in GLSL ES 3.00 words. The colour comes from the
     * instance (vColor), the picture and the alpha cut are plain uniforms (a group sets them before its call).
     */
    fun instDepthFragCut(): String = "#version 300 es\n" + DEPTH_FRAG_CUT
        .replace("varying vec2 vUv;", "in vec2 vUv;\nflat in vec4 vColor;")
        .replace("uniform vec4 uColor;\n", "")
        .replace("uColor", "vColor")
        .replace("texture2D(", "texture(")
        .replace("void main()", "out vec4 fragColor;\nvoid main()")
        .replace("gl_FragColor", "fragColor")
}
