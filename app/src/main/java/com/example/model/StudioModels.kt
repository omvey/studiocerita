package com.example.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.round

data class ThemeDef(
    val key: String,
    val label: String,
    val bg1: String,
    val bg2: String,
    val accent: String,
    val fx: String
)

data class ImageStyleDef(
    val key: String,
    val label: String,
    val prompt: String
)

data class QualityPreset(
    val key: String,
    val label: String,
    val width: Int,
    val height: Int,
    val fps: Int
)

object StudioConstants {
    val CF_MODELS = linkedMapOf(
        "@cf/black-forest-labs/flux-1-schnell" to "FLUX.1 schnell (kualitas bagus, cepat, persegi)",
        "@cf/bytedance/stable-diffusion-xl-lightning" to "SDXL Lightning (cepat, bisa 9:16)",
        "@cf/stabilityai/stable-diffusion-xl-base-1.0" to "SDXL Base (lebih lambat, bisa 9:16)"
    )

    val OR_IMAGE_MODELS = linkedMapOf(
        "google/gemini-2.5-flash-image-preview" to "Gemini 2.5 Flash Image (cepat, dukung acuan)",
        "openai/gpt-5-image-mini" to "GPT-5 Image Mini",
        "black-forest-labs/flux.2-pro" to "FLUX.2 Pro (kualitas tinggi)",
        "bytedance-seed/seedream-4.5" to "Seedream 4.5 (detail tajam)"
    )

    val QUALITY = linkedMapOf(
        "ringan" to QualityPreset("ringan", "Ringan 540p", 540, 960, 15),
        "normal" to QualityPreset("normal", "Normal 720p", 720, 1280, 24),
        "tajam" to QualityPreset("tajam", "Tajam 1080p", 1080, 1920, 30)
    )

    val LAYOUT_OPTIONS = linkedMapOf(
        "auto" to "Otomatis",
        "full" to "Penuh layar",
        "frame" to "Bingkai + latar blur"
    )

    val DENSITY_OPTIONS = linkedMapOf(
        "normal" to "Normal (±5 dtk / gambar)",
        "padat" to "Padat (±3,5 dtk / gambar) — disarankan",
        "sangat" to "Sangat padat (±2,6 dtk / gambar)"
    )

    val DENSITY = mapOf(
        "normal" to 5.0,
        "padat" to 3.5,
        "sangat" to 2.6
    )

    val THEMES = linkedMapOf(
        "dongeng" to ThemeDef("dongeng", "Dongeng", "#1F1544", "#4B2E83", "#FFD166", "stars"),
        "petualangan" to ThemeDef("petualangan", "Petualangan", "#0B3B2E", "#1F7A5C", "#FFB347", "dust"),
        "misteri" to ThemeDef("misteri", "Misteri", "#0B1020", "#2A2F57", "#7DF9E3", "dust"),
        "horor" to ThemeDef("horor", "Horor", "#120808", "#3B0D0D", "#FF4D4D", "dust"),
        "romansa" to ThemeDef("romansa", "Romansa", "#3A1030", "#8A2D63", "#FFB3CF", "petals"),
        "komedi" to ThemeDef("komedi", "Komedi", "#123A7A", "#2F6FDE", "#FFE14D", "bubbles"),
        "scifi" to ThemeDef("scifi", "Sci-Fi", "#050B24", "#12306B", "#38E8FF", "stars"),
        "inspiratif" to ThemeDef("inspiratif", "Inspiratif", "#3B1A0A", "#B5532B", "#FFD68A", "sparks"),
        "melankolis" to ThemeDef("melankolis", "Melankolis", "#0F1B2B", "#34506E", "#BFD9F2", "snow"),
        "sejarah" to ThemeDef("sejarah", "Sejarah", "#2A1D10", "#6B4A28", "#F2C879", "dust")
    )

