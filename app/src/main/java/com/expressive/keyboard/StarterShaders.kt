package com.expressive.keyboard

/**
 * 12.2.0 beta 75: the starter shaders of the MCP tool write_starter_shader. docs/shaders/<name>.frag holds the same text.
 * Both pass [ShaderHook.check] (StarterShadersTest). No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object StarterShaders {
    val NAMES = listOf("toon", "pbr_lite")

    /** 12.3.0 beta 51: used for objects with a reflection picture and no shader file (see [ShaderHook.ENV_BUILTIN]). Not offered to MCP. */
    const val ENV_REFLECT = """// kb: ownreflect
vec3 shadeFinish(vec3 base, vec3 lit, vec3 normal, vec3 view, float time) {
  if (uReflect <= 0.0) return lit;
  float e = 1.0 - max(dot(normal, view), 0.0);
  float fresnel = e * e * e * e * e;
  vec3 env = kbEnv(reflect(-view, normal), 0.0);
  return mix(lit, env, uReflect * mix(0.5, 1.0, fresnel));
}
"""

    fun text(name: String): String? = when (name) {
        "toon" -> TOON
        "pbr_lite" -> PBR_LITE
        else -> null
    }

    private const val TOON = """// Toon / cel shader (12.2.0 beta 75). Light cut into 3 bands, a small hard highlight, a rim light and a dark fake outline.
// Put it on an object: "material": { "shader": "shaders/toon.frag" }. No picture reads, no loops, no pow: cheap on the Redmi 9C.

vec3 shadeLight(vec3 base, vec3 normal, vec3 view, vec3 light, vec3 lightColor, float atten) {
  float nl = dot(normal, light);
  // 3 bands: dark (0), middle (0.6), bright (1.0), with a very short smooth edge so the band lines do not crawl
  float band = 0.6 * smoothstep(0.10, 0.16, nl) + 0.4 * smoothstep(0.50, 0.56, nl);
  float spot = smoothstep(0.965, 0.975, dot(normal, normalize(light + view))) * step(0.0, nl);
  return (base * band + vec3(spot * 0.25)) * lightColor * atten;
}

vec3 shadeFinish(vec3 base, vec3 lit, vec3 normal, vec3 view, float time) {
  float edgeness = 1.0 - max(dot(normal, view), 0.0);
  float rim = smoothstep(0.62, 0.70, edgeness);   // light band along the edge
  float line = smoothstep(0.90, 0.95, edgeness);  // thin dark band at the very edge = fake outline
  return mix(lit + base * rim * 0.35, vec3(0.03), line);
}
"""

    private const val PBR_LITE = """// PBR-lite (12.2.0 beta 75). Metallic and roughness as two numbers, GGX highlight, Schlick Fresnel, and a fake environment from the scene's sky and ground colours.
// Change kMetallic and kRoughness (0 to 1) per file. One file = one material.
// Normal map: name a picture in the material ("normalMap": "textures/brick_n.png", OpenGL style, green up). The line below asks the engine to use it.
// Environment: name a picture in the material ("envMap": "textures/sky.png"): 2:1 with the sky at the top, or a cube map as a 6:1 strip or a 4:3 cross. Without one the engine's sky / ground gradient is used, so it is flat.
// kb: normalmap
// Packed picture: name one in the material ("ormMap": "textures/brick_orm.png", from generate_texture maps ["orm"]): red = ambient occlusion, green = roughness, blue = metallic. They scale kRoughness and kMetallic.
// kb: orm
// Glow picture: name one in the material ("emissiveMap": "textures/lamp_e.png"). It is added to the colour.
// kb: emissive

const float kMetallic = 0.0;
const float kRoughness = 0.5;

vec3 shadeLight(vec3 base, vec3 normal, vec3 view, vec3 light, vec3 lightColor, float atten) {
  float nl = max(dot(normal, light), 0.0);
  if (nl <= 0.0) return vec3(0.0);
  float rough = kbRough(kRoughness);                        // kRoughness times the green of the orm picture, when the material has one
  float metal = kbMetal(kMetallic);                         // kMetallic times the blue of it
  vec3 H = normalize(light + view);
  float nh = max(dot(normal, H), 0.0);
  float vh = max(dot(view, H), 0.0);
  float a = max(rough, 0.08);
  a = a * a;
  float a2 = a * a;
  float d = nh * nh * (a2 - 1.0) + 1.0;
  float D = a2 / (d * d + 0.0001);                          // GGX, written without the 1/pi so it matches the engine's light scale
  vec3 F0 = mix(vec3(0.04), base, metal);
  float f = 1.0 - vh;
  f = f * f * f * f * f;                                    // Schlick (1 - vh)^5 without pow
  vec3 F = F0 + (1.0 - F0) * f;
  vec3 spec = min(D * F / (4.0 * max(vh * vh, 0.05)), vec3(4.0));
  vec3 diffuse = base * (1.0 - metal);
  return (diffuse + spec) * lightColor * (nl * atten);
}

vec3 shadeFinish(vec3 base, vec3 lit, vec3 normal, vec3 view, float time) {
  float rough = kbRough(kRoughness);
  float metal = kbMetal(kMetallic);
  float ao = kbAo();                                        // the red of the orm picture (1 without one): darkens the reflection and half of the light
  float ndv = max(dot(normal, view), 0.0);
  vec3 R = reflect(-view, normal);
  vec3 env = kbEnv(R, rough);                               // the environment picture blurred by roughness, or the sky / ground gradient
  vec3 F0 = mix(vec3(0.04), base, metal);
  float f = 1.0 - ndv;
  f = f * f * f * f * f;
  vec3 F = F0 + (max(vec3(1.0 - rough), F0) - F0) * f;
  return lit * mix(1.0, ao, 0.5) + env * F * (1.0 - 0.8 * rough) * ao + kbEmissive();   // kbEmissive(): the glow picture, black without one
}
"""
}
