package com.ultracam.app.gl

/** Все GLSL ES 3.00 шейдеры конвейера. Вершинный шейдер общий. */
object Shaders {

    const val VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
uniform mat4 uTexMat;
out vec2 vUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUv = (uTexMat * vec4(aUv, 0.0, 1.0)).xy;
}
"""

    /** Приём кадра камеры (external OES) в обычную текстуру. */
    const val FS_OES = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTex;
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    o = vec4(texture(uTex, vUv).rgb, 1.0);
}
"""

    /** Запасной вариант приёма кадра для старых драйверов (GLSL ES 1.00 работает и в контексте ES 3.0). */
    const val VS_100 = """attribute vec2 aPos;
attribute vec2 aUv;
uniform mat4 uTexMat;
varying vec2 vUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUv = (uTexMat * vec4(aUv, 0.0, 1.0)).xy;
}
"""

    const val FS_OES_100 = """#extension GL_OES_EGL_image_external : require
precision highp float;
uniform samplerExternalOES uTex;
varying vec2 vUv;
void main() {
    gl_FragColor = vec4(texture2D(uTex, vUv).rgb, 1.0);
}
"""

    const val FS_COPY = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D uTex;
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    o = texture(uTex, vUv);
}
"""

    /** Понижение разрешения «виртуальной матрицы» через mip-уровень. */
    const val FS_LOWRES = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D uTex;
uniform float uLod;
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    o = vec4(textureLod(uTex, vUv, uLod).rgb, 1.0);
}
"""

    /** Накопление во времени: смаз движения («длинная выдержка») и световые следы. */
    const val FS_TEMPORAL = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D uCur;
uniform sampler2D uPrev;
uniform float uAmt;
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    vec3 c = texture(uCur, vUv).rgb;
    vec3 p = texture(uPrev, vUv).rgb;
    float lp = max(p.r, max(p.g, p.b));
    vec3 avg = mix(c, p, uAmt * 0.88);
    vec3 trail = max(c, p * (0.80 + 0.17 * uAmt));
    float t = smoothstep(0.45, 0.90, lp) * uAmt;
    o = vec4(mix(avg, trail, t), 1.0);
}
"""

    /** Выделение ярких источников света (4 отсчёта, чтобы маленькие огни не терялись). */
    const val FS_HIGHLIGHT = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D uTex;
uniform float uLod;
uniform float uThr;
uniform float uKnee;
uniform float uGain;
uniform float uClip;
uniform vec2 uOff;
in vec2 vUv;
layout(location = 0) out vec4 o;

vec3 hl(vec2 uv) {
    vec3 c = textureLod(uTex, uv, uLod).rgb;
    // яркость = смесь max-канала и светимости: чистый насыщенный цвет (красная вывеска, синяя ткань)
    // даёт ~60% свечения вместо 100%, а настоящий белый источник — полное
    float mx = max(c.r, max(c.g, c.b));
    float br = mix(mx, dot(c, vec3(0.2126, 0.7152, 0.0722)), 0.4);
    float k = max(uKnee, 0.001);
    float rq = clamp(br - (uThr - k), 0.0, 2.0 * k);
    rq = 0.25 / k * rq * rq;
    float w = max(rq, br - uThr) / max(br, 0.0001);
    float boost = 1.0 + uClip * smoothstep(0.90, 1.0, br);
    return c * w * boost * uGain;
}

void main() {
    vec3 s = hl(vUv + vec2(-uOff.x, -uOff.y))
           + hl(vUv + vec2(uOff.x, -uOff.y))
           + hl(vUv + vec2(-uOff.x, uOff.y))
           + hl(vUv + vec2(uOff.x, uOff.y));
    o = vec4(s * 0.25, 1.0);
}
"""

    /** Двойной фильтр (dual filter): вниз. uTexel = 1 / размер ИСТОЧНИКА. */
    const val FS_DOWN = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D uTex;