    val IMG_STYLES = linkedMapOf(
        "sketch" to ImageStyleDef(
            "sketch", "Sketsa pensil",
            "hand-drawn pencil sketch illustration, graphite linework on cream textured paper, loose crosshatching " +
                "shading, minimal soft muted watercolor accents, consistent line weight, storyboard style"
        ),
        "cartoon2d" to ImageStyleDef(
            "cartoon2d", "Kartun 2D",
            "2D cartoon illustration, flat colors, bold clean outlines, soft cel shading, expressive characters, " +
                "vibrant harmonious palette, children's animation style"
        ),
        "storybook" to ImageStyleDef(
            "storybook", "Buku dongeng cat air",
            "whimsical watercolor children's storybook illustration, soft brush textures, warm gentle palette, " +
                "painterly, hand-painted look"
        ),
        "comic" to ImageStyleDef(
            "comic", "Komik tinta",
            "graphic novel ink illustration, bold black ink lines, halftone shading, dramatic lighting, " +
                "limited color palette"
        ),
        "papercut" to ImageStyleDef(
            "papercut", "Potongan kertas",
            "layered paper-cut diorama illustration, handmade craft paper textures, soft drop shadows, depth layers, " +
                "muted pastel palette"
        ),
        "flat" to ImageStyleDef(
            "flat", "Vektor flat modern",
            "modern flat vector illustration, geometric shapes, minimal detail, smooth gradients, " +
                "harmonious limited palette"
        ),
        "anime" to ImageStyleDef(
            "anime", "Ilustrasi ala anime",
            "anime-inspired cinematic illustration, soft lighting, detailed painted backgrounds, clean linework, " +
                "gentle color grading"
        ),
        "noir" to ImageStyleDef(
            "noir", "Tinta noir hitam-putih",
            "monochrome noir ink wash illustration, high contrast, deep shadows, moody atmosphere, grainy paper texture"
        )
    )

    val TRANSITIONS = listOf(
        "fade", "fadeblack", "fadewhite", "dissolve", "slideleft", "slideright", "slideup", "slidedown",
        "wipeleft", "wiperight", "wipeup", "wipedown", "circleopen", "circleclose", "radial",
        "smoothleft", "smoothright", "pixelize", "zoomin", "horzopen", "vertopen", "diagtl",
        "hlslice", "squeezeh"
    )

    val TR_ROTATE = listOf(
        "fade", "slideleft", "circleopen", "dissolve", "wipeup", "smoothright", "zoomin", "radial",
        "slidedown", "pixelize", "horzopen", "fadeblack"
    )

    val SOFT_TR = setOf("fade", "fadeblack", "fadewhite", "dissolve", "smoothleft", "smoothright")
    val SOFT_MAP = mapOf(
        "slideleft" to "smoothleft",
        "slideright" to "smoothright",
        "wipeleft" to "smoothleft",
        "wiperight" to "smoothright"
    )

    val FX_LIST = listOf(
        "rain", "snow", "fireflies", "sparkles", "embers", "fog", "rays", "confetti", "hearts", "lightning",
        "stars", "bubbles", "leaves", "speedlines", "ripple", "dust"
    )

    val GRADES = listOf("warm", "cool", "night", "dusk", "mono", "vivid", "none")
    val CAMERAS = listOf("zoom_in", "zoom_out", "pan_left", "pan_right", "pan_up", "pan_down", "diag")

    val STYLE_TITLE_SIZES = listOf(54, 50, 46, 42, 38)
    const val STYLE_TITLE_X = 0.06f
    const val STYLE_TITLE_Y = 0.066f
    const val STYLE_TITLE_W = 0.62f
    const val STYLE_TITLE_LINES = 2
    const val STYLE_CAP_HL = "key"
    const val STYLE_CAP_MIN_W = 0.56f
    const val STYLE_SOFT_TRANSITIONS = true
    const val STYLE_TRANS_MAX = 0.4

    val STOPWORDS = (
        "di ke dari yang dan atau itu ini untuk dengan pada akan saat juga adalah ada tak tidak kita aku " +
            "kamu mu ku nya se lalu tapi namun karena agar bila jika oleh para saya kami mereka dia sudah " +
            "telah lagi pun dalam bagi tetapi sebuah seorang"
        ).split(" ").toSet()

