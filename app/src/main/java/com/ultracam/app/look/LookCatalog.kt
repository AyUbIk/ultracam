package com.ultracam.app.look

object LookCatalog {

    private fun v(r: Float, g: Float, b: Float) = V3(r, g, b)
    private const val A43 = 4f / 3f

    val profiles: List<LookProfile> = listOf(

        // ───────────── CCD ─────────────
        LookProfile(
            id = "ccd_smear_2003", name = "CCD Smear 2003", category = Category.CCD,
            info = "Cyber-shot-подобная CCD: вертикальный smear от ярких огней",
            aspect = A43, lowRes = 1400, sharpen = 0.5f, jpegBlocks = 0.2f,
            contrast = 0.15f, saturation = 1.15f, blackLift = 0.02f,
            gain = v(0.98f, 1.0f, 1.04f), highTint = v(0f, 0.01f, 0.02f),
            thr = 0.76f, smearV = 0.9f, smearLen = 1f, bloom = 0.25f, chroma = 0.35f,
            noise = 0.035f, grain = 0.012f, baseIso = 200f, lightKeep = 0.5f,
            overlay = OverlayStyle.DIGICAM
        ),
        LookProfile(
            id = "ccd_night_smear", name = "CCD Night Smear", category = Category.CCD,
            info = "Ночь: фонари и вывески тянут яркие вертикальные полосы",
            aspect = A43, lowRes = 1280, sharpen = 0.4f, jpegBlocks = 0.2f,
            contrast = 0.22f, saturation = 1.1f, blackLift = -0.03f, baseEv = -0.4f,
            gain = v(0.97f, 1.0f, 1.05f), shadowTint = v(-0.005f, 0.005f, 0.02f),
            thr = 0.70f, smearV = 1.3f, smearLen = 1f, smearTint = v(0.9f, 0.95f, 1.0f),
            bloom = 0.5f, bloomSize = 0.6f, chroma = 0.4f, stars = 0.2f, starRays = 4, starLen = 0.3f,
            noise = 0.06f, grain = 0.015f, baseIso = 800f, lightKeep = 0.85f,
            overlay = OverlayStyle.DIGICAM
        ),
        LookProfile(
            id = "ccd_handycam", name = "CCD Handycam", category = Category.CCD,
            info = "Камкордер на CCD: мягкий, с smear и тонкими строками",
            aspect = A43, lowRes = 720, lumaBlur = 0.5f, chromaBlur = 1.0f, scan = 0.12f,
            contrast = 0.12f, saturation = 1.12f, smearV = 0.7f, thr = 0.78f, bloom = 0.3f,
            chroma = 0.3f, noise = 0.035f, grain = 0.02f, vignette = 0.25f, baseIso = 400f,
            overlay = OverlayStyle.CAMCORDER, smear = 0.1f
        ),
        LookProfile(
            id = "ccd_flash", name = "CCD Flash Compact", category = Category.CCD,
            info = "Компакт с жёсткой вспышкой и smear на бликах",
            aspect = A43, lowRes = 1500, sharpen = 0.7f, jpegBlocks = 0.3f, flash = 0.6f,
            contrast = 0.2f, saturation = 1.2f, smearV = 0.5f, thr = 0.82f, bloom = 0.2f,
            chroma = 0.25f, noise = 0.03f, baseIso = 200f, overlay = OverlayStyle.DIGICAM
        ),

        // ───────────── Цифромыльницы ─────────────
        LookProfile(
            id = "digicam_2002", name = "Digicam 2002 · 3MP", category = Category.DIGICAM,
            info = "Ранняя цифромыльница: шум, пересвет, JPEG-блоки, резкость",
            aspect = A43, lowRes = 1024, jpegBlocks = 0.45f, sharpen = 0.9f,
            contrast = 0.2f, saturation = 1.25f, gain = v(1.02f, 1.0f, 0.96f),
            noise = 0.03f, chroma = 0.3f, vignette = 0.25f, baseIso = 100f,
            overlay = OverlayStyle.DIGICAM
        ),
        LookProfile(
            id = "digicam_2001", name = "Digicam 2001 · VGA", category = Category.DIGICAM,
            info = "Очень ранняя матрица: пиксельный, пастеризованный кадр",
            aspect = A43, lowRes = 640, jpegBlocks = 0.7f, posterize = 0.15f, sharpen = 1.2f,
            contrast = 0.25f, saturation = 1.3f, noise = 0.04f, chroma = 0.4f, baseIso = 100f,
            overlay = OverlayStyle.DIGICAM
        ),
        LookProfile(
            id = "compact_2006", name = "Compact 2006 · Auto Flash", category = Category.DIGICAM,
            info = "Автовспышка, резкий центр, тёмные края",
            aspect = A43, lowRes = 1600, jpegBlocks = 0.25f, sharpen = 0.6f, flash = 0.5f,
            contrast = 0.18f, saturation = 1.15f, noise = 0.025f, vignette = 0.2f,
            baseIso = 200f, overlay = OverlayStyle.DIGICAM
        ),
        LookProfile(
            id = "camphone_2007", name = "Camphone 2007", category = Category.DIGICAM,
            info = "Камерофон: низкое разрешение, грязный JPEG, бледные цвета",
            aspect = A43, lowRes = 480, jpegBlocks = 0.9f, posterize = 0.3f, sharpen = 1.0f,
            saturation = 0.85f, contrast = 0.1f, gain = v(1.0f, 1.02f, 0.95f), noise = 0.05f,
            baseIso = 200f
        ),

        // ───────────── Видео ─────────────
        LookProfile(
            id = "vhs_camcorder", name = "VHS Camcorder", category = Category.VIDEO,
            info = "VHS: трекинг, помехи, цветовой сдвиг, дата/PLAY",
            aspect = A43, lowRes = 560, lumaBlur = 1.0f, chromaBlur = 2.5f, chromaShift = 3f,
            scan = 0.25f, jitter = 0.5f, tracking = 0.45f, headSwitch = 0.6f, dropouts = 0.35f,
            staticNoise = 0.03f, saturation = 1.1f, contrast = 0.1f, blackLift = 0.04f,
            gain = v(1.03f, 1.0f, 0.94f), bloom = 0.2f, chroma = 0.4f, vignette = 0.3f,
            grain = 0.02f, noise = 0.03f, baseIso = 800f, smear = 0.15f, overlay = OverlayStyle.VHS
        ),
        LookProfile(
            id = "vhs_worn", name = "VHS-C Worn Tape", category = Category.VIDEO,
            info = "Затёртая кассета: сильные дефекты, выцветание",
            aspect = A43, lowRes = 460, lumaBlur = 1.6f, chromaBlur = 3.5f, chromaShift = 5f,
            scan = 0.3f, jitter = 0.9f, tracking = 0.85f, headSwitch = 1.0f, dropouts = 0.8f,
            staticNoise = 0.06f, saturation = 0.85f, contrast = 0.05f, blackLift = 0.07f,
            gain = v(1.04f, 1.0f, 0.9f), bloom = 0.25f, chroma = 0.5f, vignette = 0.4f,
            grain = 0.03f, noise = 0.05f, baseIso = 1600f, smear = 0.25f, overlay = OverlayStyle.VHS
        ),
        LookProfile(
            id = "hi8", name = "Hi8 Handycam", category = Category.VIDEO,
            info = "Hi8: мягкая картинка, лёгкий трекинг, STBY/REC",
            aspect = A43, lowRes = 640, lumaBlur = 0.6f, chromaBlur = 1.4f, chromaShift = 1.5f,
            scan = 0.15f, tracking = 0.12f, headSwitch = 0.25f, staticNoise = 0.015f,
            saturation = 1.15f, contrast = 0.1f, gain = v(1.02f, 1.0f, 0.96f), bloom = 0.2f,
            chroma = 0.3f, vignette = 0.25f, noise = 0.03f, grain = 0.015f, baseIso = 400f,
            smear = 0.1f, overlay = OverlayStyle.HI8
        ),
        LookProfile(
            id = "minidv", name = "MiniDV 2004", category = Category.VIDEO,
            info = "MiniDV: чище, чуть резче, таймкод REC",
            aspect = A43, lowRes = 900, sharpen = 0.5f, jpegBlocks = 0.15f, lumaBlur = 0.3f,
            chromaBlur = 0.6f, contrast = 0.12f, saturation = 1.08f, noise = 0.02f,
            chroma = 0.2f, vignette = 0.15f, baseIso = 400f, overlay = OverlayStyle.DV
        ),
        LookProfile(
            id = "film8mm", name = "8mm Film", category = Category.VIDEO,
            info = "Узкая плёнка: зерно, мерцание, дрожание кадра, пыль",
            aspect = A43, lowRes = 900, grain = 0.07f, grainSize = 2.2f, grainFps = 18f,
            flicker = 0.6f, weave = 0.7f, dust = 0.8f, bloom = 0.3f, halation = 0.5f, soft = 0.1f,
            saturation = 0.9f, contrast = 0.15f, blackLift = 0.05f, gain = v(1.05f, 1.0f, 0.9f),
            vignette = 0.45f, baseIso = 200f, smear = 0.1f
        ),

        // ───────────── Оптика ─────────────
        LookProfile(
            id = "ana_blue", name = "Anamorphic Blue", category = Category.OPTICS,
            info = "Синие горизонтальные блики, овальный боке, 2.39:1",
            aspect = 2.39f, streakH = 1.0f, streakHLen = 0.8f, streakHTint = v(0.45f, 0.70f, 1.0f),
            bloom = 0.45f, bloomAspect = 2.2f, halation = 0.2f, vignette = 0.35f, distortion = 0.12f,
            chroma = 0.3f, contrast = 0.2f, saturation = 1.05f, gain = v(0.97f, 1.0f, 1.03f),
            thr = 0.75f, grain = 0.025f, baseIso = 800f, lightKeep = 0.5f
        ),
        LookProfile(
            id = "ana_amber", name = "Anamorphic Amber", category = Category.OPTICS,
            info = "Тёплые янтарные полосы и мягкая плёночная тень",
            aspect = 2.39f, streakH = 0.9f, streakHLen = 0.75f, streakHTint = v(1.0f, 0.68f, 0.32f),
            bloom = 0.5f, bloomAspect = 2.0f, halation = 0.35f, vignette = 0.35f, distortion = 0.1f,
            chroma = 0.25f, contrast = 0.18f, saturation = 1.05f, gain = v(1.04f, 1.0f, 0.95f),
            thr = 0.75f, grain = 0.03f, baseIso = 800f, lightKeep = 0.5f
        ),
        LookProfile(
            id = "ana_vintage", name = "Anamorphic Vintage Soft", category = Category.OPTICS,
            info = "Старое стекло: мягкие края, мыльное свечение, бочка",
            aspect = 2.0f, streakH = 0.6f, streakHLen = 0.6f, soft = 0.2f, edgeBlur = 0.5f,
            bloom = 0.6f, bloomSize = 0.7f, bloomAspect = 1.8f, distortion = 0.2f, vignette = 0.4f,
            blackLift = 0.03f, saturation = 0.95f, chroma = 0.4f, thr = 0.72f, grain = 0.03f,
            baseIso = 500f
        ),
        LookProfile(
            id = "ana_cyan", name = "Anamorphic Cyan Night", category = Category.OPTICS,
            info = "Бирюзово-оранжевый ночной грейд, длинные циановые полосы",
            aspect = 2.39f, streakH = 1.1f, streakHLen = 0.9f, streakHTint = v(0.30f, 0.85f, 1.0f),
            bloom = 0.5f, bloomAspect = 2.4f, contrast = 0.25f, saturation = 1.1f, blackLift = -0.02f,
            shadowTint = v(-0.02f, 0.015f, 0.035f), highTint = v(0.04f, 0.015f, -0.03f),
            vignette = 0.3f, thr = 0.72f, grain = 0.03f, baseIso = 1000f, lightKeep = 0.7f, baseEv = -0.3f
        ),
        LookProfile(
            id = "astig_rays", name = "Astigmatism · Лучи", category = Category.OPTICS,
            info = "Астигматизм: лучи и звёзды вокруг фонарей и гирлянд",
            stars = 0.9f, starRays = 6, starLen = 0.45f, bloom = 0.7f, bloomSize = 0.7f, soft = 0.15f,
            halation = 0.3f, edgeBlur = 0.4f, thr = 0.70f, contrast = 0.15f, vignette = 0.25f,
            grain = 0.03f, baseIso = 800f, lightKeep = 0.6f
        ),
        LookProfile(
            id = "soap_glow", name = "Soap Glow · Мыло", category = Category.OPTICS,
            info = "Мыльное рассеивание от фонарей и фар в темноте",
            soft = 0.35f, bloom = 1.0f, bloomSize = 0.9f, thr = 0.60f, haze = 0.15f, contrast = -0.05f,
            saturation = 1.05f, grain = 0.02f, baseIso = 400f, lightKeep = 0.5f
        ),
        LookProfile(
            id = "star8", name = "Star Filter ×8", category = Category.OPTICS,
            info = "Звёздный фильтр: восемь лучей из каждого блика",
            stars = 1.0f, starRays = 8, starLen = 0.6f, bloom = 0.3f, thr = 0.72f, contrast = 0.1f,
            vignette = 0.15f, grain = 0.015f, baseIso = 400f
        ),

        // ───────────── Плёнка ─────────────
        LookProfile(
            id = "neg400_warm", name = "Neg 400 · Тёплый", category = Category.FILM,
            info = "Цветной негатив: тёплая кожа, мягкие света",
            contrast = 0.15f, blackLift = 0.025f, whiteLevel = 0.97f, saturation = 1.05f,
            gain = v(1.04f, 1.0f, 0.95f), shadowTint = v(0.01f, 0.005f, 0f), highTint = v(0.02f, 0.01f, -0.01f),
            grain = 0.03f, grainSize = 1.6f, baseIso = 400f, bloom = 0.1f, halation = 0.1f, vignette = 0.15f
        ),
        LookProfile(
            id = "neg800_night", name = "Neg 800 · Ночной", category = Category.FILM,
            info = "Бирюзовые тени, тёплые огни, halation",
            contrast = 0.2f, blackLift = -0.02f, saturation = 1.1f, gain = v(0.96f, 1.0f, 1.06f),
            shadowTint = v(-0.01f, 0.015f, 0.03f), highTint = v(0.03f, 0.01f, -0.02f),
            thr = 0.74f, halation = 0.5f, bloom = 0.35f, grain = 0.05f, grainSize = 1.8f, baseIso = 800f,
            lightKeep = 0.6f, baseEv = -0.2f, vignette = 0.2f
        ),
        LookProfile(
            id = "neg160_pastel", name = "Neg 160 · Пастель", category = Category.FILM,
            info = "Светлый пастельный негатив",
            contrast = -0.05f, blackLift = 0.04f, whiteLevel = 0.98f, saturation = 0.9f,
            gain = v(1.0f, 1.02f, 1.0f), shadowTint = v(0.015f, 0.01f, 0.02f),
            grain = 0.02f, grainSize = 1.3f, baseIso = 160f, bloom = 0.1f
        ),
        LookProfile(
            id = "slide100", name = "Slide 100 · Насыщенный", category = Category.FILM,
            info = "Слайд-плёнка: плотные цвета и глубокие тени",
            contrast = 0.35f, saturation = 1.4f, gamma = 1.1f, blackLift = -0.02f,
            grain = 0.012f, grainSize = 1.2f, baseIso = 100f, vignette = 0.2f
        ),
        LookProfile(
            id = "cross", name = "Slide · Кросс-процесс", category = Category.FILM,
            info = "Кросс-процесс: зелёно-жёлтые света, синие тени",
            contrast = 0.45f, saturation = 1.35f, gain = v(1.05f, 1.0f, 0.92f), hue = -8f,
            shadowTint = v(-0.03f, 0.02f, 0.08f), highTint = v(0.08f, 0.06f, -0.08f),
            grain = 0.03f, baseIso = 200f, vignette = 0.2f
        ),
        LookProfile(
            id = "cine500t", name = "Cine 500T · Ночь", category = Category.FILM,
            info = "Кино-плёнка ночью: красно-оранжевый halation вокруг огней",
            aspect = 1.85f, thr = 0.72f, halation = 1.0f, bloom = 0.5f, contrast = 0.22f,
            blackLift = 0.01f, shadowTint = v(-0.005f, 0.01f, 0.025f), highTint = v(0.03f, 0f, -0.015f),
            grain = 0.06f, grainSize = 1.8f, grainFps = 24f, lightKeep = 0.7f, baseEv = -0.3f,
            baseIso = 500f, vignette = 0.25f
        ),
        LookProfile(
            id = "cine250d", name = "Cine 250D · День", category = Category.FILM,
            info = "Кино-плёнка днём: чистые цвета, мягкое свечение",
            aspect = 1.85f, contrast = 0.2f, saturation = 1.05f, highTint = v(0.02f, 0.01f, -0.01f),
            grain = 0.035f, grainSize = 1.5f, grainFps = 24f, bloom = 0.15f, halation = 0.3f,
            baseIso = 250f, vignette = 0.15f
        ),
        LookProfile(
            id = "bleach", name = "Bleach Bypass", category = Category.FILM,
            info = "Обесцвеченный контрастный кино-лук",
            saturation = 0.55f, contrast = 0.5f, blackLift = -0.04f, gamma = 1.05f,
            grain = 0.045f, baseIso = 400f, vignette = 0.2f, bloom = 0.1f
        ),
        LookProfile(
            id = "expired", name = "Neg Expired · Выцветший", category = Category.FILM,
            info = "Просроченная плёнка: подъём чёрного, магента в тенях, пыль",
            blackLift = 0.07f, contrast = -0.1f, saturation = 0.8f, gain = v(1.05f, 0.98f, 0.9f),
            shadowTint = v(0.03f, 0f, 0.04f), grain = 0.06f, grainSize = 2.0f, dust = 0.4f,
            vignette = 0.35f, halation = 0.25f, baseIso = 400f
        ),

        // ───────────── Ч/Б ─────────────
        LookProfile(
            id = "bw400", name = "ЧБ 400 · Зерно", category = Category.BW,
            info = "Классическая ч/б плёнка со зерном",
            mono = 1f, contrast = 0.3f, blackLift = -0.01f, grain = 0.07f, grainSize = 1.8f,
            grainChroma = 0f, baseIso = 400f, vignette = 0.15f
        ),
        LookProfile(
            id = "bw3200", name = "ЧБ 3200 · Глубокие тени", category = Category.BW,
            info = "Высокая чувствительность: крупное зерно, провал в тенях",
            mono = 1f, contrast = 0.55f, blackLift = -0.08f, grain = 0.12f, grainSize = 2.4f,
            grainChroma = 0f, baseIso = 3200f, bloom = 0.2f, halation = 0.3f,
            halationTint = v(1f, 1f, 1f), thr = 0.74f, vignette = 0.3f, lightKeep = 0.4f
        ),
        LookProfile(
            id = "bw_red", name = "ЧБ · Красный фильтр", category = Category.BW,
            info = "Тёмное небо, светлая кожа, драматичный контраст",
            mono = 1f, monoMix = v(0.72f, 0.25f, 0.03f), contrast = 0.4f, blackLift = -0.03f,
            grain = 0.05f, grainChroma = 0f, baseIso = 200f, vignette = 0.25f
        ),
        LookProfile(
            id = "bw_soft", name = "ЧБ 100 · Мягкий", category = Category.BW,
            info = "Низкий контраст, тонкое зерно",
            mono = 1f, contrast = 0.05f, blackLift = 0.03f, whiteLevel = 0.98f, grain = 0.02f,
            grainSize = 1.2f, grainChroma = 0f, baseIso = 100f, bloom = 0.15f
        ),
        LookProfile(
            id = "bw_cctv", name = "ЧБ · Камера наблюдения", category = Category.BW,
            info = "CCTV: низкое разрешение, строки, дрожание",
            aspect = A43, mono = 1f, lowRes = 480, lumaBlur = 0.8f, scan = 0.3f, jitter = 0.3f,
            staticNoise = 0.03f, noise = 0.05f, contrast = 0.2f, baseIso = 800f,
            overlay = OverlayStyle.CAMCORDER
        ),

        // ───────────── Закаты (по референсам) ─────────────
        LookProfile(
            id = "sun_violet_gold", name = "Violet Gold Sunset", category = Category.SUNSET,
            info = "Фиолетовые облака и золотое солнце: плотный, насыщенный закат",
            contrast = 0.28f, saturation = 1.45f, blackLift = -0.02f, baseEv = -0.2f,
            gain = v(1.04f, 0.98f, 1.03f), shadowTint = v(0.03f, -0.01f, 0.05f), highTint = v(0.05f, 0.02f, -0.04f),
            thr = 0.78f, bloom = 0.35f, bloomSize = 0.7f, halation = 0.25f, halationTint = v(1.0f, 0.5f, 0.25f),
            lightKeep = 0.6f, vignette = 0.15f, grain = 0.015f, baseIso = 100f
        ),
        LookProfile(
            id = "sun_golden_city", name = "Golden Hour City", category = Category.SUNSET,
            info = "Город в золотой час: янтарное небо, тёплые стёкла, мягкие облака",
            contrast = 0.22f, saturation = 1.12f, blackLift = 0.01f,
            gain = v(1.06f, 1.0f, 0.92f), shadowTint = v(0.015f, 0f, 0f), highTint = v(0.05f, 0.025f, -0.04f),
            thr = 0.80f, bloom = 0.3f, halation = 0.3f, halationTint = v(1.0f, 0.45f, 0.15f),
            lightKeep = 0.55f, vignette = 0.2f, grain = 0.02f, baseIso = 200f
        ),
        LookProfile(
            id = "sun_crimson_sea", name = "Crimson Sea", category = Category.SUNSET,
            info = "Багровый закат над морем: красно-малиновое небо, тёмная вода",
            contrast = 0.35f, saturation = 1.55f, blackLift = -0.02f, baseEv = -0.35f,
            gain = v(1.10f, 0.93f, 0.97f), shadowTint = v(0.035f, -0.015f, 0.02f), highTint = v(0.06f, 0f, -0.02f),
            thr = 0.74f, bloom = 0.4f, halation = 0.5f, halationTint = v(1.0f, 0.15f, 0.10f),
            soft = 0.05f, lightKeep = 0.65f, vignette = 0.25f, grain = 0.02f, baseIso = 100f
        ),
        LookProfile(
            id = "sun_afterglow", name = "Afterglow Dusk", category = Category.SUNSET,
            info = "После заката: глубокое синее небо и оранжевая полоса у горизонта",
            contrast = 0.33f, saturation = 1.3f, blackLift = -0.03f, baseEv = -0.3f,
            gain = v(0.98f, 1.0f, 1.05f), shadowTint = v(-0.015f, 0f, 0.035f), highTint = v(0.06f, 0.02f, -0.05f),
            thr = 0.76f, bloom = 0.3f, halation = 0.3f, halationTint = v(1.0f, 0.4f, 0.10f),
            lightKeep = 0.65f, vignette = 0.28f, grain = 0.02f, baseIso = 200f
        ),
        LookProfile(
            id = "sun_twilight_surf", name = "Twilight Surf", category = Category.SUNSET,
            info = "Сумерки: сине-фиолетовое небо, розовая дымка, широкий угол с бочкой",
            contrast = 0.15f, saturation = 1.2f, blackLift = 0.02f, distortion = 0.16f,
            gain = v(1.0f, 0.98f, 1.05f), shadowTint = v(0.02f, 0f, 0.04f), highTint = v(0.05f, 0.01f, -0.03f),
            thr = 0.80f, bloom = 0.3f, soft = 0.05f, lightKeep = 0.5f, vignette = 0.2f,
            grain = 0.015f, baseIso = 100f
        ),
        LookProfile(
            id = "sun_meadow_flare", name = "Meadow Flare", category = Category.SUNSET,
            info = "Контровое солнце: молочная дымка, вертикальная полоса блика, мягкое стекло",
            lowRes = 1280, contrast = -0.05f, saturation = 0.95f, blackLift = 0.04f,
            gain = v(1.0f, 1.02f, 0.95f), thr = 0.60f, bloom = 0.8f, bloomSize = 0.9f,
            smearV = 0.8f, smearLen = 1f, smearTint = v(1.0f, 0.82f, 0.60f),
            haze = 0.30f, hazeColor = v(0.95f, 0.95f, 0.85f), soft = 0.25f, edgeBlur = 0.3f,
            chroma = 0.3f, vignette = 0.3f, grain = 0.03f, baseIso = 200f, lightKeep = 0.5f
        ),

        // ───────────── Ночь · Неон (по референсам) ─────────────
        LookProfile(
            id = "neon_rain_violet", name = "Neon Rain Violet", category = Category.NIGHT,
            info = "Мокрая неоновая улица: пурпур и маджента, сильное свечение вывесок",
            contrast = 0.30f, saturation = 1.5f, blackLift = -0.02f, baseEv = -0.3f,
            gain = v(1.05f, 0.85f, 1.15f), shadowTint = v(0.04f, -0.02f, 0.07f), highTint = v(0.04f, -0.02f, 0.04f),
            thr = 0.60f, bloom = 0.9f, bloomSize = 0.7f, bloomTint = v(1.0f, 0.7f, 1.0f),
            halation = 0.5f, halationTint = v(1.0f, 0.2f, 0.6f),
            streakH = 0.25f, streakHLen = 0.5f, streakHTint = v(0.9f, 0.4f, 1.0f),
            haze = 0.08f, hazeColor = v(0.6f, 0.2f, 0.8f), soft = 0.1f, chroma = 0.4f,
            lightKeep = 0.8f, vignette = 0.2f, grain = 0.035f, baseIso = 800f
        ),
        LookProfile(
            id = "night_2077", name = "Night City 2077", category = Category.NIGHT,
            info = "Киберпанк-город: бирюзовые тени, розово-оранжевый неон, дымка",
            contrast = 0.30f, saturation = 1.25f, blackLift = -0.02f, baseEv = -0.3f,
            gain = v(0.97f, 1.0f, 1.03f), shadowTint = v(-0.02f, 0.025f, 0.03f), highTint = v(0.05f, 0f, 0.02f),
            thr = 0.66f, bloom = 0.6f, bloomTint = v(1.0f, 0.8f, 0.95f),
            halation = 0.45f, halationTint = v(1.0f, 0.35f, 0.5f),
            streakH = 0.3f, streakHLen = 0.6f, streakHTint = v(1.0f, 0.5f, 0.8f),
            haze = 0.12f, hazeColor = v(0.35f, 0.65f, 0.65f), chroma = 0.35f,
            lightKeep = 0.8f, vignette = 0.25f, grain = 0.03f, baseIso = 800f
        ),
        LookProfile(
            id = "night_dusk_teal", name = "Dusk City Teal", category = Category.NIGHT,
            info = "Сумеречный город: холодное облачное небо, тёплые окна, красная полоса заката",
            contrast = 0.20f, saturation = 1.15f, blackLift = -0.01f, baseEv = -0.2f,
            gain = v(0.97f, 1.0f, 1.04f), shadowTint = v(-0.01f, 0.01f, 0.03f), highTint = v(0.04f, 0.015f, -0.03f),
            thr = 0.74f, bloom = 0.35f, halation = 0.35f, halationTint = v(1.0f, 0.5f, 0.15f),
            lightKeep = 0.6f, vignette = 0.2f, grain = 0.03f, baseIso = 400f
        ),
        LookProfile(
            id = "night_coast_haze", name = "Night Coast Haze", category = Category.NIGHT,
            info = "Ночной берег: тёмная вода, жёлтая дымка над огнями, длинные отражения",
            contrast = 0.25f, saturation = 1.1f, blackLift = -0.03f, baseEv = -0.4f,
            gain = v(1.02f, 1.0f, 0.96f), shadowTint = v(-0.01f, 0f, 0.025f), highTint = v(0.05f, 0.03f, -0.04f),
            thr = 0.70f, bloom = 0.55f, bloomSize = 0.8f, halation = 0.35f, halationTint = v(1.0f, 0.7f, 0.25f),
            haze = 0.15f, hazeColor = v(0.70f, 0.62f, 0.30f), soft = 0.1f,
            lightKeep = 0.8f, vignette = 0.25f, grain = 0.035f, baseIso = 800f
        ),
        LookProfile(
            id = "night_xmas_bokeh", name = "Xmas Lights Bokeh", category = Category.NIGHT,
            info = "Праздничные гирлянды: синие тени, оранжевые огни, густое свечение и зерно",
            contrast = 0.25f, saturation = 1.2f, blackLift = 0.01f, baseEv = -0.4f,
            gain = v(1.0f, 1.0f, 1.04f), shadowTint = v(-0.02f, 0f, 0.045f), highTint = v(0.06f, 0.02f, -0.05f),
            thr = 0.62f, bloom = 0.95f, bloomSize = 0.85f, halation = 0.7f, halationTint = v(1.0f, 0.45f, 0.15f),
            stars = 0.25f, starRays = 6, starLen = 0.3f, soft = 0.2f, edgeBlur = 0.3f, haze = 0.06f,
            lightKeep = 0.75f, grain = 0.06f, grainSize = 1.8f, grainFps = 24f, dust = 0.15f,
            vignette = 0.3f, baseIso = 1000f
        ),
        LookProfile(
            id = "night_cine_streak", name = "Cinema Streak Night", category = Category.NIGHT,
            info = "Ночное кино: длинный холодный горизонтальный блик через неоновые вывески",
            contrast = 0.28f, saturation = 1.1f, baseEv = -0.3f, distortion = 0.1f,
            shadowTint = v(-0.01f, 0f, 0.03f), highTint = v(0.04f, 0.01f, -0.03f),
            thr = 0.66f, bloom = 0.7f, halation = 0.5f,
            streakH = 1.0f, streakHLen = 0.9f, streakHTint = v(0.65f, 0.80f, 1.0f), soft = 0.15f,
            lightKeep = 0.8f, grain = 0.05f, grainFps = 24f, vignette = 0.35f, baseIso = 800f
        )
    )