uniform vec2 uTexel;
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    vec3 c = texture(uTex, vUv).rgb * 4.0;
    c += texture(uTex, vUv + vec2(-uTexel.x, -uTexel.y)).rgb;
    c += texture(uTex, vUv + vec2(uTexel.x, -uTexel.y)).rgb;
    c += texture(uTex, vUv + vec2(-uTexel.x, uTexel.y)).rgb;
    c += texture(uTex, vUv + vec2(uTexel.x, uTexel.y)).rgb;
    o = vec4(c / 8.0, 1.0);
}
"""

    /** Двойной фильтр: вверх + сложение с уровнем выше. uHalf = 0.5 / размер НИЖНЕГО уровня. */
    const val FS_UP = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D uLow;
uniform sampler2D uHigh;
uniform vec2 uHalf;
uniform float uScatter;
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    vec3 s = texture(uLow, vUv + vec2(-uHalf.x * 2.0, 0.0)).rgb;
    s += texture(uLow, vUv + vec2(-uHalf.x, uHalf.y)).rgb * 2.0;
    s += texture(uLow, vUv + vec2(0.0, uHalf.y * 2.0)).rgb;
    s += texture(uLow, vUv + vec2(uHalf.x, uHalf.y)).rgb * 2.0;
    s += texture(uLow, vUv + vec2(uHalf.x * 2.0, 0.0)).rgb;
    s += texture(uLow, vUv + vec2(uHalf.x, -uHalf.y)).rgb * 2.0;
    s += texture(uLow, vUv + vec2(0.0, -uHalf.y * 2.0)).rgb;
    s += texture(uLow, vUv + vec2(-uHalf.x, -uHalf.y)).rgb * 2.0;
    vec3 h = texture(uHigh, vUv).rgb;
    o = vec4(h + s / 12.0 * uScatter, 1.0);
}
"""

    /** Направленное понижение (горизонтальное или вертикальное): ядро 1-3-3-1. */
    const val FS_DIR_DOWN = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D uTex;
uniform vec2 uStep;
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    vec3 s = texture(uTex, vUv - uStep * 1.5).rgb
           + texture(uTex, vUv - uStep * 0.5).rgb * 3.0
           + texture(uTex, vUv + uStep * 0.5).rgb * 3.0
           + texture(uTex, vUv + uStep * 1.5).rgb;
    o = vec4(s / 8.0, 1.0);
}
"""

    /** Направленное повышение со сложением. uStep = шаг вдоль оси в НИЖНЕМ уровне. */
    const val FS_DIR_UP = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D uLow;
uniform sampler2D uHigh;
uniform vec2 uStep;
uniform float uScatter;
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    vec3 s = texture(uLow, vUv - uStep).rgb
           + texture(uLow, vUv).rgb * 2.0
           + texture(uLow, vUv + uStep).rgb;
    vec3 h = texture(uHigh, vUv).rgb;
    o = vec4(h + s * 0.25 * uScatter, 1.0);
}
"""

    /** Один проход «звезды» (лучи астигматизма): 5 отсчётов вдоль луча. */
    const val FS_STAR = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D uTex;
uniform vec2 uStep;
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    vec3 s = texture(uTex, vUv - uStep * 2.0).rgb * 0.12
           + texture(uTex, vUv - uStep).rgb * 0.23
           + texture(uTex, vUv).rgb * 0.30
           + texture(uTex, vUv + uStep).rgb * 0.23
           + texture(uTex, vUv + uStep * 2.0).rgb * 0.12;
    o = vec4(s, 1.0);
}
"""

    /** Основной композит: линза, мягкость, блики, EV, 3D-LUT, дымка, вспышка, виньетка. */
    const val FS_COMPOSITE = """#version 300 es
precision highp float;
precision highp sampler2D;
precision highp sampler3D;

uniform sampler2D uBase;
uniform sampler2D uBloom;
uniform sampler2D uHala;
uniform sampler2D uStreak;
uniform sampler2D uSmear;
uniform sampler2D uStar;
uniform sampler3D uLut;

uniform vec2 uSize;
uniform float uAspect;
uniform float uEv;
uniform float uLightKeep;
uniform float uDistort;
uniform float uChroma;
uniform float uVignette;
uniform float uEdgeBlur;
uniform float uSoft;
uniform float uSoftRadial;
uniform vec2 uSoftC;
uniform float uSharpen;
uniform float uJpeg;
uniform float uPoster;
uniform float uBloomAmt;
uniform vec3 uBloomTint;
uniform float uHalaAmt;
uniform vec3 uHalaTint;
uniform float uStreakAmt;
uniform vec3 uStreakTint;
uniform float uSmearAmt;
uniform vec3 uSmearTint;
uniform float uStarAmt;
uniform vec3 uStarTint;
uniform float uHaze;
uniform vec3 uHazeColor;
uniform float uFlash;
uniform float uLutScale;
uniform float uLutOff;