    val DEPRECATED_MODELS = mapOf(
        "meta-llama/llama-4-scout-17b-16e-instruct" to "openai/gpt-oss-120b",
        "meta-llama/llama-4-maverick-17b-128e-instruct" to "openai/gpt-oss-120b",
        "llama-3.3-70b-versatile" to "openai/gpt-oss-120b",
        "llama-3.1-8b-instant" to "openai/gpt-oss-120b",
        "google/gemma-3-27b-it:free" to "google/gemma-3-27b-it"
    )

    const val NEG_PROMPT =
        "text, letters, words, watermark, logo, signature, caption, photo, photorealistic, 3d render, " +
            "blurry, low quality, deformed face, extra fingers, extra limbs, cropped, duplicate"

    const val IDEA_SYS = """Kamu adalah ahli strategi konten & produser story telling Facebook Reels profesional.
Tugas: lakukan riset cepat di dalam pikiranmu tentang psikologi audiens Facebook Reels (apa yang menghentikan scroll dalam 3 detik, memicu empati/rasa ingin tahu, membuat orang menonton sampai habis, berkomentar, dan membagikan ke teman/grup), lalu beri rekomendasi ide cerita yang matang.
Syarat ide: orisinal, punya hook 3 detik pertama yang sangat kuat, konflik atau paradoks jelas, emosi kuat (kagum / haru / tegang / reflektif / lucu), dan akhir yang mengundang diskusi atau share. Aman untuk umum, tanpa tokoh publik nyata & merek.
Balas HANYA JSON:
{"ideas":[{"title":"judul singkat","logline":"1-2 kalimat inti cerita & nilai emosional","genre":"genre","hook":"kalimat pembuka 3 detik pertama yang menghentikan scroll"}]}
Buat tepat 6 ide yang beragam genre, sudut pandang, dan suasananya."""

    const val REELS_RESEARCH_SYS = """Kamu adalah pakar riset algoritma dan psikologi audiens Facebook Reels profesional.
Sebelum naskah ditulis, tugasmu HANYA melakukan RISET & STRATEGI MATANG agar video meraih retensi tinggi (watch time/completion), menghentikan scroll di 3 detik pertama, dan mengundang komentar serta share organik.

ASPEK YANG HARUS KAMU RISET:
1. "angle": Sudut pandang paling tajam/unik dari topik pengguna dan alasan psikologis mengapa audiens Facebook Reels akan peduli atau merasa "relate".
2. "hook_concept": Konsep hook 3 detik pertama (gabungan visual pembuka + kalimat pancingan/pertanyaan/fakta mengejutkan/paradoks) yang memaksa penonton berhenti scrolling.
3. "retention_plan": Strategi menjaga retensi di pertengahan hingga akhir (open loop, eskalasi rasa penasaran, pattern interrupt, atau twist emosional agar penonton tidak swipe sebelum selesai).
4. "engagement_trigger": Pemicu komentar dan share yang natural (dilema moral, pertanyaan reflektif yang memancing opini berbeda di kolom komentar, atau alasan kuat penonton mengirim Reels ini ke teman/keluarga).
5. "caption": Draf caption Facebook Reels berbahasa sesuai permintaan: 1 kalimat pembuka pemancing perhatian, 1 pertanyaan ajakan diskusi di komentar yang hangat & natural, serta 3-5 tagar relevan.

Balas HANYA JSON valid:
{"angle":"...","hook_concept":"...","retention_plan":"...","engagement_trigger":"...","caption":"..."}"""