    val scenes: List<Scene> = listOf(
        Scene(
            "night", "Ночной город / неон",
            mapOf(Mod.BLOOM to 0.65f, Mod.HALATION to 0.55f, Mod.STARS to 0.35f, Mod.CHROMA to 0.25f, Mod.GRAIN to 0.3f),
            ev = -0.7f, contrast = 0.15f, blacks = 0.06f
        ),
        Scene(
            "rain", "Дождь / туман",
            mapOf(Mod.HAZE to 0.55f, Mod.BLOOM to 0.5f, Mod.HALATION to 0.2f, Mod.VIGNETTE to 0.2f, Mod.GRAIN to 0.2f),
            ev = 0.3f, contrast = -0.12f, soft = 0.25f
        ),
        Scene(
            "flash", "Жёсткая вспышка / портрет",
            mapOf(Mod.FLASH to 0.85f, Mod.VIGNETTE to 0.2f, Mod.GRAIN to 0.25f, Mod.NOISE to 0.2f, Mod.CHROMA to 0.15f),
            ev = -0.2f, contrast = 0.2f
        ),
        Scene(
            "day", "День / контровый свет",
            mapOf(Mod.BLOOM to 0.55f, Mod.HALATION to 0.35f, Mod.HAZE to 0.2f, Mod.CHROMA to 0.2f),
            ev = -0.2f, contrast = 0.05f, wbK = 7200f
        ),
        Scene(
            "lofi", "Андеграунд / лоуфай",
            mapOf(Mod.LOFI to 0.7f, Mod.NOISE to 0.5f, Mod.GRAIN to 0.45f, Mod.VHS to 0.35f, Mod.SCAN to 0.3f,
                Mod.DUST to 0.3f, Mod.VIGNETTE to 0.4f),
            ev = -0.3f, contrast = 0.3f, blacks = 0.05f
        )
    )

    fun byCategory(c: Category): List<LookProfile> = profiles.filter { it.category == c }
    fun byId(id: String): LookProfile = profiles.firstOrNull { it.id == id } ?: profiles[0]
}
