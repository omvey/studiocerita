package com.example.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.ScenePlan
import com.example.model.StudioConstants
import com.example.model.ThemeDef
import com.example.model.hexToColorInt
import com.example.model.speechWeights
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

class MotionRenderer(
    private val context: Context,
    private val dataDir: File,
    private val theme: ThemeDef,
    val width: Int,
    val height: Int,
    val fps: Int,
    private val brand: String,
    private val layout: String,
    private val nScenes: Int,
    private val title: String = "",
    private val genre: String = "",
    private val outro: Pair<String, String> = "TAMAT" to ""
) {
    private val k = width / 720f
    private val accentColor = hexToColorInt(theme.accent)
    private val c1Color = hexToColorInt(theme.bg1)
    private val c2Color = hexToColorInt(theme.bg2)

    private val titleTypeface: Typeface = loadTypeface("title")
    private val bodyTypeface: Typeface = loadTypeface("body")

    private val cw = (width * 0.88f).toInt()
    private val ch = min((cw * 1.2f).toInt(), (height * 0.52f).toInt())
    private val cx = (width - cw) / 2
    private val cy = (height * 0.2f).toInt()
    private val cardRadius = 34f * k
    private val borderWidth = 5f * k

    private val capFontSize = 50f * k
    private val chipFontSize = 23f * k
    private val capH1 = (capFontSize * 1.28f).toInt() + 2 * (22f * k).toInt()

    private val cardClipPath = Path().apply {
        addRoundRect(RectF(0f, 0f, cw.toFloat(), ch.toFloat()), cardRadius, cardRadius, Path.Direction.CW)
    }

    private val borderBitmap: Bitmap
    private val shadowBitmap: Bitmap
    private val shadeBitmap: Bitmap
    private val introBgBitmap: Bitmap
    private val bandBitmap: Bitmap
    private val fogBitmap: Bitmap
    private val rayBitmaps: List<Bitmap>
    private val grainBitmaps: List<Bitmap>
    private val glowCache = HashMap<String, Bitmap>()
    private val brandSprite: Bitmap?

    private val confColors = intArrayOf(
        Color.rgb(255, 99, 132),
        Color.rgb(255, 205, 86),
        Color.rgb(54, 162, 235),
        Color.rgb(75, 192, 192),
        Color.rgb(153, 102, 255),
        Color.rgb(255, 159, 64)
    )
    private val leafColors = intArrayOf(
        Color.rgb(222, 122, 42),
        Color.rgb(184, 92, 32),
        Color.rgb(126, 156, 52),
        Color.rgb(240, 180, 60)
    )
    private val heartPts: List<Pair<Float, Float>> = (0 until 28).map { i ->
        val a = i * 2.0 * PI / 28.0
        val x = (16.0 * sin(a).pow(3.0) / 17.0).toFloat()
        val y = (-(13.0 * cos(a) - 5.0 * cos(2.0 * a) - 2.0 * cos(3.0 * a) - cos(4.0 * a)) / 17.0).toFloat()
        x to y
    }

    private val fxCounts = mapOf(
        "rain" to 70, "snow" to 46, "fireflies" to 22, "sparkles" to 24, "embers" to 34,
        "confetti" to 42, "hearts" to 14, "bubbles" to 18, "leaves" to 16,
        "speedlines" to 28, "dust" to 28, "stars" to 26
    )

    init {
        val bw = borderWidth.toInt().coerceAtLeast(2)
        borderBitmap = Bitmap.createBitmap(cw + 2 * bw, ch + 2 * bw, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            c.drawRoundRect(
                RectF(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat()),
                cardRadius + bw, cardRadius + bw, p
            )
        }

        shadowBitmap = Bitmap.createBitmap(cw + 120, ch + 120, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(150, 0, 0, 0)
                maskFilter = BlurMaskFilter(22f * k, BlurMaskFilter.Blur.NORMAL)
            }
            c.drawRoundRect(
                RectF(60f, 70f, 60f + cw, 70f + ch),
                cardRadius, cardRadius, p
            )
        }

        shadeBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            val topH = height * 0.30f
            val botStart = height * 0.50f
            val topPaint = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, topH,
                    Color.argb(175, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            }
            val botPaint = Paint().apply {
                shader = LinearGradient(
                    0f, botStart, 0f, height.toFloat(),
                    Color.TRANSPARENT, Color.argb(190, 0, 0, 0), Shader.TileMode.CLAMP
                )
            }
            c.drawRect(0f, 0f, width.toFloat(), topH, topPaint)
            c.drawRect(0f, botStart, width.toFloat(), height.toFloat(), botPaint)
        }

        introBgBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            val p = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    c1Color, c2Color, Shader.TileMode.CLAMP
                )
            }
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        }

        bandBitmap = Bitmap.createBitmap(cw * 3, ch, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            val bandW = cw * 0.22f
            val x0 = cw * 1.5f - bandW / 2f
            val skew = ch * 0.3f
            val path = Path().apply {
                moveTo(x0, 0f)
                lineTo(x0 + bandW, 0f)
                lineTo(x0 + bandW - skew, ch.toFloat())
                lineTo(x0 - skew, ch.toFloat())
                close()
            }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(110, 255, 255, 255)
                maskFilter = BlurMaskFilter(14f * k, BlurMaskFilter.Blur.NORMAL)
            }
            c.drawPath(path, p)
        }

        fogBitmap = Bitmap.createBitmap(width * 2, height, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            val rnd = Random(5)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                maskFilter = BlurMaskFilter(45f * k, BlurMaskFilter.Blur.NORMAL)
            }
            repeat(16) {
                val rcx = rnd.nextInt(0, width * 2).toFloat()
                val rcy = rnd.nextInt((height * 0.45f).toInt(), height).toFloat()
                val rx = rnd.nextInt((width * 0.25f).toInt(), (width * 0.6f).toInt()).toFloat()
                val ry = rnd.nextInt((height * 0.05f).toInt(), (height * 0.13f).toInt()).toFloat()
                p.color = Color.argb(rnd.nextInt(40, 81), 225, 232, 245)
                c.drawOval(RectF(rcx - rx, rcy - ry, rcx + rx, rcy + ry), p)
            }
        }

        val rayW = (width * 1.5f).toInt()
        val baseRay = Bitmap.createBitmap(rayW, height, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                maskFilter = BlurMaskFilter(26f * k, BlurMaskFilter.Blur.NORMAL)
            }
            for (i in 0 until 6) {
                val xs = rayW * (0.05f + i * 0.17f)
                val path = Path().apply {
                    moveTo(xs, 0f)
                    lineTo(xs + width * 0.08f, 0f)
                    lineTo(xs + width * 0.55f, height.toFloat())
                    lineTo(xs + width * 0.30f, height.toFloat())
                    close()
                }
                p.color = Color.argb(70 + (i % 3) * 18, 255, 240, 200)
                c.drawPath(path, p)
            }
        }
        rayBitmaps = (1..6).map { q ->
            Bitmap.createBitmap(rayW, height, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b)
                val p = Paint().apply { alpha = (255f * q / 6f).toInt() }
                c.drawBitmap(baseRay, 0f, 0f, p)
            }
        }
        baseRay.recycle()

        grainBitmaps = (0 until 4).map { seedIdx ->
            val gw = (width / 2).coerceAtLeast(1)
            val gh = (height / 2).coerceAtLeast(1)
            val small = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(gw * gh)
            val rnd = Random(100 + seedIdx)
            for (i in pixels.indices) {
                val a = rnd.nextInt(0, 28)
                pixels[i] = Color.argb(a, 210, 210, 210)
            }
            small.setPixels(pixels, 0, gw, 0, 0, gw, gh)
            Bitmap.createScaledBitmap(small, width, height, false).also { small.recycle() }
        }

        brandSprite = if (brand.isNotBlank()) {
            textSprite(brand, bodyTypeface, chipFontSize, Color.argb(215, 255, 255, 255), stroke = 2f * k, tight = true)
        } else null
    }

    private fun loadTypeface(role: String): Typeface {
        val candidates = mutableListOf<File>()
        if (role == "title") {
            candidates.add(File(dataDir, "font_title.ttf"))
            candidates.add(File(dataDir, "font_title.otf"))
        }
        candidates.add(File(dataDir, "font.ttf"))
        candidates.add(File(dataDir, "font.otf"))
        for (f in candidates) {
            if (f.exists()) {
                try {
                    return Typeface.createFromFile(f)
                } catch (_: Exception) {
                }
            }
        }
        val resId = if (role == "title") R.font.outfit else R.font.plus_jakarta_sans
        val bundled = try {
            ResourcesCompat.getFont(context, resId)
        } catch (_: Exception) {
            null
        }
        return if (bundled != null) Typeface.create(bundled, Typeface.BOLD) else Typeface.DEFAULT_BOLD
    }

    data class WordSprite(val bmp: Bitmap, val x: Float, val y: Float, val idx: Int)
    data class CaptionChunk(
        val words: List<String>,
        val wordTimes: List<Pair<Double, Double>>,
        val t0: Double,
        val t1: Double
    )

    data class FxParticle(
        val x: Float,
        val y: Float,
        val sp: Float,
        val sz: Float,
        val ph: Float,
        val a: Int,
        val c: Int
    )

    data class PreparedScene(
        val si: Int,
        val d: Double,
        val clipLen: Double,
        val cam: String,
        val lead: Double,
        val tail: Double,
        val trIn: Double,
        val trOut: Double,
        val mode: String,
        val src: Bitmap,
        val tw: Int,
        val th: Int,
        val bg: Bitmap?,
        val fxs: List<String>,
        val amb: String?,
        val fxd: Map<String, List<FxParticle>>,
        val flashes: List<Double>,
        val shake: Boolean,
        val headX: Float,
        val head: List<WordSprite>,
        val headUl: Pair<Float, Float>,
        val caps: List<CaptionChunk>,
        val capSprites: MutableMap<Pair<Int, Int>, Bitmap>,
        val badge: Bitmap?,
        val intro: List<WordSprite>,
        val introUl: Pair<Float, Float>,
        val introPill: Bitmap?,
        val outro: List<WordSprite>,
        val outroUl: Pair<Float, Float>,
        val outroPill: Bitmap?
    )

    fun prepare(
        sc: ScenePlan,
        si: Int,
        d: Double,
        clipLen: Double,
        rawImg: Bitmap,
        vo0: Double,
        vo1: Double,
        lead: Double = 0.0,
        tail: Double = 0.0,
        trIn: Double = 0.0,
        trOut: Double = 0.0
    ): PreparedScene {
        val fxs = sc.fx.filter { it in fxCounts || it in listOf("fog", "rays", "lightning", "ripple") }
        val amb = if (theme.fx !in fxs) theme.fx else null

        val graded = applyGrade(rawImg, sc.grade)
        val ar = graded.height.toFloat() / graded.width.toFloat()
        val mode = if (layout in listOf("full", "frame")) layout else if (ar >= 1.45f) "full" else "frame"
        val tw = if (mode == "full") width else cw
        val th = if (mode == "full") height else ch

        val s = min(3.0f, max(0.3f, max(tw.toFloat() / graded.width, th.toFloat() / graded.height) * 1.3f))
        val src = Bitmap.createScaledBitmap(
            graded,
            (graded.width * s).toInt() + 1,
            (graded.height * s).toInt() + 1,
            true
        )

        val bg = if (mode == "frame") {
            val bw = (width * 1.14f).toInt()
            val bh = (height * 1.14f).toInt()
            val qW = (bw / 4).coerceAtLeast(1)
            val qH = (bh / 4).coerceAtLeast(1)
            val scBg = max(qW.toFloat() / graded.width, qH.toFloat() / graded.height)
            val sm = Bitmap.createScaledBitmap(
                graded,
                (graded.width * scBg).toInt() + 1,
                (graded.height * scBg).toInt() + 1,
                true
            )
            val cl = ((sm.width - qW) / 2).coerceAtLeast(0)
            val ct = ((sm.height - qH) / 2).coerceAtLeast(0)
            val cropped = Bitmap.createBitmap(sm, cl, ct, min(qW, sm.width - cl), min(qH, sm.height - ct))
            if (sm !== graded) sm.recycle()
            val blurred = fastBlur(cropped, 7)
            cropped.recycle()
            val scaledBg = Bitmap.createScaledBitmap(blurred, bw, bh, true)
            blurred.recycle()
            val c = Canvas(scaledBg)
            val tintPaint = Paint().apply {
                color = Color.argb((0.55f * 255).toInt(), Color.red(c1Color), Color.green(c1Color), Color.blue(c1Color))
            }
            c.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), tintPaint)
            scaledBg
        } else null

        if (graded !== rawImg) graded.recycle()

        val rnd = Random(si * 131 + 7)
        val fxd = mutableMapOf<String, List<FxParticle>>()
        val allFx = (fxs + listOfNotNull(amb)).toSet()
        for (name in allFx) {
            val count = fxCounts[name] ?: continue
            fxd[name] = List(count) {
                FxParticle(
                    x = rnd.nextFloat(),
                    y = rnd.nextFloat(),
                    sp = rnd.nextDouble(0.03, 0.1).toFloat(),
                    sz = rnd.nextDouble(0.6, 1.6).toFloat(),
                    ph = rnd.nextDouble(0.0, 6.28).toFloat(),
                    a = rnd.nextInt(70, 190),
                    c = rnd.nextInt(0, 6)
                )
            }
        }

        val flashes = if ("lightning" in fxs) {
            List(3) { rnd.nextDouble(0.5, max(1.0, d - 0.8)) }.sorted()
        } else emptyList()

        val headX = width * StudioConstants.STYLE_TITLE_X
        val (head, headUl) = layoutWords(
            text = sc.headline,
            sizes = StudioConstants.STYLE_TITLE_SIZES,
            maxW = width * StudioConstants.STYLE_TITLE_W,
            yStart = height * StudioConstants.STYLE_TITLE_Y,
            anchor = "top",
            maxLines = StudioConstants.STYLE_TITLE_LINES,
            stroke = 4f,
            plain = false,
            align = "left",
            x0 = headX,
            shadow = 6f,
            role = "title"
        )

        val caps = buildCaptions(sc.narration, lead + vo0, lead + vo1)
        val badge = if (sc.callout.isNotBlank()) buildBadge(sc.callout) else null

        var introList = emptyList<WordSprite>()
        var introUl = 0f to 0f
        var introPill: Bitmap? = null
        if (lead > 0.0) {
            val res = layoutWords(
                text = title,
                sizes = listOf(96, 84, 72, 60, 52),
                maxW = width * 0.84f,
                yStart = height * 0.43f,
                anchor = "center",
                maxLines = 3,
                stroke = 7f,
                plain = true,
                align = "center",
                shadow = 6f,
                role = "title"
            )
            introList = res.first
            introUl = res.second
            introPill = buildPill((genre.ifBlank { "CERITA" }).uppercase().take(28))
        }

        var outroList = emptyList<WordSprite>()
        var outroUl = 0f to 0f
        var outroPill: Bitmap? = null
        if (tail > 0.0) {
            val res = layoutWords(
                text = outro.first,
                sizes = listOf(112, 96, 80),
                maxW = width * 0.84f,
                yStart = height * 0.40f,
                anchor = "center",
                maxLines = 2,
                stroke = 7f,
                plain = true,
                align = "center",
                role = "title"
            )
            outroList = res.first
            outroUl = res.second
            if (outro.second.isNotBlank()) {
                outroPill = buildPill(outro.second.take(40))
            }
        }

        return PreparedScene(
            si = si,
            d = d,
            clipLen = clipLen,
            cam = sc.camera,
            lead = lead,
            tail = tail,
            trIn = trIn,
            trOut = trOut,
            mode = mode,
            src = src,
            tw = tw,
            th = th,
            bg = bg,
            fxs = fxs,
            amb = amb,
            fxd = fxd,
            flashes = flashes,
            shake = ("lightning" in fxs || "speedlines" in fxs),
            headX = headX,
            head = head,
            headUl = headUl,
            caps = caps,
            capSprites = mutableMapOf(),
            badge = badge,
            intro = introList,
            introUl = introUl,
            introPill = introPill,
            outro = outroList,
            outroUl = outroUl,
            outroPill = outroPill
        )
    }

    fun releasePrepared(p: PreparedScene) {
        p.src.recycle()
        p.bg?.recycle()
        p.head.forEach { it.bmp.recycle() }
        p.capSprites.values.forEach { it.recycle() }
        p.badge?.recycle()
        p.intro.forEach { it.bmp.recycle() }
        p.introPill?.recycle()
        p.outro.forEach { it.bmp.recycle() }
        p.outroPill?.recycle()
    }

    fun release() {
        borderBitmap.recycle()
        shadowBitmap.recycle()
        shadeBitmap.recycle()
        introBgBitmap.recycle()
        bandBitmap.recycle()
        fogBitmap.recycle()
        rayBitmaps.forEach { it.recycle() }
        grainBitmaps.forEach { it.recycle() }
        glowCache.values.forEach { it.recycle() }
        brandSprite?.recycle()
    }

    fun drawFrame(target: Bitmap, p: PreparedScene, t: Double) {
        val canvas = Canvas(target)
        val lead = p.lead
        val tail = p.tail
        val dd = p.d
        val tl = t - lead

        val srcBox = windowRect(p, t)
        if (p.mode == "full") {
            canvas.drawBitmap(p.src, srcBox, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val bg = p.bg!!
            val ox = (bg.width - width) * (0.5 + 0.5 * sin(t * 0.35 + p.si))
            val oy = (bg.height - height) * (0.5 + 0.5 * cos(t * 0.27 + p.si * 1.7))
            canvas.drawBitmap(
                bg,
                Rect(ox.toInt(), oy.toInt(), ox.toInt() + width, oy.toInt() + height),
                Rect(0, 0, width, height),
                null
            )

            val orbs = listOf(
                Triple(accentColor, 0.15f to 0.25f, 0.30f),
                Triple(c2Color, 0.80f to 0.60f, 0.22f),
                Triple(accentColor, 0.50f to 0.85f, 0.17f)
            )
            orbs.forEachIndexed { idx, (col, pos, spd) ->
                val size = (width * 0.8f).toInt()
                val gs = glowSprite(col, size, 0.38f)
                val px = width * (pos.first + 0.1f * sin(t * spd + idx * 2).toFloat()) - size / 2f
                val py = height * (pos.second + 0.06f * cos(t * spd * 1.3 + idx).toFloat()) - size / 2f
                canvas.drawBitmap(gs, px, py, null)
            }

            if (p.amb != null) {
                drawFx(canvas, p, t, listOf(p.amb))
            }

            val bob = (sin(t * 1.3) * 3f * k).toFloat()
            canvas.drawBitmap(shadowBitmap, cx - 60f, cy - 60f + bob, null)
            canvas.drawBitmap(borderBitmap, cx - borderWidth, cy - borderWidth + bob, null)

            canvas.save()
            canvas.translate(cx.toFloat(), cy + bob)
            canvas.clipPath(cardClipPath)
            canvas.drawBitmap(p.src, srcBox, RectF(0f, 0f, cw.toFloat(), ch.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            val shOff = (((t * 0.32) % 2.2 - 0.6) * cw).toInt()
            if (shOff > -cw && shOff < cw * 2) {
                val bx = (cw + shOff - (cw * 0.5f).toInt()).coerceIn(0, bandBitmap.width - cw)
                canvas.drawBitmap(
                    bandBitmap,
                    Rect(bx, 0, bx + cw, ch),
                    Rect(0, 0, cw, ch),
                    null
                )
            }
            canvas.restore()
        }

        canvas.drawBitmap(shadeBitmap, 0f, 0f, null)

        val fxNames = p.fxs.toMutableList()
        if (p.mode == "full" && p.amb != null) {
            fxNames.add(0, p.amb)
        }
        drawFx(canvas, p, t, fxNames)

        val grainIdx = ((t * fps).toInt().coerceAtLeast(0)) % grainBitmaps.size
        canvas.drawBitmap(grainBitmaps[grainIdx], 0f, 0f, null)

        for (ft in p.flashes) {
            val dt = t - ft
            if (dt > 0.0 && dt < 0.4) {
                val a = ((1.0 - dt / 0.4).pow(2.0) * if (dt < 0.09) 0.8 else 0.35 + 0.35 * abs(sin(dt * 40.0)))
                    .coerceAtMost(0.85)
                canvas.drawColor(Color.argb((a * 255).toInt(), 255, 255, 255))
            }
        }

        if (p.badge != null && t > lead + 0.9 && t < dd - tail - 0.2) {
            val sc = easeBack((t - 0.9 - lead) / 0.5).toFloat()
            val b = p.badge
            if (sc > 0.03f) {
                val bx = if (p.mode == "frame") cx + cw - b.width * 0.72f else width - b.width - width * 0.035f
                val by = if (p.mode == "frame") cy - b.height * 0.32f else height * 0.085f
                val fade = min(1.0, (dd - tail - 0.2 - t) / 0.3).toFloat().coerceIn(0f, 1f)
                val bw = (b.width * sc).toInt().coerceAtLeast(2)
                val bh = (b.height * sc).toInt().coerceAtLeast(2)
                val dst = RectF(
                    bx + (b.width - bw) / 2f,
                    by + (b.height - bh) / 2f,
                    bx + (b.width + bw) / 2f,
                    by + (b.height + bh) / 2f
                )
                val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (fade * 255).toInt() }
                canvas.drawBitmap(b, null, dst, paint)
            }
        }

        val tin = p.trIn
        val tout = p.trOut
        if (p.head.isNotEmpty() && !(tail > 0.0 && t > dd - tail)) {
            val fo = if (tout > 0.0) ((dd - 0.04 - t) / 0.2).coerceIn(0.0, 1.0).toFloat() else 1f
            for (ws in p.head) {
                val u = (tl - (0.15 + ws.idx * 0.11) - tin) / 0.32
                if (u > 0.0) {
                    val alpha = (min(1.0, u * 1.6) * fo).toFloat()
                    val yOff = ((1.0 - easeBack(u)) * 20f * k).toFloat()
                    putBitmap(canvas, ws.bmp, ws.x, ws.y + yOff, alpha)
                }
            }
            val (hy, hw) = p.headUl
            val ul = easeOut((tl - (0.25 + p.head.size * 0.11) - tin) / 0.5).toFloat()
            if (ul > 0.01f && fo > 0.01f) {
                val wd = max(hw * 0.5f, width * 0.12f) * ul
                val hx = p.headX
                val ulPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb((255 * fo).toInt(), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                }
                canvas.drawRoundRect(
                    RectF(hx, hy + 4f * k, hx + wd, hy + 9f * k),
                    3f * k, 3f * k, ulPaint
                )
            }
        }

        for ((ci, c) in p.caps.withIndex()) {
            val ts = max(c.t0 - 0.02, tin)
            if (t >= ts && t < c.t1) {
                var act = 0
                c.wordTimes.forEachIndexed { n, (a0, _) ->
                    if (t >= a0) act = n
                }
                val sp = captionSprite(p, ci, act)
                val u = (t - ts) / 0.18
                val yc = if (p.mode == "full") 0.70f else 0.815f
                val fo = if (tout > 0.0) ((dd - 0.02 - t) / 0.12).coerceIn(0.0, 1.0).toFloat() else 1f
                val yb = height * yc + capH1 / 2f
                val alpha = (min(1.0, u * 1.5 + 0.1) * fo).toFloat()
                putBitmap(
                    canvas, sp,
                    (width - sp.width) / 2f,
                    yb - sp.height + ((1.0 - easeOut(u)) * 20f * k).toFloat(),
                    alpha
                )
                break
            }
        }

        if (lead > 0.0 && t < lead) {
            val a = (if (t < lead - 0.7) 0.93 else 0.93 * max(0.0, 1.0 - (t - (lead - 0.7)) / 0.7)).toFloat()
            canvas.drawBitmap(introBgBitmap, 0f, 0f, Paint().apply { alpha = (a * 255).toInt() })
            val fa = a / 0.93f
            for (ws in p.intro) {
                val u = (t - (0.15 + ws.idx * 0.14)) / 0.42
                if (u > 0.0) {
                    putBitmap(
                        canvas, ws.bmp, ws.x,
                        ws.y + ((1.0 - easeBack(u)) * 50f * k).toFloat(),
                        (min(1.0, u * 1.5) * fa).toFloat()
                    )
                }
            }
            val (iy, iw) = p.introUl
            val ul = easeOut((t - 0.5) / 0.6).toFloat()
            if (ul > 0.01f) {
                val wd = max(iw * 0.55f, width * 0.2f) * ul
                val ulPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb((255 * fa).toInt(), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                }
                canvas.drawRoundRect(
                    RectF(width / 2f - wd, iy + 10f * k, width / 2f + wd, iy + 18f * k),
                    4f * k, 4f * k, ulPaint
                )
            }
            val pu = easeOut((t - 0.8) / 0.4).toFloat()
            p.introPill?.let { pl ->
                putBitmap(canvas, pl, (width - pl.width) / 2f, iy + 40f * k + (1f - pu) * 20f * k, pu * fa)
            }
        }

        if (tail > 0.0 && t > dd - tail) {
            val u = t - (dd - tail)
            val bgA = (0.9f * min(1.0, u / 0.5).toFloat()).coerceIn(0f, 1f)
            canvas.drawBitmap(introBgBitmap, 0f, 0f, Paint().apply { alpha = (bgA * 255).toInt() })
            for (ws in p.outro) {
                val uu = (u - (0.2 + ws.idx * 0.15)) / 0.45
                if (uu > 0.0) {
                    putBitmap(
                        canvas, ws.bmp, ws.x,
                        ws.y + ((1.0 - easeBack(uu)) * 50f * k).toFloat(),
                        min(1.0, uu * 1.5).toFloat()
                    )
                }
            }
            val (oy, ow) = p.outroUl
            val ul = easeOut((u - 0.6) / 0.6).toFloat()
            if (ul > 0.01f) {
                val wd = max(ow * 0.5f, width * 0.18f) * ul
                val ulPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
                canvas.drawRoundRect(
                    RectF(width / 2f - wd, oy + 10f * k, width / 2f + wd, oy + 18f * k),
                    4f * k, 4f * k, ulPaint
                )
            }
            p.outroPill?.let { pl ->
                val pu = easeOut((u - 1.0) / 0.4).toFloat()
                putBitmap(canvas, pl, (width - pl.width) / 2f, oy + 44f * k + (1f - pu) * 20f * k, pu)
            }
        }

        // Top segmented story progress bar
        val m = width * 0.045f
        val gap = 6f * k
        val hh = max(4f, 6f * k)
        val segW = (width - 2f * m - gap * (nScenes - 1)) / nScenes.coerceAtLeast(1)
        val y0 = height * 0.016f
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (j in 0 until nScenes) {
            val xa = m + j * (segW + gap)
            barPaint.color = Color.argb(80, 255, 255, 255)
            canvas.drawRoundRect(RectF(xa, y0, xa + segW, y0 + hh), hh / 2f, hh / 2f, barPaint)
            val f = when {
                j < p.si -> 1f
                j == p.si -> min(1.0, t / dd).toFloat().coerceAtLeast(0f)
                else -> 0f
            }
            if (f > 0.01f) {
                barPaint.color = Color.argb(240, 255, 255, 255)
                canvas.drawRoundRect(RectF(xa, y0, xa + max(hh, segW * f), y0 + hh), hh / 2f, hh / 2f, barPaint)
            }
        }

        brandSprite?.let { b ->
            putBitmap(canvas, b, width - b.width - width * 0.045f, height * 0.034f, 0.9f)
        }
    }

    fun renderTransition(out: Bitmap, frameA: Bitmap, frameB: Bitmap, transitionRaw: String, uRaw: Double) {
        val u = uRaw.coerceIn(0.0, 1.0).toFloat()
        var tr = if (transitionRaw in StudioConstants.TRANSITIONS) transitionRaw else "fade"
        if (StudioConstants.STYLE_SOFT_TRANSITIONS && tr !in StudioConstants.SOFT_TR) {
            tr = StudioConstants.SOFT_MAP[tr] ?: "fade"
        }

        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        val w = width.toFloat()
        val h = height.toFloat()

        when (tr) {
            "fade", "dissolve" -> {
                c.drawBitmap(frameA, 0f, 0f, null)
                p.alpha = (u * 255).toInt()
                c.drawBitmap(frameB, 0f, 0f, p)
            }
            "fadeblack" -> {
                c.drawColor(Color.BLACK)
                if (u < 0.5f) {
                    p.alpha = ((1f - u * 2f) * 255).toInt()
                    c.drawBitmap(frameA, 0f, 0f, p)
                } else {
                    p.alpha = (((u - 0.5f) * 2f) * 255).toInt()
                    c.drawBitmap(frameB, 0f, 0f, p)
                }
            }
            "fadewhite" -> {
                c.drawColor(Color.WHITE)
                if (u < 0.5f) {
                    p.alpha = ((1f - u * 2f) * 255).toInt()
                    c.drawBitmap(frameA, 0f, 0f, p)
                } else {
                    p.alpha = (((u - 0.5f) * 2f) * 255).toInt()
                    c.drawBitmap(frameB, 0f, 0f, p)
                }
            }
            "smoothleft", "slideleft" -> {
                val e = (u * u * (3f - 2f * u))
                c.drawBitmap(frameA, -w * e, 0f, null)
                c.drawBitmap(frameB, w * (1f - e), 0f, null)
            }
            "smoothright", "slideright" -> {
                val e = (u * u * (3f - 2f * u))
                c.drawBitmap(frameA, w * e, 0f, null)
                c.drawBitmap(frameB, -w * (1f - e), 0f, null)
            }
            "slideup" -> {
                val e = (u * u * (3f - 2f * u))
                c.drawBitmap(frameA, 0f, -h * e, null)
                c.drawBitmap(frameB, 0f, h * (1f - e), null)
            }
            "slidedown" -> {
                val e = (u * u * (3f - 2f * u))
                c.drawBitmap(frameA, 0f, h * e, null)
                c.drawBitmap(frameB, 0f, -h * (1f - e), null)
            }
            "circleopen" -> {
                c.drawBitmap(frameA, 0f, 0f, null)
                val maxR = hypot(w / 2f, h / 2f)
                val path = Path().apply { addCircle(w / 2f, h / 2f, maxR * u, Path.Direction.CW) }
                c.save()
                c.clipPath(path)
                c.drawBitmap(frameB, 0f, 0f, null)
                c.restore()
            }
            "zoomin" -> {
                val sc = 1f + 0.35f * u
                c.save()
                c.scale(sc, sc, w / 2f, h / 2f)
                c.drawBitmap(frameA, 0f, 0f, null)
                c.restore()
                p.alpha = (u * 255).toInt()
                c.drawBitmap(frameB, 0f, 0f, p)
            }
            else -> {
                c.drawBitmap(frameA, 0f, 0f, null)
                p.alpha = (u * 255).toInt()
                c.drawBitmap(frameB, 0f, 0f, p)
            }
        }
    }

    private fun windowRect(p: PreparedScene, t: Double): Rect {
        val sw = p.src.width.toFloat()
        val sh = p.src.height.toFloat()
        val ta = p.tw.toFloat() / p.th.toFloat()
        val bw: Float
        val bh: Float
        if (sw / sh > ta) {
            bh = sh
            bw = sh * ta
        } else {
            bw = sw
            bh = sw / ta
        }
        val u = (t / p.clipLen).coerceIn(0.0, 1.0).toFloat()
        val e = u * u * (3f - 2f * u)
        var z0 = 1.0f
        var z1 = 1.0f
        var fx = 0.5f
        var fy = 0.5f
        when (p.cam) {
            "zoom_in" -> {
                z0 = 1.0f; z1 = 1.18f
            }
            "zoom_out" -> {
                z0 = 1.18f; z1 = 1.0f
            }
            "pan_left" -> {
                z0 = 1.17f; z1 = 1.17f; fx = 0.92f - 0.84f * e
            }
            "pan_right" -> {
                z0 = 1.17f; z1 = 1.17f; fx = 0.08f + 0.84f * e
            }
            "pan_up" -> {
                z0 = 1.17f; z1 = 1.17f; fy = 0.92f - 0.84f * e
            }
            "pan_down" -> {
                z0 = 1.17f; z1 = 1.17f; fy = 0.08f + 0.84f * e
            }
            else -> {
                z0 = 1.0f; z1 = 1.16f
                fx = 0.2f + 0.6f * e
                fy = 0.3f + 0.35f * e
            }
        }
        val z = z0 + (z1 - z0) * e
        val ww = bw / z
        val wh = bh / z
        var x0 = (sw - ww) * fx
        var y0 = (sh - wh) * fy
        if (p.shake) {
            x0 += ww * 0.012f * (sin(t * 19).toFloat() + 0.6f * sin(t * 31).toFloat())
            y0 += wh * 0.012f * (cos(t * 23).toFloat() + 0.6f * sin(t * 37).toFloat())
        }
        x0 = x0.coerceIn(0f, sw - ww)
        y0 = y0.coerceIn(0f, sh - wh)
        return Rect(x0.toInt(), y0.toInt(), (x0 + ww).toInt(), (y0 + wh).toInt())
    }

    private fun drawFx(canvas: Canvas, p: PreparedScene, t: Double, names: List<String>) {
        val dPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val tf = t.toFloat()
        for (name in names) {
            if (name == "fog") {
                val off = (((t * 0.035) % 1.0) * width).toInt()
                canvas.drawBitmap(fogBitmap, Rect(off, 0, off + width, height), Rect(0, 0, width, height), null)
                continue
            }
            if (name == "rays") {
                val lv = (2.5 + 2.4 * sin(t * 0.9 + p.si)).toInt().coerceIn(0, 5)
                val rb = rayBitmaps[lv]
                val off = ((0.5 + 0.5 * sin(t * 0.35)) * (rb.width - width)).toInt().coerceIn(0, rb.width - width)
                canvas.drawBitmap(rb, Rect(off, 0, off + width, height), Rect(0, 0, width, height), null)
                continue
            }
            if (name == "ripple") {
                dPaint.style = Paint.Style.STROKE
                dPaint.strokeWidth = max(2f, 3f * k)
                for (i in 0 until 3) {
                    val u = ((t * 0.45 + i / 3.0) % 1.0).toFloat()
                    val rx = u * width * 0.4f
                    val ry = rx * 0.26f
                    val rcx = width * 0.5f
                    val rcy = height * 0.9f
                    dPaint.color = Color.argb(((1f - u) * 150).toInt(), 255, 255, 255)
                    canvas.drawOval(RectF(rcx - rx, rcy - ry, rcx + rx, rcy + ry), dPaint)
                }
                dPaint.style = Paint.Style.FILL
                continue
            }

            val particles = p.fxd[name] ?: continue
            for (pt in particles) {
                val ph = pt.ph
                when (name) {
                    "rain" -> {
                        val x = positiveMod(pt.x - tf * 0.05f, 1f)
                        val y = positiveMod(pt.y + pt.sp * tf * 6.5f, 1f)
                        val ln = pt.sz * 30f * k
                        dPaint.style = Paint.Style.STROKE
                        dPaint.strokeWidth = max(1f, 1.8f * k)
                        dPaint.color = Color.argb((pt.a * 0.75f).toInt(), 205, 225, 255)
                        canvas.drawLine(x * width, y * height, x * width - ln * 0.22f, y * height + ln, dPaint)
                    }
                    "snow" -> {
                        val y = positiveMod(pt.y + pt.sp * tf * 1.7f, 1f)
                        val x = pt.x + 0.03f * sin(ph + tf * 0.9f)
                        val r = pt.sz * 3.2f * k
                        dPaint.style = Paint.Style.FILL
                        dPaint.color = Color.argb(pt.a, 255, 255, 255)
                        canvas.drawCircle(x * width, y * height, r, dPaint)
                    }
                    "dust" -> {
                        val y = positiveMod(pt.y - pt.sp * tf * 0.8f, 1f)
                        val x = pt.x + 0.02f * sin(ph + tf * 0.8f)
                        val r = pt.sz * 2.6f * k
                        val a = (pt.a * (0.6f + 0.4f * sin(ph + tf * 1.7f)) * 0.8f).toInt().coerceIn(0, 255)
                        dPaint.style = Paint.Style.FILL
                        dPaint.color = Color.argb(a, 255, 245, 225)
                        canvas.drawCircle(x * width, y * height, r, dPaint)
                    }
                    "bubbles" -> {
                        val y = positiveMod(pt.y - pt.sp * tf * 1.3f, 1f)
                        val x = pt.x + 0.025f * sin(ph + tf)
                        val r = pt.sz * 8f * k
                        dPaint.style = Paint.Style.STROKE
                        dPaint.strokeWidth = max(2f, 2.4f * k)
                        dPaint.color = Color.argb((pt.a * 0.8f).toInt(), 255, 255, 255)
                        canvas.drawCircle(x * width, y * height, r, dPaint)
                    }
                    "fireflies" -> {
                        val x = pt.x + 0.05f * sin(ph + tf * 0.5f) + 0.03f * sin(ph * 2f + tf * 0.9f)
                        val y = pt.y + 0.05f * cos(ph + tf * 0.6f)
                        val pulse = max(0f, sin(ph * 3f + tf * 2.1f)).let { it * it }
                        val sz = (pt.sz * 34f * k).toInt().coerceAtLeast(4)
                        val alpha = ((0.25f + 0.75f * pulse) * 10f).roundToInt() / 10f
                        val gs = glowSprite(Color.rgb(255, 238, 140), sz, alpha)
                        canvas.drawBitmap(gs, x * width - sz / 2f, y * height - sz / 2f, null)
                    }
                    "embers" -> {
                        val y = positiveMod(pt.y - pt.sp * tf * 2.2f, 1f)
                        val x = pt.x + 0.04f * sin(ph + tf * 2f)
                        val sz = (pt.sz * 24f * k).toInt().coerceAtLeast(4)
                        val alpha = ((0.35f + 0.65f * y) * 10f).roundToInt() / 10f
                        val gs = glowSprite(Color.rgb(255, 150, 60), sz, alpha)
                        canvas.drawBitmap(gs, x * width - sz / 2f, y * height - sz / 2f, null)
                    }
                    "sparkles" -> {
                        val x = pt.x * width
                        val y = pt.y * height
                        val tw = max(0f, sin(ph + tf * 2.4f)).let { it * it }
                        val s = pt.sz * 13f * k * (0.25f + 0.75f * tw)
                        val q = s * 0.22f
                        dPaint.style = Paint.Style.FILL
                        dPaint.color = Color.argb((120 + 135 * tw).toInt(), 255, 255, 255)
                        drawStar4(canvas, x, y, s, q, dPaint)
                    }
                    "stars" -> {
                        val x = pt.x * width
                        val y = pt.y * height
                        val s = pt.sz * 4.6f * k * (0.45f + 0.55f * abs(sin(ph + tf * 1.5f)))
                        val q = s * 0.25f
                        dPaint.style = Paint.Style.FILL
                        dPaint.color = Color.argb((pt.a + 40).coerceAtMost(255), 255, 255, 255)
                        drawStar4(canvas, x, y, s, q, dPaint)
                    }
                    "confetti" -> {
                        val y = positiveMod(pt.y + pt.sp * tf * 2.4f, 1f)
                        val x = pt.x + 0.05f * sin(ph + tf * 3f)
                        val ang = ph + tf * 6f
                        val w = pt.sz * 9f * k
                        val h = pt.sz * 4.5f * k * abs(cos(ang * 0.7f)) + 1f
                        val ca = cos(ang)
                        val sa = sin(ang)
                        val col = confColors[pt.c % 6]
                        dPaint.style = Paint.Style.FILL
                        dPaint.color = Color.argb(235, Color.red(col), Color.green(col), Color.blue(col))
                        val path = Path()
                        val corners = arrayOf(-w to -h, w to -h, w to h, -w to h)
                        corners.forEachIndexed { idx, (dx, dy) ->
                            val px = x * width + ca * dx - sa * dy
                            val py = y * height + sa * dx + ca * dy
                            if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        path.close()
                        canvas.drawPath(path, dPaint)
                    }
                    "hearts" -> {
                        val y = positiveMod(pt.y - pt.sp * tf * 1.7f, 1f)
                        val x = pt.x + 0.045f * sin(ph + tf * 1.3f)
                        val s = pt.sz * 17f * k
                        dPaint.style = Paint.Style.FILL
                        dPaint.color = Color.argb((pt.a * 0.9f).toInt(), 255, 112, 168)
                        val path = Path()
                        heartPts.forEachIndexed { idx, (hx, hy) ->
                            val px = x * width + hx * s
                            val py = y * height + hy * s
                            if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        path.close()
                        canvas.drawPath(path, dPaint)
                    }
                    "leaves" -> {
                        val y = positiveMod(pt.y + pt.sp * tf * 1.5f, 1f)
                        val x = pt.x + 0.07f * sin(ph + tf * 1.1f)
                        val ang = ph + tf * 2.2f
                        val rw = pt.sz * 9f * k
                        val rh = pt.sz * 4.2f * k
                        val ca = cos(ang)
                        val sa = sin(ang)
                        val col = leafColors[pt.c % 4]
                        dPaint.style = Paint.Style.FILL
                        dPaint.color = Color.argb(225, Color.red(col), Color.green(col), Color.blue(col))
                        val path = Path()
                        for (i in 0 until 10) {
                            val q = (i * PI / 5.0).toFloat()
                            val px = x * width + ca * cos(q) * rw - sa * sin(q) * rh
                            val py = y * height + sa * cos(q) * rw + ca * sin(q) * rh
                            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        path.close()
                        canvas.drawPath(path, dPaint)
                    }
                    "speedlines" -> {
                        val r0 = width * (0.34f + 0.16f * pt.x)
                        val ln = width * (0.12f + 0.22f * pt.y)
                        val fl = 0.5f + 0.5f * sin(tf * 15f + ph * 3f)
                        val rcx = width / 2f
                        val rcy = height * 0.45f
                        val ca = cos(ph)
                        val sa = sin(ph)
                        dPaint.style = Paint.Style.STROKE
                        dPaint.strokeWidth = max(2f, 3f * k)
                        dPaint.color = Color.argb((pt.a * fl).toInt(), 255, 255, 255)
                        canvas.drawLine(
                            rcx + ca * r0, rcy + sa * r0,
                            rcx + ca * (r0 + ln), rcy + sa * (r0 + ln),
                            dPaint
                        )
                    }
                }
            }
        }
    }

    private fun drawStar4(c: Canvas, x: Float, y: Float, s: Float, q: Float, p: Paint) {
        val path = Path().apply {
            moveTo(x, y - s)
            lineTo(x + q, y - q)
            lineTo(x + s, y)
            lineTo(x + q, y + q)
            lineTo(x, y + s)
            lineTo(x - q, y + q)
            lineTo(x - s, y)
            lineTo(x - q, y - q)
            close()
        }
        c.drawPath(path, p)
    }

    private fun glowSprite(color: Int, size: Int, alpha: Float): Bitmap {
        val key = "$color:$size:${(alpha * 100).roundToInt()}"
        glowCache[key]?.let { return it }
        val r = (size / 2f).coerceAtLeast(1f)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                r, r, r,
                intArrayOf(
                    Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color)),
                    Color.argb((alpha * 80).toInt(), Color.red(color), Color.green(color), Color.blue(color)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawCircle(r, r, r, p)
        glowCache[key] = bmp
        return bmp
    }

    private fun layoutWords(
        text: String,
        sizes: List<Int>,
        maxW: Float,
        yStart: Float,
        anchor: String = "top",
        maxLines: Int = 2,
        stroke: Float = 6f,
        plain: Boolean = false,
        align: String = "center",
        x0: Float = 0f,
        shadow: Float = 0f,
        role: String = "title"
    ): Pair<List<WordSprite>, Pair<Float, Float>> {
        val tf = if (role == "title") titleTypeface else bodyTypeface
        val tokens = mutableListOf<Pair<String, Boolean>>()
        var hl = false
        for (part in text.split(Regex("(?<=\\*)|(?=\\*)"))) {
            if (part == "*") {
                hl = !hl
            } else {
                part.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { w ->
                    tokens.add(w to (hl && !plain))
                }
            }
        }
        if (tokens.isEmpty()) return emptyList<WordSprite>() to (yStart to 0f)

        var chosenSize = sizes.last()
        var lines = listOf<List<Triple<String, Boolean, Float>>>()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf }
        var spaceW = 0f

        for (fs in sizes) {
            chosenSize = fs
            paint.textSize = fs * k
            spaceW = paint.measureText(" ")
            val candLines = mutableListOf<MutableList<Triple<String, Boolean, Float>>>()
            var cur = mutableListOf<Triple<String, Boolean, Float>>()
            var cw = 0f
            for ((w, h) in tokens) {
                val wl = paint.measureText(w)
                if (cur.isNotEmpty() && cw + spaceW + wl > maxW) {
                    candLines.add(cur)
                    cur = mutableListOf()
                    cw = 0f
                }
                cur.add(Triple(w, h, wl))
                cw += wl + if (cur.size > 1) spaceW else 0f
            }
            candLines.add(cur)
            lines = candLines
            if (lines.size <= maxLines) break
        }

        val fsPx = chosenSize * k
        paint.textSize = fsPx
        val lh = fsPx * 1.22f
        val st = stroke * k
        val sh = shadow * k
        val pad = st + 4f + if (sh > 0f) sh * 1.6f else 0f
        val fm = paint.fontMetrics
        val asc = -fm.ascent
        val boundsH = Rect()
        paint.getTextBounds("H", 0, 1, boundsH)
        val cap = boundsH.height().toFloat().coerceAtLeast(fsPx * 0.7f)
        val topOff = pad + asc - cap

        var y = if (anchor == "center") yStart - lh * lines.size / 2f else yStart
        val yEnd = y + (lines.size - 1) * lh + cap + 0.30f * fsPx
        val out = mutableListOf<WordSprite>()
        var idx = 0
        var widest = 0f

        for (ln in lines) {
            val total = ln.sumOf { it.third.toDouble() }.toFloat() + spaceW * (ln.size - 1)
            widest = max(widest, total)
            var x = if (align == "center") (width - total) / 2f else x0
            for ((w, h, wl) in ln) {
                val spr = textSprite(
                    w, tf, fsPx,
                    fill = if (h) accentColor else Color.WHITE,
                    stroke = st,
                    shadow = sh
                )
                out.add(WordSprite(spr, x - pad, y - topOff, idx))
                x += wl + spaceW
                idx++
            }
            y += lh
        }
        return out to (yEnd to widest)
    }

    private fun textSprite(
        txt: String,
        tf: Typeface,
        textSize: Float,
        fill: Int,
        stroke: Float = 0f,
        padOverride: Float? = null,
        shadow: Float = 0f,
        tight: Boolean = false
    ): Bitmap {
        var pad = padOverride ?: (stroke + 4f)
        if (shadow > 0f) pad += shadow * 1.6f

        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            this.textSize = textSize
        }
        val tw = p.measureText(txt)
        val fm = p.fontMetrics
        val asc = -fm.ascent
        val desc = fm.descent
        val w: Int
        val h: Int
        val ox: Float
        val oy: Float

        if (tight) {
            val rect = Rect()
            p.getTextBounds(txt, 0, txt.length, rect)
            w = (rect.width() + 2 * pad + stroke * 2).toInt().coerceAtLeast(1)
            h = (rect.height() + 2 * pad + stroke * 2).toInt().coerceAtLeast(1)
            ox = pad + stroke - rect.left
            oy = pad + stroke - rect.top
        } else {
            w = (tw + 2 * pad + stroke * 2).toInt().coerceAtLeast(1)
            h = (asc + desc + 2 * pad).toInt().coerceAtLeast(1)
            ox = pad + stroke
            oy = pad + asc
        }

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (shadow > 0f) {
            val sp = Paint(p).apply {
                color = Color.argb(200, 0, 0, 0)
                maskFilter = BlurMaskFilter(shadow, BlurMaskFilter.Blur.NORMAL)
            }
            c.drawText(txt, ox, oy + shadow * 0.6f, sp)
        }
        if (stroke > 0f) {
            val stP = Paint(p).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke * 2f
                strokeJoin = Paint.Join.ROUND
                color = Color.argb(235, 0, 0, 0)
            }
            c.drawText(txt, ox, oy, stP)
        }
        p.style = Paint.Style.FILL
        p.color = fill
        c.drawText(txt, ox, oy, p)
        return bmp
    }

    private fun buildPill(txt: String): Bitmap {
        val sp = textSprite(txt, bodyTypeface, chipFontSize, Color.WHITE, padOverride = 12f * k, tight = true)
        val bg = Bitmap.createBitmap(sp.width, sp.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bg)
        val r = sp.height / 2f
        val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(140, 0, 0, 0) }
        val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(2f, 2f * k)
            color = accentColor
        }
        c.drawRoundRect(RectF(1f, 1f, bg.width - 1f, bg.height - 1f), r, r, fillP)
        c.drawRoundRect(RectF(1f, 1f, bg.width - 1f, bg.height - 1f), r, r, strokeP)
        c.drawBitmap(sp, 0f, 0f, null)
        sp.recycle()
        return bg
    }

    private fun buildBadge(text: String): Bitmap {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = if (text.length <= 9 || words.size < 2) {
            listOf(text)
        } else {
            val mid = (words.size + 1) / 2
            listOf(words.subList(0, mid).joinToString(" "), words.subList(mid, words.size).joinToString(" "))
        }
        val fs = (if (lines.size == 1) 34f else 28f) * k
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bodyTypeface
            textSize = fs
            textAlign = Paint.Align.CENTER
        }
        val tw = lines.maxOf { p.measureText(it) }
        val r = max(tw / 2f + 26f * k, 62f * k)
        val s = (r * 2 + 16).toInt()
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.save()
        c.rotate(-9f, s / 2f, s / 2f)

        val path = Path()
        val n = 14
        for (i in 0 until n * 2) {
            val a = PI * i / n
            val rr = if (i % 2 == 0) r else r * 0.84f
            val px = s / 2f + (rr * cos(a)).toFloat()
            val py = s / 2f + (rr * sin(a)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()

        val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val borderP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(2f, 3f * k)
            color = Color.WHITE
        }
        c.drawPath(path, fillP)
        c.drawPath(path, borderP)

        val lh = fs * 1.15f
        val y0 = s / 2f - lh * (lines.size - 1) / 2f
        p.color = Color.rgb(22, 22, 48)
        val fm = p.fontMetrics
        val vCenterOffset = -(fm.ascent + fm.descent) / 2f
        lines.forEachIndexed { idx, ln ->
            c.drawText(ln, s / 2f, y0 + idx * lh + vCenterOffset, p)
        }
        c.restore()
        return bmp
    }

    private fun buildCaptions(text: String, t0: Double, t1: Double): List<CaptionChunk> {
        val (ws, wt) = speechWeights(text)
        if (ws.isEmpty()) return emptyList()
        val tot = wt.sum().toDouble()
        val times = mutableListOf<Pair<Double, Double>>()
        var acc = 0.0
        for (w in wt) {
            times.add((t0 + (t1 - t0) * acc / tot) to (t0 + (t1 - t0) * (acc + w) / tot))
            acc += w
        }
        val chunks = mutableListOf<List<Int>>()
        var cur = mutableListOf<Int>()
        var chars = 0
        ws.forEachIndexed { i, w ->
            cur.add(i)
            chars += w.length + 1
            val last = w.lastOrNull()
            if (cur.size >= 5 || chars >= 26 || last == '.' || last == '?' || last == '!' || last == '…') {
                chunks.add(cur)
                cur = mutableListOf()
                chars = 0
            }
        }
        if (cur.isNotEmpty()) chunks.add(cur)

        return chunks.mapIndexed { j, ch ->
            val stop = if (j + 1 < chunks.size) times[chunks[j + 1][0]].first else t1 + 0.3
            CaptionChunk(
                words = ch.map { ws[it] },
                wordTimes = ch.map { times[it] },
                t0 = times[ch[0]].first,
                t1 = stop
            )
        }
    }

    private fun captionSprite(p: PreparedScene, ci: Int, activeRaw: Int): Bitmap {
        val c = p.caps[ci]
        var active = activeRaw
        when (StudioConstants.STYLE_CAP_HL) {
            "none" -> active = -1
            "key" -> {
                while (active >= 0) {
                    val word = c.words[active]
                    val clean = word.replace(Regex("\\W"), "").lowercase()
                    if (word.length <= 2 || clean in StudioConstants.STOPWORDS) {
                        active--
                    } else break
                }
            }
        }
        val key = ci to active
        p.capSprites[key]?.let { return it }

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bodyTypeface
            textSize = capFontSize
        }
        val spaceW = tp.measureText(" ")
        val lines = mutableListOf<MutableList<Triple<Int, String, Float>>>()
        var cur = mutableListOf<Triple<Int, String, Float>>()
        var cw = 0f
        c.words.forEachIndexed { n, w ->
            val wl = tp.measureText(w)
            if (cur.isNotEmpty() && cw + spaceW + wl > width * 0.84f) {
                lines.add(cur)
                cur = mutableListOf()
                cw = 0f
            }
            cur.add(Triple(n, w, wl))
            cw += wl + if (cur.size > 1) spaceW else 0f
        }
        lines.add(cur)

        val lh = capFontSize * 1.28f
        val pad = 22f * k
        val wMax = lines.maxOf { ln -> ln.sumOf { it.third.toDouble() }.toFloat() + spaceW * (ln.size - 1) }
        val bw = max((wMax + 2 * pad + 8).toInt(), (width * StudioConstants.STYLE_CAP_MIN_W).toInt())
        val bh = (lh * lines.size + 2 * pad).toInt()

        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(155, 8, 10, 24) }
        canvas.drawRoundRect(RectF(0f, 0f, bw.toFloat(), bh.toFloat()), 26f * k, 26f * k, bgPaint)

        val fm = tp.fontMetrics
        val asc = -fm.ascent
        var y = pad + asc
        for (ln in lines) {
            val total = ln.sumOf { it.third.toDouble() }.toFloat() + spaceW * (ln.size - 1)
            var x = (bw - total) / 2f
            for ((n, w, wl) in ln) {
                val stP = Paint(tp).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 6f * k
                    strokeJoin = Paint.Join.ROUND
                    color = Color.argb(220, 0, 0, 0)
                }
                canvas.drawText(w, x, y, stP)
                tp.style = Paint.Style.FILL
                tp.color = if (n == active) accentColor else Color.WHITE
                canvas.drawText(w, x, y, tp)
                x += wl + spaceW
            }
            y += lh
        }
        p.capSprites[key] = bmp
        return bmp
    }

    private fun applyGrade(src: Bitmap, grade: String): Bitmap {
        if (grade == "none") return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val cm = ColorMatrix()

        when (grade) {
            "warm" -> cm.setSaturation(1.12f)
            "night" -> cm.setScale(0.82f, 0.82f, 0.82f, 1f)
            "dusk" -> {
                val c = 1.06f
                val t = (1f - c) * 128f
                cm.set(floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                ))
            }
            "mono" -> cm.setSaturation(0.12f)
            "vivid" -> {
                cm.setSaturation(1.28f)
                val c = 1.07f
                val t = (1f - c) * 128f
                val contrast = ColorMatrix(floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                ))
                cm.postConcat(contrast)
            }
        }
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, 0f, 0f, paint)

        val overlay = when (grade) {
            "warm" -> Color.argb((0.13f * 255).toInt(), 255, 170, 90)
            "cool" -> Color.argb((0.13f * 255).toInt(), 90, 150, 255)
            "night" -> Color.argb((0.24f * 255).toInt(), 35, 55, 140)
            "dusk" -> Color.argb((0.15f * 255).toInt(), 255, 110, 130)
            "mono" -> Color.argb((0.12f * 255).toInt(), 205, 190, 165)
            else -> 0
        }
        if (overlay != 0) canvas.drawColor(overlay)
        return out
    }

    private fun putBitmap(c: Canvas, bmp: Bitmap, x: Float, y: Float, alpha: Float) {
        if (alpha <= 0.01f) return
        val p = if (alpha < 0.99f) Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt() } else null
        c.drawBitmap(bmp, x, y, p)
    }

    private fun easeOut(uRaw: Double): Double {
        val u = uRaw.coerceIn(0.0, 1.0)
        return 1.0 - (1.0 - u).pow(3.0)
    }

    private fun easeBack(uRaw: Double): Double {
        val u = uRaw.coerceIn(0.0, 1.0)
        val c = 1.70158
        return 1.0 + (c + 1.0) * (u - 1.0).pow(3.0) + c * (u - 1.0).pow(2.0)
    }

    private fun positiveMod(v: Float, m: Float): Float {
        val r = v % m
        return if (r < 0f) r + m else r
    }

    private fun fastBlur(sentBitmap: Bitmap, radius: Int): Bitmap {
        val bitmap = sentBitmap.copy(Bitmap.Config.ARGB_8888, true)
        if (radius < 1) return bitmap
        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)
        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1
        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        var rsum: Int
        var gsum: Int
        var bsum: Int
        var x: Int
        var y: Int
        var i: Int
        var p: Int
        var yp: Int
        var yi: Int
        var yw: Int
        val vmin = IntArray(max(w, h))
        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (idx in dv.indices) dv[idx] = idx / divsum
        yw = 0
        yi = 0
        val stack = Array(div) { IntArray(3) }
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        var rbs: Int
        val r1 = radius + 1
        var routsum: Int
        var goutsum: Int
        var boutsum: Int
        var rinsum: Int
        var ginsum: Int
        var binsum: Int

        y = 0
        while (y < h) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            i = -radius
            while (i <= radius) {
                p = pix[yi + min(wm, max(i, 0))]
                sir = stack[i + radius]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rbs = r1 - abs(i)
                rsum += sir[0] * rbs
                gsum += sir[1] * rbs
                bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                i++
            }
            stackpointer = radius
            x = 0
            while (x < w) {
                r[yi] = dv[rsum]
                g[yi] = dv[gsum]
                b[yi] = dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (y == 0) vmin[x] = min(x + radius + 1, wm)
                p = pix[yw + vmin[x]]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi++
                x++
            }
            yw += w
            y++
        }
        x = 0
        while (x < w) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            yp = -radius * w
            i = -radius
            while (i <= radius) {
                yi = max(0, yp) + x
                sir = stack[i + radius]
                sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]
                rbs = r1 - abs(i)
                rsum += r[yi] * rbs
                gsum += g[yi] * rbs
                bsum += b[yi] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                if (i < hm) yp += w
                i++
            }
            yi = x
            stackpointer = radius
            y = 0
            while (y < h) {
                pix[yi] = (-0x1000000 or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum])
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (x == 0) vmin[y] = min(y + r1, hm) * w
                p = x + vmin[y]
                sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi += w
                y++
            }
            x++
        }
        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
        return bitmap
    }
}
