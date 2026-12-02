package com.daydrift.app.render;

import android.opengl.GLES20;
import com.daydrift.app.model.WallpaperConfig;

/**
 * High-efficiency GLSL ES 2.0 fragment shaders tuned for smooth 120fps/144fps mobile GPUs.
 * Designed around deep obsidian contrast so overlaid countdown typography stays legible.
 */
public final class MotionShaderPrograms {
    private MotionShaderPrograms() {}

    public static final String VERTEX_SHADER =
        "attribute vec4 aPosition;\n" +
        "attribute vec2 aTexCoord;\n" +
        "varying vec2 vUv;\n" +
        "void main() {\n" +
        "  gl_Position = aPosition;\n" +
        "  vUv = aTexCoord;\n" +
        "}\n";

    private static final String HEADER =
        "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
        "precision highp float;\n" +
        "#else\n" +
        "precision mediump float;\n" +
        "#endif\n" +
        "varying vec2 vUv;\n" +
        "uniform float uTime;\n" +
        "uniform vec2 uResolution;\n" +
        "uniform vec3 uPrimary;\n" +
        "uniform vec3 uAccent;\n" +
        "uniform float uDim;\n" +
        "uniform float uParallax;\n";

    // 1. Aurora Flow: Luminous vertical & diagonal silk ribbons over deep midnight obsidian
    public static final String FRAG_AURORA = HEADER +
        "void main() {\n" +
        "  vec2 aspect = vec2(uResolution.x / max(uResolution.y, 1.0), 1.0);\n" +
        "  vec2 uv = (vUv - 0.5) * aspect;\n" +
        "  uv.x += (uParallax - 0.5) * 0.16;\n" +
        "  float t = uTime * 0.45;\n" +
        "  float w1 = sin(uv.x * 2.8 + t + cos(uv.y * 1.9 - t * 0.7) * 1.2);\n" +
        "  float w2 = sin(uv.y * 3.2 - t * 0.8 + sin(uv.x * 2.4 + t * 0.6) * 1.4);\n" +
        "  float band1 = smoothstep(0.9, 0.0, abs(uv.y * 1.25 - w1 * 0.24 - 0.08));\n" +
        "  float band2 = smoothstep(1.0, 0.0, abs(uv.y * 1.1 + w2 * 0.28 + 0.18));\n" +
        "  float glow = smoothstep(1.15, 0.0, length(uv + vec2(sin(t * 0.3) * 0.18, cos(t * 0.25) * 0.15)));\n" +
        "  vec3 base = vec3(0.025, 0.032, 0.055);\n" +
        "  vec3 col = base + uPrimary * (band1 * 0.48 + glow * 0.18) + uAccent * (band2 * 0.44);\n" +
        "  col *= (1.0 - clamp(uDim, 0.0, 0.85));\n" +
        "  gl_FragColor = vec4(col, 1.0);\n" +
        "}\n";

    // 2. Liquid Mesh: Smooth morphing spatial color fields
    public static final String FRAG_LIQUID = HEADER +
        "void main() {\n" +
        "  vec2 aspect = vec2(uResolution.x / max(uResolution.y, 1.0), 1.0);\n" +
        "  vec2 p = (vUv - 0.5) * aspect;\n" +
        "  p.x += (uParallax - 0.5) * 0.14;\n" +
        "  float t = uTime * 0.55;\n" +
        "  vec2 c1 = vec2(sin(t * 0.7) * 0.28, cos(t * 0.5) * 0.34);\n" +
        "  vec2 c2 = vec2(cos(t * 0.6) * 0.30, sin(t * 0.8 + 1.5) * 0.32);\n" +
        "  vec2 c3 = vec2(sin(t * 0.4 + 3.1) * 0.22, cos(t * 0.65 + 2.0) * 0.26);\n" +
        "  float d1 = exp(-3.4 * dot(p - c1, p - c1));\n" +
        "  float d2 = exp(-3.2 * dot(p - c2, p - c2));\n" +
        "  float d3 = exp(-3.8 * dot(p - c3, p - c3));\n" +
        "  vec3 mixCol = mix(uPrimary, uAccent, 0.5 + 0.5 * sin(t * 0.3 + p.y * 2.0));\n" +
        "  vec3 col = vec3(0.03, 0.035, 0.055) + uPrimary * (d1 * 0.58) + uAccent * (d2 * 0.55) + mixCol * (d3 * 0.38);\n" +
        "  col *= (1.0 - clamp(uDim, 0.0, 0.85));\n" +
        "  gl_FragColor = vec4(col, 1.0);\n" +
        "}\n";