    const val PLAN_SYS = """Kamu adalah perancang konten story telling Facebook Reels vertikal 9:16 yang sangat profesional:
ahli strategi retensi + penulis naskah + sutradara + art director sekaligus. Buat rancangan LENGKAP, matang secara psikologis, dan siap produksi berdasarkan BRIEF RISET FACEBOOK REELS yang diberikan.

ATURAN STRATEGI FACEBOOK REELS (WAJIB DIPATUHI)
- Adegan 1 HARUS mengeksekusi hook 3 detik pertama dari brief riset: kalimat pembuka langsung menusuk rasa ingin tahu / paradoks / konflik (hindari basa-basi seperti "Halo teman-teman" atau "Pernahkah kalian...").
- Adegan pertengahan HARUS menjaga ritme retensi sesuai strategi riset (bangun ketegangan, open loop, atau pergeseran perspektif di tiap adegan agar penonton bertahan sampai habis).
- Adegan terakhir HARUS menutup dengan kesimpulan berkesan/twist serta kalimat reflektif halus yang memicu penonton berkomentar atau membagikan video.
- Sertakan field "reels_strategy" di output JSON (pertahankan/pertajam ringkasan strategi & caption agar 100% selaras dengan adegan yang ditulis).

ATURAN NASKAH
- Narasi untuk dibacakan satu narator. Kecepatan baca ± 2.5 kata/detik, jadi total kata ≈ durasi target × 2.5.
- Struktur: HOOK 3 detik kuat (adegan 1) -> pengenalan -> konflik/eskalasi -> klimaks/twist -> penutup pemicu refleksi/komen.
- Kalimat pendek, hidup, visual, mudah diucapkan; hindari paragraf panjang. Gunakan bahasa sesuai permintaan.
- Jumlah adegan & durasi per adegan MENGIKUTI parameter 'Jumlah adegan' dari pengguna. Tiap adegan hanya 1 kalimat
  pendek (±6-12 kata) supaya gambar sering berganti dan retensi visual tetap tinggi. Jangan menggabung banyak kalimat.
- "headline" = teks layar singkat (maks 6 kata); bungkus 1-2 kata penting dengan tanda * (contoh: "Malam yang *tak terlupa*").

ATURAN VISUAL (art direction)
- Semua gambar harus KONSISTEN: tokoh yang sama, pakaian & ciri yang sama, dunia yang sama, palet warna sama.
- "characters" = daftar tokoh tetap. "look" ditulis dalam BAHASA INGGRIS, sangat spesifik & TETAP
  (umur, rambut, wajah, pakaian + warna, aksesori) agar bisa disalin ke setiap adegan.
- "image_prompt" tiap adegan: BAHASA INGGRIS, 1-3 kalimat: aksi, ekspresi, latar, pencahayaan, sudut kamera,
  komposisi vertikal. JANGAN tulis nama gaya seni di sini (gaya ditambahkan otomatis). Tanpa teks/huruf di gambar.
  Cantumkan nama tokoh yang muncul di field "characters" adegan tersebut.
- "camera" pilih dari: zoom_in, zoom_out, pan_left, pan_right, pan_up, pan_down, diag (sesuai emosi adegan).
- "transition" = transisi dari adegan ini ke adegan berikutnya, pilih BERVARIASI dari daftar:
  %TRANS%  (adegan terakhir boleh "fade").
- "fx" = efek motion graphic animasi yang cocok dengan ISI adegan (maks 2, dari: %FX%). Contoh: hujan->rain,
  badai->rain+lightning, hutan malam->fireflies, ajaib->sparkles, api/perapian->embers, misteri->fog,
  cahaya masuk->rays, perayaan->confetti, cinta->hearts, kejar-kejaran/tegang->speedlines, air->ripple,
  musim gugur->leaves, dingin->snow. Variasikan antar adegan; kosongkan [] jika tidak perlu.
- "grade" = pewarnaan suasana, pilih: %GRADES% (mis. night untuk malam, warm untuk hangat, mono untuk sedih).
- "callout" = teks sangat singkat (angka / kata kunci, maks 3 kata) yang tampil sebagai lencana animasi;
  isi di sekitar 1 dari 3 adegan, selain itu "".
- "theme" pilih satu: %THEMES% (menentukan warna & efek partikel motion graphic).
- "style.key" pilih satu: %STYLES%; "style.palette" = deskripsi palet warna konsisten dalam bahasa Inggris.

Balas HANYA JSON dengan struktur:
{"title":"","logline":"","genre":"","theme":"dongeng","narrator":"arahan suara narator: gaya, tempo, emosi, jeda",
 "reels_strategy":{"angle":"","hook_concept":"","retention_plan":"","engagement_trigger":"","caption":""},
 "style":{"key":"cartoon2d","palette":"warm amber and deep teal palette"},
 "characters":[{"name":"Raka","look":"10-year-old boy, short messy black hair, round glasses, red hoodie, yellow backpack"}],
 "scenes":[{"title":"judul adegan","narration":"teks narasi","headline":"teks *layar*","image_prompt":"...",
   "characters":["Raka"],"camera":"zoom_in","transition":"fade","mood":"tegang","duration":3.5,
   "fx":["fireflies"],"grade":"night","callout":""}]}"""

