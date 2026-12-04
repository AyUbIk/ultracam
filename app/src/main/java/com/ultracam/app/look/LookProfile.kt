package com.ultracam.app.look

data class V3(val r: Float, val g: Float, val b: Float) {
    companion object {
        val ZERO = V3(0f, 0f, 0f)
        val ONE = V3(1f, 1f, 1f)
    }
}

enum class Category(val title: String) {
    CCD("CCD"),
    DIGICAM("Цифромыльницы"),
    VIDEO("Видео"),
    OPTICS("Оптика"),
    FILM("Плёнка"),
    SUNSET("Закаты"),
    NIGHT("Ночь · Неон"),
    BW("Ч/Б"),
    SCENE("Сцены")
}

enum class OverlayStyle { NONE, VHS, CAMCORDER, DV, DIGICAM, HI8 }

/** Полное описание «камеры / плёнки». Все поля имеют значения по умолчанию. */
data class LookProfile(
    val id: String,
    val name: String,
    val category: Category,
    val info: String = "",
    // кадр и сенсор
    val aspect: Float = 0f,          // 0 = родной кадр камеры; иначе w/h (4/3, 2.39 ...)
    val lowRes: Int = 0,             // виртуальное разрешение по длинной стороне (0 = родное)
    val sharpen: Float = 0f,
    val jpegBlocks: Float = 0f,
    val posterize: Float = 0f,
    // цвет (строится в 3D-LUT)
    val mono: Float = 0f,
    val monoMix: V3 = V3(0.30f, 0.59f, 0.11f),
    val gamma: Float = 1f,
    val contrast: Float = 0f,
    val blackLift: Float = 0f,
    val whiteLevel: Float = 1f,
    val gain: V3 = V3.ONE,
    val shadowTint: V3 = V3.ZERO,
    val highTint: V3 = V3.ZERO,
    val saturation: Float = 1f,
    val hue: Float = 0f,
    val baseEv: Float = 0f,
    val lightKeep: Float = 0f,
    // оптика
    val vignette: Float = 0f,
    val distortion: Float = 0f,
    val chroma: Float = 0f,
    val edgeBlur: Float = 0f,
    val soft: Float = 0f,
    val thr: Float = 0.82f,
    val knee: Float = 0.12f,
    val glowBoost: Float = 1f,
    val bloom: Float = 0f,
    val bloomSize: Float = 0.5f,
    val bloomAspect: Float = 1f,
    val bloomTint: V3 = V3.ONE,
    val halation: Float = 0f,
    val halationTint: V3 = V3(1.0f, 0.32f, 0.10f),
    val streakH: Float = 0f,
    val streakHLen: Float = 0.5f,
    val streakHTint: V3 = V3(0.55f, 0.75f, 1.0f),
    val smearV: Float = 0f,
    val smearLen: Float = 1f,
    val smearTint: V3 = V3(1.0f, 0.96f, 0.92f),
    val stars: Float = 0f,
    val starRays: Int = 0,
    val starLen: Float = 0.4f,
    val starTint: V3 = V3.ONE,
    val starAngle: Float = 0f,
    val haze: Float = 0f,
    val hazeColor: V3 = V3(0.78f, 0.82f, 0.88f),
    val flash: Float = 0f,
    // аналог / шум
    val grain: Float = 0f,
    val grainSize: Float = 1.5f,
    val grainChroma: Float = 0.3f,
    val grainFps: Float = 0f,
    val noise: Float = 0f,
    val baseIso: Float = 400f,
    val lumaBlur: Float = 0f,
    val chromaBlur: Float = 0f,
    val chromaShift: Float = 0f,
    val scan: Float = 0f,
    val jitter: Float = 0f,
    val tracking: Float = 0f,
    val headSwitch: Float = 0f,
    val dropouts: Float = 0f,
    val staticNoise: Float = 0f,
    val flicker: Float = 0f,
    val weave: Float = 0f,
    val dust: Float = 0f,
    val smear: Float = 0f,           // программная «выдержка» по умолчанию 0..1
    val overlay: OverlayStyle = OverlayStyle.NONE
)

/** Дополнительные оптические модули, накладываются поверх профиля. */
enum class Mod(val title: String) {
    BLOOM("Bloom / Glow"),
    HALATION("Halation"),
    ANAMORPHIC("Анаморфные блики"),
    SMEAR("CCD smear"),
    STARS("Лучи / звёзды"),
    CHROMA("Хром. аберрация"),
    VIGNETTE("Виньетка"),
    GRAIN("Зерно"),
    NOISE("Шум сенсора"),
    SCAN("Scanlines"),
    VHS("VHS-помехи"),
    DUST("Плёночная пыль"),
    HAZE("Дымка / туман"),
    FLASH("Жёсткая вспышка"),
    LOFI("Lo-Fi (пиксели, JPEG)")
}

class ModuleState {
    val v = FloatArray(Mod.values().size)
    operator fun get(m: Mod): Float = v[m.ordinal]
    operator fun set(m: Mod, x: Float) { v[m.ordinal] = x }
    fun reset() { for (i in v.indices) v[i] = 0f }
}

/** Ручные настройки поверх профиля. */
class ManualState {
    var ev = 0f                 // -3..+3 EV
    var iso = 400f              // плёночная чувствительность (зерно) / аппаратный ISO в режиме M
    var manualExposure = false  // аппаратный режим M (ISO + выдержка сенсора)
    var hwShutterNs = 16_666_666L
    var shutterSmear = 0f       // программный смаз 0..1
    var autoFocus = true
    var focus = 0f              // 0..1, 0 = бесконечность, 1 = ближний фокус
    var wbK = 6500f             // 2500..10000, 6500 = «авто»
    var soft = 0f               // программный софт-фокус 0..1
    var softCx = 0.5f
    var softCy = 0.5f
    var softRadial = 0f
    var contrast = 0f           // -1..1
    var blacks = 0f             // -0.3..0.3 (минус = поднять, плюс = зажать)
    var amount = 1f             // сила профиля 0..1.5

    fun resetTo(p: LookProfile) {
        ev = 0f
        iso = p.baseIso
        manualExposure = false
        shutterSmear = p.smear
        autoFocus = true
        focus = 0f
        wbK = 6500f
        soft = 0f
        softRadial = 0f
        softCx = 0.5f
        softCy = 0.5f
        contrast = 0f
        blacks = 0f
        amount = 1f
    }
}

/** Пресет под условия съёмки: набор модулей + ручные правки. */
class Scene(
    val id: String,
    val name: String,
    val mods: Map<Mod, Float>,
    val ev: Float = 0f,
    val contrast: Float = 0f,
    val blacks: Float = 0f,
    val soft: Float = 0f,
    val wbK: Float = 6500f
)