in vec2 vUv;
layout(location = 0) out vec4 o;

void main() {
    vec2 uv = vUv;
    vec2 c = uv - 0.5;
    vec2 ca2 = vec2(c.x * uAspect, c.y);
    float r2 = dot(ca2, ca2) / (0.25 * (uAspect * uAspect + 1.0));

    // дисторсия линзы (бочка), края сжимаются в кадр
    float sc = (1.0 + uDistort * r2) / (1.0 + uDistort);
    vec2 duv = 0.5 + c * sc;

    // уровень размытия: софт-фокус, мягкие края, радиальный софт
    float lod = uSoft * 3.0 + uEdgeBlur * r2 * 3.0;
    if (uSoftRadial > 0.0) {
        vec2 dd = vec2((uv.x - uSoftC.x) * uAspect, uv.y - uSoftC.y);
        lod += uSoftRadial * 3.5 * smoothstep(0.05, 0.55, length(dd));
    }

    vec3 col;
    if (uChroma > 0.0) {
        float ca = uChroma * 0.012;
        vec2 dr = 0.5 + c * (sc + ca);
        vec2 db = 0.5 + c * (sc - ca);
        col = vec3(textureLod(uBase, dr, lod).r,
                   textureLod(uBase, duv, lod).g,
                   textureLod(uBase, db, lod).b);
    } else {
        col = textureLod(uBase, duv, lod).rgb;
    }

    if (uSharpen > 0.0) {
        vec3 bl = textureLod(uBase, duv, lod + 1.3).rgb;
        col += (col - bl) * uSharpen * 1.6;
    }

    // JPEG-блоки 8x8
    if (uJpeg > 0.0) {
        float j = clamp(uJpeg, 0.0, 1.0);
        vec2 blk = (floor(duv * uSize / 8.0) * 8.0 + 4.0) / uSize;
        vec3 avg = textureLod(uBase, blk, 3.0).rgb;
        vec3 det = col - avg;
        float q = mix(120.0, 9.0, j);
        det = floor(det * q + 0.5) / q;
        float qa = mix(255.0, 20.0, j);
        avg = floor(avg * qa + 0.5) / qa;
        col = avg + det;
    }

    if (uPoster > 0.0) {
        float lv = mix(255.0, 10.0, clamp(uPoster, 0.0, 1.0));
        col = floor(col * lv + 0.5) / lv;
    }

    // экспокоррекция: при минусе света держатся ярче, тьма сгущается
    float lum = max(col.r, max(col.g, col.b));
    float g = exp2(uEv);
    if (uEv < 0.0) {
        g = mix(g, 1.0, uLightKeep * smoothstep(0.55, 0.95, lum));
    }
    col *= g;
    col = clamp(col, 0.0, 1.0);

    // оптические свечения (HDR) через мягкое «экранное» смешивание
    vec3 glow = vec3(0.0);
    if (uBloomAmt > 0.0) glow += texture(uBloom, uv).rgb * uBloomTint * uBloomAmt;
    if (uHalaAmt > 0.0) glow += texture(uHala, uv).rgb * uHalaTint * uHalaAmt;
    if (uStreakAmt > 0.0) glow += texture(uStreak, uv).rgb * uStreakTint * uStreakAmt;
    if (uSmearAmt > 0.0) glow += texture(uSmear, uv).rgb * uSmearTint * uSmearAmt;
    if (uStarAmt > 0.0) glow += texture(uStar, uv).rgb * uStarTint * uStarAmt;
    col = 1.0 - (1.0 - col) * exp(-glow);

    // цветовой пайплайн: 3D-LUT
    col = texture(uLut, clamp(col, 0.0, 1.0) * uLutScale + vec3(uLutOff)).rgb;

    // дымка / туман
    if (uHaze > 0.0) {
        float l2 = dot(col, vec3(0.299, 0.587, 0.114));
        col = mix(col, uHazeColor, uHaze * 0.45 * (1.0 - 0.5 * l2));
        col = mix(col, vec3(l2), uHaze * 0.2);
    }

    // жёсткая прямая вспышка: центр ярче, края проваливаются, контраст выше
    if (uFlash > 0.0) {
        float fl = clamp(uFlash, 0.0, 1.0);
        float f = exp(-r2 * 2.2);
        col *= mix(1.0, 0.35 + 1.25 * f, fl);
        vec3 cc = clamp(col, 0.0, 1.0);
        col = mix(col, cc * cc * (3.0 - 2.0 * cc), fl * 0.6);
    }

    if (uVignette > 0.0) {
        col *= 1.0 - clamp(uVignette, 0.0, 1.0) * smoothstep(0.15, 1.0, r2);
    }

    o = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

    /** Финал: видео/плёночная аналоговая обработка, зерно, шум сенсора, пыль. */
    const val FS_FINAL = """#version 300 es
precision highp float;
precision highp sampler2D;

uniform sampler2D uTex;
uniform vec2 uSize;
uniform float uAspect;
uniform float uTime;
uniform float uFrame;
uniform float uWeave;
uniform float uFlicker;
uniform float uDust;
uniform float uAnalog;
uniform float uVTexel;
uniform float uLines;
uniform float uLumaBlur;
uniform float uChromaBlur;
uniform float uChromaShift;
uniform float uScan;
uniform float uJitter;
uniform float uTracking;
uniform float uHead;
uniform float uDrop;
uniform float uStatic;
uniform float uGrain;
uniform float uGrainPx;
uniform float uGrainChroma;
uniform float uNoise;

in vec2 vUv;
layout(location = 0) out vec4 o;

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float hash21(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 hash32(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yxz + 33.33);
    return fract((p3.xxy + p3.yzz) * p3.zyx);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

void main() {
    vec2 uv = vUv;
    float t = uTime;
    float line = floor(uv.y * uLines);

    // дрожание кадра плёнки в рамке (gate weave)
    if (uWeave > 0.0) {
        uv += (vec2(hash11(uFrame * 1.7), hash11(uFrame * 3.1 + 9.0)) - 0.5) * uWeave * 0.006;
    }

    vec3 col;
    if (uAnalog > 0.5) {
        float jr = hash21(vec2(line, uFrame));
        float dx = 0.0;
        if (uJitter > 0.0) {
            dx += (jr - 0.5) * uJitter * 0.004;
            dx += sin(uv.y * 5.0 + t * 1.7) * uJitter * 0.0015;
        }
        float band = 0.0;
        if (uTracking > 0.0) {
            float bp = fract(t * 0.07);
            band = smoothstep(0.07, 0.0, abs(uv.y - bp)) * uTracking;
            dx += (jr - 0.5) * 0.05 * band;
        }
        float hs = 0.0;
        if (uHead > 0.0) {
            hs = smoothstep(0.07, 0.0, uv.y);
            dx += hs * hs * (0.03 + 0.05 * jr) * uHead;
        }

        float px = uVTexel;
        float yv = 0.0;
        float wy = 0.0;
        for (int i = -3; i <= 3; i++) {
            float fi = float(i);
            float w = exp(-fi * fi * 0.35);
            vec3 s = texture(uTex, vec2(uv.x + dx + fi * uLumaBlur * px * 0.7, uv.y)).rgb;
            yv += dot(s, vec3(0.299, 0.587, 0.114)) * w;
            wy += w;
        }
        yv /= wy;

        vec2 iq = vec2(0.0);
        float wc = 0.0;
        for (int i = -4; i <= 4; i++) {
            float fi = float(i);
            float w = exp(-fi * fi * 0.2);
            vec3 s = texture(uTex, vec2(uv.x + dx + (fi * uChromaBlur * 0.7 + uChromaShift) * px, uv.y)).rgb;
            iq += vec2(dot(s, vec3(0.596, -0.274, -0.322)), dot(s, vec3(0.211, -0.523, 0.312))) * w;
            wc += w;
        }
        iq /= wc;
        col = vec3(yv + 0.956 * iq.x + 0.621 * iq.y,
                   yv - 0.272 * iq.x - 0.647 * iq.y,
                   yv - 1.106 * iq.x + 1.703 * iq.y);

        if (band > 0.0 || hs > 0.0) {
            float nz = hash21(vec2(floor(uv.x * uSize.x * 0.35), line + uFrame * 3.0));
            col = mix(col, vec3(nz), clamp(band * 0.4 + hs * hs * 0.7 * uHead, 0.0, 0.9));
        }
        if (uScan > 0.0) {
            float sl = 0.5 - 0.5 * cos(uv.y * uLines * 6.2831853);
            col *= 1.0 - uScan * 0.55 * sl;
        }
        if (uDrop > 0.0) {
            float fq = floor(t * 30.0);
            float rr = hash21(vec2(line * 0.37, fq));
            if (rr < uDrop * 0.003) {
                float st = hash21(vec2(line, fq + 5.0));
                float ln2 = 0.04 + 0.2 * hash21(vec2(line + 3.0, fq));
                if (uv.x > st && uv.x < st + ln2) {
                    col = mix(col, vec3(0.92), 0.85);
                }
            }
        }
        if (uStatic > 0.0) {
            col += (hash21(floor(uv * uSize) + vec2(uFrame * 17.0, uFrame * 5.0)) - 0.5) * uStatic * 1.6;
        }
    } else {
        col = texture(uTex, uv).rgb;
    }

    // мерцание проектора / плёнки
    if (uFlicker > 0.0) {
        col *= 1.0 + (hash11(uFrame * 0.37) - 0.5) * uFlicker * 0.12;
    }

    // пыль, волоски и царапины
    if (uDust > 0.0) {
        for (int k = 0; k < 2; k++) {
            float sc = (k == 0) ? 60.0 : 25.0;
            vec2 g = vec2(uv.x * uAspect, uv.y) * sc;
            vec2 id = floor(g);
            float rnd = hash21(id + vec2(uFrame * 1.31, float(k) * 17.0));
            if (rnd > 1.0 - uDust * 0.012) {
                vec2 jit = hash32(id + vec2(uFrame, 3.0)).xy;
                vec2 cp = id + 0.2 + 0.6 * jit;
                float d = length(g - cp);
                float rad = 0.07 + 0.10 * hash21(id + 3.7);
                float m = smoothstep(rad, rad * 0.4, d);
                float dark = step(0.5, hash21(id + 1.3));
                col = mix(col, mix(vec3(0.95), vec3(0.02), dark), m * 0.85);
            }
        }
        float fr = floor(uFrame);
        float sx = hash11(fr * 0.77 + 1.0);
        if (hash11(fr * 1.91 + 2.0) < uDust * 0.25 && abs(uv.x - sx) < 0.0007) {
            col = mix(col, vec3(0.9), 0.35);
        }
    }

    // плёночное зерно (размер привязан к масштабу кадра, сила - к ISO)
    if (uGrain > 0.0) {
        float gs = max(uGrainPx, 1.0);
        vec2 gp = uv * uSize / gs;
        vec2 sd = vec2(uFrame * 13.17, uFrame * 7.31);
        float n1 = (vnoise(gp + sd) - 0.5) + 0.5 * (vnoise(gp * 2.3 + sd.yx + 11.0) - 0.5);
        float l = dot(col, vec3(0.299, 0.587, 0.114));
        float resp = 0.35 + 1.8 * l * (1.0 - l);
        vec3 g3 = vec3(n1);
        if (uGrainChroma > 0.01) {
            vec3 nc = vec3(vnoise(gp + sd + vec2(5.0, 1.0)) - 0.5,
                           vnoise(gp + sd + vec2(9.0, 7.0)) - 0.5,
                           vnoise(gp + sd + vec2(3.0, 13.0)) - 0.5) * 1.5;
            g3 = mix(g3, nc, uGrainChroma);
        }
        col += g3 * uGrain * resp * 4.0;
    }

    // шум цифрового сенсора: больше в тенях
    if (uNoise > 0.0) {
        vec2 np = floor(uv * uSize) + vec2(uFrame * 3.7, uFrame * 1.3);
        vec3 nz = hash32(np) - 0.5;
        float lum = dot(col, vec3(0.299, 0.587, 0.114));
        float sh = 1.0 - 0.6 * lum;
        float cn = vnoise(uv * uSize * 0.5 + vec2(uFrame * 2.0, 0.0)) - 0.5;
        col += (vec3(nz.x) + nz * 0.5) * uNoise * 1.4 * sh;
        col += vec3(cn, -cn, cn * 0.5) * uNoise * 1.2 * sh;
    }

    o = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
}