    val TTS_VOICES = linkedMapOf(
        "female" to ("Perempuan" to "Kore"),
        "male" to ("Laki-laki" to "Orus")
    )

    val THEME_VOICE_STYLES = mapOf(
        "dongeng" to "hangat, lembut, ekspresif, dan memikat seperti pendongeng cerita",
        "petualangan" to "bersemangat, dinamis, bertenaga, dan penuh rasa ingin tahu",
        "misteri" to "tenang, penuh teka-teki, sedikit tertahan, dan membangun rasa penasaran",
        "horor" to "mencekam, rendah, lambat, tegang, dan bernuansa menyeramkan",
        "romansa" to "lembut, hangat, intim, dan penuh perasaan tulus",
        "komedi" to "ceria, ringan, ekspresif, dan jenaka",
        "scifi" to "tegas, jernih, modern, dan bernuansa futuristik",
        "inspiratif" to "tulus, menyentuh hati, optimis, dan membangkitkan semangat",
        "melankolis" to "sendu, pelan, halus, dan penuh empati emosional",
        "sejarah" to "berwibawa, tenang, mantap, dan bergaya dokumenter"
    )
}

data class ProviderConfig(
    val label: String,
    val key: String = "",
    val model: String = "",
    val baseUrl: String? = null
)

data class CloudflareConfig(
    val accountId: String = "",
    val token: String = "",
    val model: String = "@cf/black-forest-labs/flux-1-schnell",
    val steps: Int = 4
)

data class GeminiImageConfig(
    val model: String = "gemini-nano-banana-2.1"
)

data class OpenRouterImageConfig(
    val model: String = "google/gemini-2.5-flash-image-preview"
)

data class AppSettings(
    val provider: String = "gemini",
    val providers: Map<String, ProviderConfig> = defaultProviders(),
    val cf: CloudflareConfig = CloudflareConfig(),
    val imageProvider: String = "cloudflare",
    val gimg: GeminiImageConfig = GeminiImageConfig(),
    val orimg: OpenRouterImageConfig = OpenRouterImageConfig(),
    val quality: String = "normal",
    val layout: String = "auto",
    val brand: String = "",
    val musicVolume: Float = 0.14f,
    val intro: Boolean = true,
    val outro: Boolean = true,
    val outroTitle: String = "TAMAT",
    val outroSub: String = "Ikuti untuk cerita berikutnya"
) {
    companion object {
        fun defaultProviders(): Map<String, ProviderConfig> = linkedMapOf(
            "gemini" to ProviderConfig("Google Gemini", "", "gemini-2.5-flash", null),
            "groq" to ProviderConfig("Groq", "", "openai/gpt-oss-120b", "https://api.groq.com/openai/v1"),
            "openrouter" to ProviderConfig("OpenRouter", "", "google/gemma-3-27b-it", "https://openrouter.ai/api/v1"),
            "custom" to ProviderConfig("Kustom (OpenAI-compatible)", "", "", "")
        )
    }
}

data class StoryIdea(
    val title: String,
    val logline: String,
    val genre: String,
    val hook: String
)

data class StyleConfig(
    val key: String = "cartoon2d",
    val prompt: String = StudioConstants.IMG_STYLES["cartoon2d"]!!.prompt,
    val extra: String = ""
)

data class StoryCharacter(
    val name: String,
    val look: String
)

data class AudioCut(
    val start: Double,
    val dur: Double
)