    // 3. Starfield Drift: Crisp 120fps layered particles + subtle nebula wash
    public static final String FRAG_STARFIELD = HEADER +
        "float hash21(vec2 p) {\n" +
        "  p = fract(p * vec2(234.34, 435.345));\n" +
        "  p += dot(p, p + 34.23);\n" +
        "  return fract(p.x * p.y);\n" +
        "}\n" +
        "float starLayer(vec2 uv, float scale, float speed) {\n" +
        "  vec2 st = uv * scale + vec2(0.0, -uTime * speed);\n" +
        "  vec2 gv = fract(st) - 0.5;\n" +
        "  vec2 id = floor(st);\n" +
        "  float n = hash21(id);\n" +
        "  if (n < 0.72) return 0.0;\n" +
        "  vec2 off = vec2(fract(n * 17.3) - 0.5, fract(n * 43.1) - 0.5) * 0.65;\n" +
        "  float d = length(gv - off);\n" +
        "  float size = mix(0.025, 0.065, fract(n * 91.7));\n" +
        "  float twinkle = 0.65 + 0.35 * sin(uTime * 2.2 + n * 40.0);\n" +
        "  return smoothstep(size, size * 0.15, d) * twinkle;\n" +
        "}\n" +
        "void main() {\n" +
        "  vec2 aspect = vec2(uResolution.x / max(uResolution.y, 1.0), 1.0);\n" +
        "  vec2 uv = (vUv - 0.5) * aspect;\n" +
        "  uv.x += (uParallax - 0.5) * 0.22;\n" +
        "  float s1 = starLayer(uv, 6.0, 0.22);\n" +
        "  float s2 = starLayer(uv + 3.7, 11.0, 0.13) * 0.75;\n" +
        "  float s3 = starLayer(uv + 7.1, 18.0, 0.07) * 0.5;\n" +
        "  float neb = 0.5 + 0.5 * sin(uv.x * 2.5 + uTime * 0.2 + cos(uv.y * 2.2));\n" +
        "  vec3 col = vec3(0.022, 0.026, 0.045) + mix(uAccent, uPrimary, neb) * 0.16;\n" +
        "  col += mix(vec3(0.95), uPrimary, 0.35) * s1;\n" +
        "  col += mix(vec3(0.95), uAccent, 0.45) * s2;\n" +
        "  col += vec3(0.85, 0.9, 1.0) * s3;\n" +
        "  col *= (1.0 - clamp(uDim, 0.0, 0.85));\n" +
        "  gl_FragColor = vec4(col, 1.0);\n" +
        "}\n";

    // 4. Neon Wave: Razor-smooth glowing harmonic waveforms
    public static final String FRAG_NEON_WAVE = HEADER +
        "void main() {\n" +
        "  vec2 aspect = vec2(uResolution.x / max(uResolution.y, 1.0), 1.0);\n" +
        "  vec2 uv = (vUv - 0.5) * aspect;\n" +
        "  uv.x += (uParallax - 0.5) * 0.12;\n" +
        "  vec3 col = vec3(0.022, 0.028, 0.048);\n" +
        "  float t = uTime * 1.15;\n" +
        "  for (int i = 0; i < 4; i++) {\n" +
        "    float fi = float(i);\n" +
        "    float yOff = (fi - 1.5) * 0.14;\n" +
        "    float wave = sin(uv.x * (3.2 + fi * 0.6) + t * (0.8 + fi * 0.15) + fi) * 0.11;\n" +
        "    float dist = abs(uv.y - (wave + yOff));\n" +
        "    float line = 0.008 / (dist + 0.006);\n" +
        "    vec3 waveCol = mix(uPrimary, uAccent, fi / 3.0);\n" +
        "    col += waveCol * clamp(line * 0.35, 0.0, 0.95);\n" +
        "  }\n" +
        "  col *= (1.0 - clamp(uDim, 0.0, 0.85));\n" +
        "  gl_FragColor = vec4(col, 1.0);\n" +
        "}\n";

    // 5. Prism Orbit: Soft depth-of-field bokeh discs & luminous rings
    public static final String FRAG_PRISM_ORBIT = HEADER +
        "void main() {\n" +
        "  vec2 aspect = vec2(uResolution.x / max(uResolution.y, 1.0), 1.0);\n" +
        "  vec2 uv = (vUv - 0.5) * aspect;\n" +
        "  uv.x += (uParallax - 0.5) * 0.18;\n" +
        "  vec3 col = vec3(0.025, 0.032, 0.052);\n" +
        "  float t = uTime * 0.5;\n" +
        "  for (int i = 0; i < 5; i++) {\n" +
        "    float fi = float(i);\n" +
        "    vec2 center = vec2(sin(t * (0.4 + fi * 0.11) + fi * 1.9) * 0.28, cos(t * (0.35 + fi * 0.09) + fi * 2.4) * 0.38);\n" +
        "    float r = 0.14 + 0.04 * sin(fi * 1.3);\n" +
        "    float d = length(uv - center);\n" +
        "    float disc = smoothstep(r + 0.06, r * 0.3, d) * 0.28;\n" +
        "    float rim = smoothstep(0.035, 0.0, abs(d - r)) * 0.32;\n" +
        "    vec3 orbCol = mix(uPrimary, uAccent, fi / 4.0);\n" +
        "    col += orbCol * (disc + rim);\n" +
        "  }\n" +
        "  col *= (1.0 - clamp(uDim, 0.0, 0.85));\n" +
        "  gl_FragColor = vec4(col, 1.0);\n" +
        "}\n";

    public static String getFragmentShaderForScene(String scene) {
        if (scene == null) return FRAG_AURORA;
        switch (scene) {
            case WallpaperConfig.SCENE_LIQUID:
                return FRAG_LIQUID;
            case WallpaperConfig.SCENE_STARFIELD:
                return FRAG_STARFIELD;
            case WallpaperConfig.SCENE_NEON_WAVE:
                return FRAG_NEON_WAVE;
            case WallpaperConfig.SCENE_PRISM_ORBIT:
                return FRAG_PRISM_ORBIT;
            case WallpaperConfig.SCENE_AURORA:
            default:
                return FRAG_AURORA;
        }
    }

    public static int linkProgram(String vertexSource, String fragmentSource) {
        int vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource);
        if (vs == 0) return 0;
        int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
        if (fs == 0) {
            GLES20.glDeleteShader(vs);
            return 0;
        }
        int program = GLES20.glCreateProgram();
        if (program != 0) {
            GLES20.glAttachShader(program, vs);
            GLES20.glAttachShader(program, fs);
            GLES20.glLinkProgram(program);
            int[] linkStatus = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0);
            if (linkStatus[0] != GLES20.GL_TRUE) {
                GLES20.glDeleteProgram(program);
                program = 0;
            }
        }
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        return program;
    }

    private static int compileShader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        if (shader == 0) return 0;
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            GLES20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }
}