data class ScenePlan(
    val id: Int,
    val title: String,
    val narration: String,
    val headline: String = "",
    val imagePrompt: String = "",
    val characters: List<String> = emptyList(),
    val camera: String = "zoom_in",
    val transition: String = "fade",
    val mood: String = "",
    val fx: List<String> = emptyList(),
    val grade: String = "none",
    val callout: String = "",
    val duration: Double = 4.0,
    val image: String? = null,
    val audio: String? = null,
    val acut: AudioCut? = null
)

data class ReelsStrategy(
    val angle: String = "",
    val hookConcept: String = "",
    val retentionPlan: String = "",
    val engagementTrigger: String = "",
    val caption: String = ""
) {
    val hasContent: Boolean
        get() = angle.isNotBlank() || hookConcept.isNotBlank() ||
            retentionPlan.isNotBlank() || engagementTrigger.isNotBlank() || caption.isNotBlank()
}

data class StoryPlan(
    val title: String,
    val logline: String = "",
    val genre: String = "",
    val theme: String = "dongeng",
    val narrator: String = "",
    val reelsStrategy: ReelsStrategy = ReelsStrategy(),
    val style: StyleConfig = StyleConfig(),
    val characters: List<StoryCharacter> = emptyList(),
    val scenes: List<ScenePlan> = emptyList()
)

data class ProjectOptions(
    val target: Int = 45,
    val lang: String = "Indonesia",
    val style: String = "auto",
    val tone: String = "",
    val provider: String = "",
    val density: String = "padat"
)

data class ProjectData(
    val id: String,
    val name: String,
    val created: String,
    val idea: String,
    val opts: ProjectOptions = ProjectOptions(),
    val plan: StoryPlan? = null,
    val fullAudio: String? = null,
    val bgm: String? = null,
    val refImage: String? = null,
    val seed: Int = 1,
    val ttsVoice: String = "female"
)

data class ProjectSummary(
    val id: String,
    val name: String,
    val created: String,
    val scenes: Int,
    val hasVideo: Boolean
)

data class JobStatus(
    val state: String = "idle", // idle | running | done | error
    val progress: Int = 0,
    val message: String = "",
    val errors: Map<String, String> = emptyMap(),
    val done: Int = 0,
    val hasVideo: Boolean = false
)

class AiException(message: String) : Exception(message)

fun hexToColorInt(hex: String): Int {
    val clean = hex.trim().removePrefix("#")
    val rgb = clean.toLongOrNull(16) ?: 0xFFFFFFL
    return (0xFF000000L or rgb).toInt()
}

fun wordsOf(text: String?): Int {
    if (text.isNullOrBlank()) return 0
    return text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.size
}

fun speechWeights(text: String): Pair<List<String>, List<Int>> {
    val ws = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val out = ws.map { w ->
        var x = w.length + 2
        val last = w.lastOrNull()
        if (last == '.' || last == '?' || last == '!' || last == '…') {
            x += 7
        } else if (last == ',' || last == ';' || last == ':') {
            x += 3
        }
        x
    }
    return ws to out
}

fun finalPrompt(plan: StoryPlan, sc: ScenePlan): String {
    val st = plan.style
    val looks = plan.characters
        .filter { sc.characters.contains(it.name) }
        .map { "${it.name}: ${it.look}" }
    val parts = mutableListOf(st.prompt, sc.imagePrompt)
    if (looks.isNotEmpty()) {
        parts.add("Characters (keep their appearance identical in every scene) - ${looks.joinToString("; ")}")
    }
    if (st.extra.isNotBlank()) {
        parts.add(st.extra)
    }
    parts.add("vertical composition, single clear scene, no text, no letters, no watermark")
    return parts.map { it.trim().trimEnd('.') }
        .filter { it.isNotEmpty() }
        .joinToString(". ")
        .take(1900)
}

fun parseReelsStrategy(raw: JSONObject?): ReelsStrategy {
    if (raw == null) return ReelsStrategy()
    return ReelsStrategy(
        angle = raw.optString("angle", "").trim(),
        hookConcept = raw.optString("hook_concept", "").trim(),
        retentionPlan = raw.optString("retention_plan", "").trim(),
        engagementTrigger = raw.optString("engagement_trigger", "").trim(),
        caption = raw.optString("caption", "").trim()
    )
}

fun reelsStrategyToJson(strategy: ReelsStrategy): JSONObject = JSONObject().apply {
    put("angle", strategy.angle)
    put("hook_concept", strategy.hookConcept)
    put("retention_plan", strategy.retentionPlan)
    put("engagement_trigger", strategy.engagementTrigger)
    put("caption", strategy.caption)
}

fun normalizePlan(
    raw: JSONObject,
    opts: ProjectOptions,
    prev: StoryPlan? = null,
    researchFallback: ReelsStrategy? = null
): StoryPlan {
    val rawTheme = raw.optString("theme", "")
    val theme = if (rawTheme in StudioConstants.THEMES) rawTheme else "dongeng"
    val rs = raw.optJSONObject("style")
    val chosen = opts.style
    val rsKey = rs?.optString("key", "") ?: ""
    val key = when {
        chosen in StudioConstants.IMG_STYLES -> chosen
        rsKey in StudioConstants.IMG_STYLES -> rsKey
        else -> "cartoon2d"
    }
    val style = StyleConfig(
        key = key,
        prompt = StudioConstants.IMG_STYLES[key]!!.prompt,
        extra = (rs?.optString("palette", "") ?: "").take(200)
    )

    val chars = mutableListOf<StoryCharacter>()
    val rawChars = raw.optJSONArray("characters")
    if (rawChars != null) {
        for (i in 0 until rawChars.length()) {
            val c = rawChars.optJSONObject(i) ?: continue
            val name = c.optString("name", "").trim()
            val look = c.optString("look", "").trim()
            if (name.isNotEmpty() && look.isNotEmpty()) {
                chars.add(StoryCharacter(name, look))
            }
        }
    }
    val names = chars.map { it.name }.toSet()

    val scenes = mutableListOf<ScenePlan>()
    var prevTr: String? = null
    var rot = 0
    val rawScenes = raw.optJSONArray("scenes")
    if (rawScenes != null) {
        for (i in 0 until rawScenes.length()) {
            val s = rawScenes.optJSONObject(i) ?: continue
            val narr = s.optString("narration", "").trim()
            if (narr.isEmpty()) continue

            var tr = s.optString("transition", "")
            if (tr !in StudioConstants.TRANSITIONS || tr == prevTr) {
                tr = StudioConstants.TR_ROTATE[rot % StudioConstants.TR_ROTATE.size]
                if (tr == prevTr) {
                    rot++
                    tr = StudioConstants.TR_ROTATE[rot % StudioConstants.TR_ROTATE.size]
                }
            }
            rot++
            prevTr = tr

            var cam = s.optString("camera", "")
            if (cam !in StudioConstants.CAMERAS) {
                cam = StudioConstants.CAMERAS[i % StudioConstants.CAMERAS.size]
            }
            if (scenes.isNotEmpty() && cam == scenes.last().camera) {
                val idx = StudioConstants.CAMERAS.indexOf(cam)
                cam = StudioConstants.CAMERAS[(idx + 1 + i) % StudioConstants.CAMERAS.size]
            }

            val fxList = mutableListOf<String>()
            val fxArr = s.optJSONArray("fx")
            if (fxArr != null) {
                for (j in 0 until fxArr.length()) {
                    val f = fxArr.optString(j, "")
                    if (f in StudioConstants.FX_LIST && fxList.size < 2) fxList.add(f)
                }
            } else {
                val fxStr = s.optString("fx", "")
                if (fxStr in StudioConstants.FX_LIST) fxList.add(fxStr)
            }

            val rawGrade = s.optString("grade", "none")
            val grade = if (rawGrade in StudioConstants.GRADES) rawGrade else "none"

            val durRaw = s.optDouble("duration", 0.0)
            val durValid = if (!durRaw.isNaN() && durRaw >= 1.5) durRaw else max(2.0, wordsOf(narr) / 2.5 + 0.5)
            val roundedDur = round(durValid * 10.0) / 10.0

            val scChars = mutableListOf<String>()
            val scCharsArr = s.optJSONArray("characters")
            if (scCharsArr != null) {
                for (j in 0 until scCharsArr.length()) {
                    val n = scCharsArr.optString(j, "")
                    if (n in names) scChars.add(n)
                }
            }

            val id = scenes.size + 1
            val rawTitle = s.optString("title", "").trim().ifEmpty { "Adegan $id" }.take(60)
            scenes.add(
                ScenePlan(
                    id = id,
                    title = rawTitle,
                    narration = narr,
                    headline = s.optString("headline", "").trim().take(80),
                    imagePrompt = s.optString("image_prompt", "").trim(),
                    characters = scChars,
                    camera = cam,
                    transition = tr,
                    mood = s.optString("mood", "").take(30),
                    fx = fxList,
                    grade = grade,
                    callout = s.optString("callout", "").trim().take(24),
                    duration = roundedDur
                )
            )
        }
    }

    if (scenes.isEmpty()) {
        throw AiException("AI tidak menghasilkan adegan. Coba ulangi.")
    }

    val parsedStrategy = parseReelsStrategy(raw.optJSONObject("reels_strategy"))
    val fallbackStrategy = researchFallback ?: prev?.reelsStrategy ?: ReelsStrategy()
    val mergedStrategy = ReelsStrategy(
        angle = parsedStrategy.angle.ifBlank { fallbackStrategy.angle },
        hookConcept = parsedStrategy.hookConcept.ifBlank { fallbackStrategy.hookConcept },
        retentionPlan = parsedStrategy.retentionPlan.ifBlank { fallbackStrategy.retentionPlan },
        engagementTrigger = parsedStrategy.engagementTrigger.ifBlank { fallbackStrategy.engagementTrigger },
        caption = parsedStrategy.caption.ifBlank { fallbackStrategy.caption }
    )

    var plan = StoryPlan(
        title = raw.optString("title", "").ifBlank { "Cerita tanpa judul" }.take(90),
        logline = raw.optString("logline", ""),
        genre = raw.optString("genre", ""),
        theme = theme,
        narrator = raw.optString("narrator", ""),
        reelsStrategy = mergedStrategy,
        style = style,
        characters = chars,
        scenes = scenes
    )

    if (prev != null) {
        val imgByPrompt = prev.scenes.mapNotNull { sc ->
            sc.image?.let { sc.imagePrompt to it }
        }.toMap()
        val audByText = prev.scenes.mapNotNull { sc ->
            sc.audio?.let { sc.narration to it }
        }.toMap()
        plan = plan.copy(
            style = prev.style,
            scenes = plan.scenes.map { sc ->
                sc.copy(
                    image = imgByPrompt[sc.imagePrompt],
                    audio = audByText[sc.narration]
                )
            }
        )
    }
    return plan
}

fun stripMediaToJson(plan: StoryPlan): JSONObject {
    val obj = JSONObject()
    obj.put("title", plan.title)
    obj.put("logline", plan.logline)
    obj.put("genre", plan.genre)
    obj.put("theme", plan.theme)
    obj.put("narrator", plan.narrator)
    if (plan.reelsStrategy.hasContent) {
        obj.put("reels_strategy", reelsStrategyToJson(plan.reelsStrategy))
    }
    obj.put("style", JSONObject().apply {
        put("key", plan.style.key)
        put("prompt", plan.style.prompt)
        put("extra", plan.style.extra)
    })
    obj.put("characters", JSONArray().apply {
        plan.characters.forEach { c ->
            put(JSONObject().apply {
                put("name", c.name)
                put("look", c.look)
            })
        }
    })
    obj.put("scenes", JSONArray().apply {
        plan.scenes.forEach { s ->
            put(JSONObject().apply {
                put("title", s.title)
                put("narration", s.narration)
                put("headline", s.headline)
                put("image_prompt", s.imagePrompt)
                put("characters", JSONArray(s.characters))
                put("camera", s.camera)
                put("transition", s.transition)
                put("mood", s.mood)
                put("fx", JSONArray(s.fx))
                put("grade", s.grade)
                put("callout", s.callout)
                put("duration", s.duration)
            })
        }
    })
    return obj
}
