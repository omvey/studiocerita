package com.example.network

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.data.StudioRepository
import com.example.media.AudioProcessor
import com.example.model.AiException
import com.example.model.AppSettings
import com.example.model.ProjectData
import com.example.model.ReelsStrategy
import com.example.model.StoryIdea
import com.example.model.StoryPlan
import com.example.model.StudioConstants
import com.example.model.normalizePlan
import com.example.model.parseReelsStrategy
import com.example.model.reelsStrategyToJson
import com.example.model.stripMediaToJson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

class AiService(private val repo: StudioRepository) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(240, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun extractJson(text: String?): JSONObject {
        var cleaned = (text ?: "").trim()
        cleaned = cleaned.replace(Regex("(?m)^```(?:json)?|```$"), "").trim()
        val a = cleaned.indexOf('{')
        val b = cleaned.lastIndexOf('}')
        if (a < 0 || b < 0 || b <= a) {
            throw AiException("Jawaban AI bukan JSON. Coba ulangi atau ganti model.")
        }
        return try {
            JSONObject(cleaned.substring(a, b + 1))
        } catch (e: Exception) {
            throw AiException("JSON dari AI rusak (${e.message}). Coba ulangi.")
        }
    }

    fun callAi(
        settings: AppSettings,
        system: String,
        userText: String,
        temperature: Double = 0.85,
        retrySlug: Boolean = false
    ): String {
        val name = settings.provider
        val cfg = settings.providers[name] ?: throw AiException("Penyedia AI tidak dikenal.")
        if (cfg.key.isBlank()) {
            throw AiException("API key ${cfg.label} belum diisi di menu Pengaturan (⚙).")
        }
        if (cfg.model.isBlank()) {
            throw AiException("Nama model belum diisi di Pengaturan.")
        }

        var statusCode = 0
        var respBody = ""
        for (attempt in 0 until 3) {
            val req = if (name == "gemini") {
                val body = JSONObject().apply {
                    put("system_instruction", JSONObject().apply {
                        put("parts", JSONArray().put(JSONObject().put("text", system)))
                    })
                    put("contents", JSONArray().put(JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().put(JSONObject().put("text", userText)))
                    }))
                    put("generationConfig", JSONObject().apply {
                        put("temperature", temperature)
                        put("responseMimeType", "application/json")
                        put("maxOutputTokens", 8192)
                    })
                }
                val url = "https://generativelanguage.googleapis.com/v1beta/models/${cfg.model}:generateContent"
                Request.Builder()
                    .url(url)
                    .addHeader("x-goog-api-key", cfg.key)
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
            } else {
                val base = (cfg.baseUrl ?: "").trim().trimEnd('/')
                if (base.isEmpty()) throw AiException("Base URL belum diisi di Pengaturan.")
                val body = JSONObject().apply {
                    put("model", cfg.model)
                    put("temperature", temperature)
                    put("max_tokens", 7000)
                    put("messages", JSONArray().apply {
                        put(JSONObject().put("role", "system").put("content", system))
                        put(JSONObject().put("role", "user").put("content", userText))
                    })
                    if (attempt == 0) {
                        put("response_format", JSONObject().put("type", "json_object"))
                    }
                }
                Request.Builder()
                    .url("$base/chat/completions")
                    .addHeader("Authorization", "Bearer ${cfg.key}")
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
            }

            try {
                client.newCall(req).execute().use { resp ->
                    statusCode = resp.code
                    respBody = resp.body?.string() ?: ""
                }
            } catch (e: IOException) {
                if (attempt < 2) {
                    Thread.sleep((4000L * (attempt + 1)))
                    continue
                }
                throw AiException("Koneksi gagal: ${e.message}")
            }

            if (statusCode in listOf(429, 500, 502, 503) && attempt < 2) {
                Thread.sleep(4000L * (attempt + 1))
                continue
            }
            if (statusCode == 400 && name != "gemini" && attempt == 0) {
                continue
            }
            break
        }

        if (statusCode != 200) {
            var msg = respBody.take(300)
            try {
                val errObj = JSONObject(respBody).opt("error")
                msg = when (errObj) {
                    is JSONObject -> errObj.optString("message", msg)
                    else -> errObj?.toString() ?: msg
                }
            } catch (_: Exception) {
            }

            val slugMatch = Regex("""slug instead:\s*([\w\-./:]+)""").find(msg)
            if (slugMatch != null && !retrySlug) {
                val newSlug = slugMatch.groupValues[1].trimEnd('.')
                val updatedProviders = settings.providers.toMutableMap()
                updatedProviders[name] = cfg.copy(model = newSlug)
                val updated = settings.copy(providers = updatedProviders)
                try {
                    repo.saveSettings(updated)
                } catch (_: Exception) {
                }
                return callAi(updated, system, userText, temperature, retrySlug = true)
            }

            val low = msg.lowercase()
            val hint = if (statusCode in listOf(400, 404) && listOf(
                    "decommission", "deprecat", "not found", "does not exist", "unavailable", "no endpoints"
                ).any { it in low }
            ) {
                " → Model ini tidak tersedia lagi. Buka ⚙ Pengaturan, tekan 'Cek daftar model', pilih model lain."
            } else ""
            throw AiException("${cfg.label} error $statusCode: $msg$hint")
        }

        return try {
            val j = JSONObject(respBody)
            if (name == "gemini") {
                val parts = j.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts")
                buildString {
                    for (i in 0 until parts.length()) {
                        append(parts.getJSONObject(i).optString("text", ""))
                    }
                }
            } else {
                j.getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content")
            }
        } catch (_: Exception) {
            throw AiException("Respons AI kosong atau diblokir. Coba ulangi / ubah ide.")
        }
    }

    fun generateIdeas(
        settings: AppSettings,
        text: String,
        lang: String,
        target: Int,
        tone: String,
        providerOverride: String?
    ): List<StoryIdea> {
        val active = if (!providerOverride.isNullOrBlank() && providerOverride in settings.providers) {
            settings.copy(provider = providerOverride)
        } else settings

        val user = buildString {
            appendLine("Bahasa: $lang")
            appendLine("Durasi video: ±$target detik")
            appendLine("Genre/nuansa yang diinginkan: ${tone.ifBlank { "bebas, buat beragam" }}")
            appendLine("Petunjuk dari pengguna (boleh kosong): ${text.ifBlank { "-" }}")
            append("Acak: ${Random.nextInt(1000, 9999)}")
        }
        val j = extractJson(callAi(active, StudioConstants.IDEA_SYS, user, temperature = 1.0))
        val arr = j.optJSONArray("ideas") ?: throw AiException("AI tidak memberi ide. Coba lagi.")
        val ideas = mutableListOf<StoryIdea>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val title = item.optString("title", "").trim()
            if (title.isNotEmpty()) {
                ideas.add(
                    StoryIdea(
                        title = title,
                        logline = item.optString("logline", ""),
                        genre = item.optString("genre", ""),
                        hook = item.optString("hook", "")
                    )
                )
            }
        }
        if (ideas.isEmpty()) throw AiException("AI tidak memberi ide. Coba lagi.")
        return ideas.take(8)
    }

    fun researchReelsStrategy(
        settings: AppSettings,
        project: ProjectData,
        instruction: String? = null
    ): ReelsStrategy {
        val provOverride = project.opts.provider
        val active = if (provOverride.isNotBlank() && provOverride in settings.providers) {
            settings.copy(provider = provOverride)
        } else settings

        val o = project.opts
        val styleTxt = StudioConstants.IMG_STYLES[o.style]?.label ?: "otomatis menyesuaikan cerita"
        val sec = StudioConstants.DENSITY[o.density] ?: 3.5
        val nsc = max(5, min(30, (o.target / sec).roundToInt()))
        val instr = (instruction ?: "").trim()

        val user = buildString {
            appendLine("IDE / TOPIK PENGGUNA:")
            appendLine(project.idea)
            appendLine()
            appendLine("TARGET PLATFORM: Facebook Reels (video vertikal 9:16)")
            appendLine("- Durasi target: ${o.target} detik (±$nsc adegan)")
            appendLine("- Bahasa narasi & caption: ${o.lang}")
            appendLine("- Gaya visual: $styleTxt")
            appendLine("- Nuansa/genre tambahan: ${o.tone.ifBlank { "-" }}")
            if (instr.isNotEmpty()) {
                appendLine("- Fokus revisi yang diminta pengguna: $instr")
            }
            appendLine()
            append("Lakukan riset strategi Facebook Reels paling optimal sekarang.")
        }

        val raw = extractJson(callAi(active, StudioConstants.REELS_RESEARCH_SYS, user, temperature = 0.8))
        return parseReelsStrategy(raw)
    }

    fun generateOrRevisePlan(
        settings: AppSettings,
        project: ProjectData,
        instruction: String? = null,
        onStageProgress: ((String) -> Unit)? = null
    ): StoryPlan {
        val provOverride = project.opts.provider
        val active = if (provOverride.isNotBlank() && provOverride in settings.providers) {
            settings.copy(provider = provOverride)
        } else settings

        val o = project.opts
        val styleTxt = StudioConstants.IMG_STYLES[o.style]?.label
            ?: "pilihkan yang paling cocok dengan cerita"
        val instr = (instruction ?: "").trim()
        val existingPlan = project.plan

        val research: ReelsStrategy = if (instr.isEmpty() || existingPlan == null || !existingPlan.reelsStrategy.hasContent) {
            onStageProgress?.invoke("Tahap 1/2: AI meriset audiens, hook & retensi Facebook Reels…")
            researchReelsStrategy(active, project, instr.takeIf { it.isNotEmpty() })
        } else {
            existingPlan.reelsStrategy
        }

        onStageProgress?.invoke("Tahap 2/2: AI menyusun naskah & storyboard berbasis riset…")

        val sysMsg = StudioConstants.PLAN_SYS
            .replace("%TRANS%", StudioConstants.TRANSITIONS.joinToString(", "))
            .replace("%THEMES%", StudioConstants.THEMES.keys.joinToString(", "))
            .replace("%STYLES%", StudioConstants.IMG_STYLES.keys.joinToString(", "))
            .replace("%FX%", StudioConstants.FX_LIST.joinToString(", "))
            .replace("%GRADES%", StudioConstants.GRADES.joinToString(", "))

        val researchJson = reelsStrategyToJson(research).toString()

        val user = if (instr.isNotEmpty() && existingPlan != null) {
            "BRIEF RISET FACEBOOK REELS:\n" + researchJson +
                "\n\nRENCANA SAAT INI (JSON):\n" + stripMediaToJson(existingPlan).toString() +
                "\n\nPERMINTAAN REVISI DARI PENGGUNA:\n" + instr +
                "\n\nKeluarkan rencana LENGKAP yang sudah direvisi, struktur JSON sama (perbarui juga reels_strategy jika alur berubah). " +
                "Bahasa narasi: ${o.lang}. Durasi target: ±${o.target} detik."
        } else {
            val sec = StudioConstants.DENSITY[o.density] ?: 3.5
            val nsc = max(5, min(30, (o.target / sec).roundToInt()))
            "IDE CERITA:\n${project.idea}\n\n" +
                "BRIEF RISET FACEBOOK REELS (WAJIB DIJADIKAN ACUAN UTAMA NASKAH):\n$researchJson\n\n" +
                "PARAMETER:\n- Durasi target: ${o.target} detik\n" +
                "- Jumlah adegan: $nsc (±1), sekitar ${sec} detik per adegan, 1 kalimat pendek per adegan\n" +
                "- Bahasa narasi: ${o.lang}\n- Gaya visual: $styleTxt\n" +
                "- Nuansa/genre tambahan: ${o.tone.ifBlank { "-" }}\n\nBuat rancangan lengkap berbasis riset sekarang."
        }

        val raw = extractJson(callAi(active, sysMsg, user, temperature = 0.85))
        return normalizePlan(raw, o, if (instr.isNotEmpty()) existingPlan else null, researchFallback = research)
    }

    fun geminiListModels(key: String, onlyImage: Boolean = false): List<String> {
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200")
            .addHeader("x-goog-api-key", key)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string() ?: ""
            if (resp.code != 200) {
                throw AiException("Gagal ambil daftar model (${resp.code})")
            }
            val models = JSONObject(body).optJSONArray("models") ?: JSONArray()
            val ids = mutableListOf<String>()
            for (i in 0 until models.length()) {
                val m = models.optJSONObject(i) ?: continue
                val methods = m.optJSONArray("supportedGenerationMethods") ?: continue
                var supportsGenerate = false
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") supportsGenerate = true
                }
                if (supportsGenerate) {
                    val id = m.optString("name", "").substringAfter('/')
                    if (!onlyImage || "image" in id || "banana" in id) {
                        ids.add(id)
                    }
                }
            }
            return ids
        }
    }

    fun listModels(
        settings: AppSettings,
        providerName: String,
        keyOverride: String?,
        baseUrlOverride: String?,
        onlyImage: Boolean = false
    ): List<String> {
        val cfg = settings.providers[providerName]
        val key = keyOverride?.takeIf { it.isNotBlank() } ?: cfg?.key ?: ""
        if (key.isBlank()) throw AiException("Isi API key dulu.")

        if (providerName == "gemini") {
            return geminiListModels(key, onlyImage)
        }
        val base = (baseUrlOverride?.takeIf { it.isNotBlank() } ?: cfg?.baseUrl ?: "").trim().trimEnd('/')
        if (base.isEmpty()) throw AiException("Base URL belum diisi.")

        val req = Request.Builder()
            .url("$base/models")
            .addHeader("Authorization", "Bearer $key")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string() ?: ""
            if (resp.code != 200) throw AiException("Gagal ambil daftar model (${resp.code})")
            val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
            val ids = mutableListOf<String>()
            for (i in 0 until data.length()) {
                val id = data.optJSONObject(i)?.optString("id", "") ?: ""
                if (id.isNotEmpty()) ids.add(id)
            }
            return ids.sorted()
        }
    }

    private fun pickImageModel(ids: List<String>): String? {
        val prefs = listOf("banana-2.1", "3.1-flash-image", "banana-2", "flash-image", "3-pro-image", "image")
        for (pref in prefs) {
            for (id in ids) {
                if (pref in id && "lite" !in id) return id
            }
        }
        return ids.firstOrNull()
    }

    fun cfGenerate(settings: AppSettings, prompt: String, seed: Int? = null, stepsOverride: Int? = null): Bitmap {
        val cf = settings.cf
        val acc = cf.accountId.trim()
        val tok = cf.token.trim()
        val model = cf.model.trim()
        if (acc.isEmpty() || tok.isEmpty()) {
            throw AiException("Cloudflare Account ID / API Token belum diisi di ⚙ Pengaturan.")
        }
        val url = "https://api.cloudflare.com/client/v4/accounts/$acc/ai/run/$model"
        val steps = (stepsOverride ?: cf.steps).coerceIn(1, 8)
        val body = JSONObject().apply {
            put("prompt", prompt.take(1900))
            if ("flux" in model) {
                put("steps", steps)
            } else {
                put("width", 768)
                put("height", 1344)
                put("negative_prompt", StudioConstants.NEG_PROMPT)
                put("num_steps", if ("lightning" in model) steps else 20)
                if ("lightning" !in model) put("guidance", 7.5)
                if (seed != null) put("seed", (seed and 0x7fffffff))
            }
        }

        val tried = mutableSetOf<String>()
        var attempt = 0
        var statusCode = 0
        var contentType = ""
        var rawBytes = ByteArray(0)

        while (attempt < 7) {
            attempt++
            val req = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $tok")
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    statusCode = resp.code
                    contentType = resp.header("content-type", "") ?: ""
                    rawBytes = resp.body?.bytes() ?: ByteArray(0)
                }
            } catch (e: IOException) {
                if (attempt >= 5) throw AiException("Koneksi ke Cloudflare gagal: ${e.message}")
                Thread.sleep(4000L)
                continue
            }

            if (statusCode in listOf(429, 500, 502, 503, 504) && attempt < 5) {
                Thread.sleep(6000L * attempt)
                continue
            }

            val respText = if (!contentType.startsWith("image/")) rawBytes.toString(Charsets.UTF_8) else ""
            if (statusCode == 400 && ("unevaluated" in respText || "not allowed" in respText)) {
                val badKeys = Regex("'/(\\w+)'").findAll(respText)
                    .map { it.groupValues[1] }
                    .filter { body.has(it) && it != "prompt" }
                    .toList()
                if (badKeys.isNotEmpty()) {
                    for (k in badKeys) {
                        val v = body.remove(k)
                        val alt = when (k) {
                            "num_steps" -> "steps"
                            "steps" -> "num_steps"
                            else -> null
                        }
                        if (alt != null && k !in tried && !body.has(alt)) {
                            body.put(alt, v)
                        }
                        tried.add(k)
                    }
                    continue
                }
            }
            break
        }

        val imageBytes: ByteArray = if (statusCode == 200 && contentType.startsWith("image/")) {
            rawBytes
        } else {
            val txt = rawBytes.toString(Charsets.UTF_8)
            val j = try {
                JSONObject(txt)
            } catch (_: Exception) {
                throw AiException("Cloudflare error $statusCode: ${txt.take(200)}")
            }
            if (statusCode != 200 || !j.optBoolean("success", true)) {
                val errs = j.optJSONArray("errors")
                val errMsgs = mutableListOf<String>()
                if (errs != null) {
                    for (i in 0 until errs.length()) {
                        val e = errs.opt(i)
                        errMsgs.add(if (e is JSONObject) e.optString("message", e.toString()) else e.toString())
                    }
                }
                var msg = errMsgs.joinToString("; ").ifBlank { txt.take(200) }
                if (statusCode in listOf(401, 403)) {
                    msg += " → cek API Token (butuh izin Workers AI) dan Account ID."
                }
                if ("3030" in msg || "nsfw" in msg.lowercase()) {
                    msg += " → prompt ditolak filter, ubah deskripsi adegan."
                }
                throw AiException("Cloudflare error $statusCode: $msg")
            }
            val res = j.opt("result")
            val b64 = when (res) {
                is JSONObject -> res.optString("image", "")
                is String -> res
                else -> ""
            }
            if (b64.isEmpty()) throw AiException("Cloudflare tidak mengembalikan gambar.")
            Base64.decode(b64, Base64.DEFAULT)
        }

        return BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
            ?: throw AiException("Data gambar dari Cloudflare tidak bisa dibaca.")
    }

    private fun jpegBase64(bmp: Bitmap, side: Int = 1024): String {
        val scale = min(1f, min(side.toFloat() / bmp.width, side.toFloat() / bmp.height))
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bmp
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 88, baos)
        if (scaled !== bmp) scaled.recycle()
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    fun geminiImage(
        settings: AppSettings,
        prompt: String,
        refs: List<Bitmap>? = null,
        retryModel: Boolean = false
    ): Bitmap {
        val key = settings.providers["gemini"]?.key?.trim() ?: ""
        if (key.isEmpty()) {
            throw AiException("API key Gemini belum diisi di ⚙ Pengaturan (dipakai juga untuk Nano Banana).")
        }
        val model = settings.gimg.model.trim().ifEmpty { "gemini-nano-banana-2.1" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

        val parts = JSONArray()
        var text = prompt
        if (!refs.isNullOrEmpty()) {
            refs.take(2).forEach { im ->
                parts.put(JSONObject().put("inline_data", JSONObject().apply {
                    put("mime_type", "image/jpeg")
                    put("data", jpegBase64(im))
                }))
            }
            text = "The attached reference image(s) show the recurring characters and the exact art style. Keep the same " +
                "characters (face, hair, clothes, colors) and EXACTLY the same art style, line quality and palette. " +
                "Draw this NEW scene (do not copy the reference composition): $prompt"
        }
        parts.put(JSONObject().put("text", text))

        val genCfg = JSONObject().apply {
            put("responseModalities", JSONArray().put("IMAGE"))
            put("imageConfig", JSONObject().put("aspectRatio", "9:16"))
        }
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", parts)
            }))
            put("generationConfig", genCfg)
        }

        var attempt = 0
        var statusCode = 0
        var respText = ""
        while (attempt < 6) {
            attempt++
            val req = Request.Builder()
                .url(url)
                .addHeader("x-goog-api-key", key)
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    statusCode = resp.code
                    respText = resp.body?.string() ?: ""
                }
            } catch (e: IOException) {
                if (attempt >= 4) throw AiException("Koneksi ke Gemini gagal: ${e.message}")
                Thread.sleep(4000L)
                continue
            }

            if (statusCode in listOf(429, 500, 502, 503, 504) && attempt < 4) {
                Thread.sleep(7000L * attempt)
                continue
            }
            val low = respText.lowercase()
            val modArr = genCfg.optJSONArray("responseModalities")
            if (statusCode == 400 && "modalit" in low && modArr != null && modArr.length() == 1 && modArr.optString(0) == "IMAGE") {
                genCfg.put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
                continue
            }
            if (statusCode == 400 && ("imageconfig" in low || "aspect" in low) && genCfg.has("imageConfig")) {
                genCfg.remove("imageConfig")
                continue
            }
            break
        }

        val j = try {
            JSONObject(respText)
        } catch (_: Exception) {
            throw AiException("Gemini error $statusCode: ${respText.take(200)}")
        }

        if (statusCode != 200) {
            val msg = j.optJSONObject("error")?.optString("message", respText.take(250)) ?: respText.take(250)
            if (statusCode in listOf(404, 400) && !retryModel && ("not found" in msg.lowercase() || "not supported" in msg.lowercase())) {
                val newModel = try {
                    pickImageModel(geminiListModels(key, onlyImage = true))
                } catch (_: Exception) {
                    null
                }
                if (newModel != null && newModel != model) {
                    val cur = repo.loadSettings().copy(gimg = settings.gimg.copy(model = newModel))
                    repo.saveSettings(cur)
                    return geminiImage(settings.copy(gimg = settings.gimg.copy(model = newModel)), prompt, refs, retryModel = true)
                }
            }
            val hint = when (statusCode) {
                429 -> " → kuota/batas permintaan habis. Model gambar Gemini bisa butuh billing aktif; cek di Google AI Studio."
                403, 404 -> " → cek API key & ketersediaan model. Di ⚙ Pengaturan tekan 'Cek model gambar'."
                else -> ""
            }
            throw AiException("Gemini error $statusCode: $msg$hint")
        }

        val cands = j.optJSONArray("candidates") ?: JSONArray()
        for (i in 0 until cands.length()) {
            val cand = cands.optJSONObject(i) ?: continue
            val candParts = cand.optJSONObject("content")?.optJSONArray("parts") ?: continue
            for (k in 0 until candParts.length()) {
                val p = candParts.optJSONObject(k) ?: continue
                val blob = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data")
                val b64 = blob?.optString("data", "") ?: ""
                if (b64.isNotEmpty()) {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: throw AiException("Data gambar dari Gemini tidak bisa dibaca.")
                }
            }
        }

        val why = j.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotBlank() }
            ?: cands.optJSONObject(0)?.optString("finishReason")?.takeIf { it.isNotBlank() }
            ?: "tanpa gambar"
        val txt = buildString {
            for (i in 0 until cands.length()) {
                val cp = cands.optJSONObject(i)?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                for (k in 0 until cp.length()) {
                    val t = cp.optJSONObject(k)?.optString("text", "") ?: ""
                    if (t.isNotEmpty()) append(t).append(' ')
                }
            }
        }.trim().take(160)
        throw AiException("Gemini tidak mengembalikan gambar ($why). $txt".trim())
    }

    fun openRouterImageModels(key: String): List<String> {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty()) throw AiException("Isi API key OpenRouter dulu.")
        val ids = linkedSetOf<String>()

        fun fetchIds(url: String) {
            val req = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $cleanKey")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code != 200) return
                val body = resp.body?.string() ?: return
                val data = JSONObject(body).optJSONArray("data") ?: return
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optString("id", "").trim()
                    if (id.isNotEmpty()) ids.add(id)
                }
            }
        }

        try {
            fetchIds("https://openrouter.ai/api/v1/images/models")
        } catch (_: Exception) {
        }
        try {
            fetchIds("https://openrouter.ai/api/v1/models?output_modalities=image")
        } catch (_: Exception) {
        }
        if (ids.isEmpty()) {
            throw AiException("Gagal mengambil daftar model gambar OpenRouter. Periksa API key atau koneksi.")
        }
        return ids.toList().sorted()
    }

    private fun decodeImagePayloadUrl(urlOrData: String): Bitmap {
        val trimmed = urlOrData.trim()
        val bytes = if (trimmed.startsWith("data:", ignoreCase = true) && ";base64," in trimmed) {
            val b64 = trimmed.substringAfter(";base64,")
            Base64.decode(b64, Base64.DEFAULT)
        } else {
            val dlReq = Request.Builder().url(trimmed).get().build()
            client.newCall(dlReq).execute().use { dlResp ->
                if (!dlResp.isSuccessful) {
                    throw AiException("Gagal mengunduh gambar dari OpenRouter (${dlResp.code}).")
                }
                dlResp.body?.bytes() ?: throw AiException("File gambar dari OpenRouter kosong.")
            }
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw AiException("Data gambar dari OpenRouter tidak bisa dibaca.")
    }

    private fun isDedicatedOpenRouterImageModel(model: String): Boolean {
        val low = model.lowercase()
        return listOf(
            "black-forest-labs/", "bytedance-seed/", "recraft/", "krea/", "sourceful/", "x-ai/", "stabilityai/"
        ).any { low.startsWith(it) }
    }

    fun openRouterImage(
        settings: AppSettings,
        prompt: String,
        refs: List<Bitmap>? = null,
        forceEndpoint: String? = null
    ): Bitmap {
        val key = settings.providers["openrouter"]?.key?.trim() ?: ""
        if (key.isEmpty()) {
            throw AiException("API key OpenRouter belum diisi di ⚙ Pengaturan.")
        }
        val model = settings.orimg.model.trim().ifEmpty { "google/gemini-2.5-flash-image-preview" }
        val useImagesEndpoint = when (forceEndpoint) {
            "images" -> true
            "chat" -> false
            else -> isDedicatedOpenRouterImageModel(model) && refs.isNullOrEmpty()
        }

        return if (useImagesEndpoint) {
            callOpenRouterImagesEndpoint(settings, key, model, prompt, refs, allowFallback = forceEndpoint == null)
        } else {
            callOpenRouterChatImageEndpoint(settings, key, model, prompt, refs, allowFallback = forceEndpoint == null)
        }
    }

    private fun callOpenRouterImagesEndpoint(
        settings: AppSettings,
        key: String,
        model: String,
        prompt: String,
        refs: List<Bitmap>?,
        allowFallback: Boolean
    ): Bitmap {
        val body = JSONObject().apply {
            put("model", model)
            put("prompt", prompt.take(1900))
            put("aspect_ratio", "9:16")
            put("response_format", "b64_json")
        }

        var statusCode = 0
        var respText = ""
        for (attempt in 0 until 4) {
            val req = Request.Builder()
                .url("https://openrouter.ai/api/v1/images")
                .addHeader("Authorization", "Bearer $key")
                .addHeader("HTTP-Referer", "https://studiocerita.app")
                .addHeader("X-Title", "Studio Cerita")
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    statusCode = resp.code
                    respText = resp.body?.string() ?: ""
                }
            } catch (e: IOException) {
                if (attempt < 3) {
                    Thread.sleep(4000L)
                    continue
                }
                throw AiException("Koneksi ke OpenRouter gagal: ${e.message}")
            }

            if (statusCode in listOf(429, 500, 502, 503, 504) && attempt < 3) {
                Thread.sleep(5000L * (attempt + 1))
                continue
            }
            val low = respText.lowercase()
            if (statusCode == 400 && ("aspect_ratio" in low || "response_format" in low) && (body.has("aspect_ratio") || body.has("response_format"))) {
                body.remove("aspect_ratio")
                body.remove("response_format")
                continue
            }
            break
        }

        if (statusCode != 200) {
            val low = respText.lowercase()
            if (allowFallback && (statusCode in listOf(400, 404, 405)) &&
                ("chat/completions" in low || "not found" in low || "endpoint" in low || "not supported" in low)
            ) {
                return callOpenRouterChatImageEndpoint(settings, key, model, prompt, refs, allowFallback = false)
            }
            val msg = try {
                JSONObject(respText).optJSONObject("error")?.optString("message", respText.take(250)) ?: respText.take(250)
            } catch (_: Exception) {
                respText.take(250)
            }
            throw AiException("OpenRouter error $statusCode: $msg")
        }

        val j = try {
            JSONObject(respText)
        } catch (_: Exception) {
            throw AiException("Respons OpenRouter tidak valid.")
        }
        val data = j.optJSONArray("data")
        if (data != null && data.length() > 0) {
            val item = data.optJSONObject(0)
            val b64 = item?.optString("b64_json", "") ?: ""
            if (b64.isNotEmpty()) {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw AiException("Data gambar dari OpenRouter tidak bisa dibaca.")
            }
            val url = item?.optString("url", "")?.takeIf { it.isNotBlank() }
                ?: item?.optJSONObject("image_url")?.optString("url", "")
            if (!url.isNullOrBlank()) {
                return decodeImagePayloadUrl(url)
            }
        }
        throw AiException("OpenRouter tidak mengembalikan gambar.")
    }

    private fun callOpenRouterChatImageEndpoint(
        settings: AppSettings,
        key: String,
        model: String,
        prompt: String,
        refs: List<Bitmap>?,
        allowFallback: Boolean
    ): Bitmap {
        val contentArr = JSONArray()
        val finalText = if (!refs.isNullOrEmpty()) {
            refs.take(2).forEach { im ->
                contentArr.put(JSONObject().apply {
                    put("type", "image_url")
                    put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${jpegBase64(im)}"))
                })
            }
            "The attached reference image(s) show the recurring characters and exact art style. Keep the same characters (face, hair, clothes, colors) and exact art style. Draw this NEW vertical 9:16 scene (do not copy the reference composition): $prompt"
        } else {
            prompt
        }
        contentArr.put(JSONObject().apply {
            put("type", "text")
            put("text", finalText)
        })

        val body = JSONObject().apply {
            put("model", model)
            put("modalities", JSONArray().put("image").put("text"))
            put("image_config", JSONObject().put("aspect_ratio", "9:16"))
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", contentArr)
            }))
        }

        var statusCode = 0
        var respText = ""
        for (attempt in 0 until 4) {
            val req = Request.Builder()
                .url("https://openrouter.ai/api/v1/chat/completions")
                .addHeader("Authorization", "Bearer $key")
                .addHeader("HTTP-Referer", "https://studiocerita.app")
                .addHeader("X-Title", "Studio Cerita")
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    statusCode = resp.code
                    respText = resp.body?.string() ?: ""
                }
            } catch (e: IOException) {
                if (attempt < 3) {
                    Thread.sleep(4000L)
                    continue
                }
                throw AiException("Koneksi ke OpenRouter gagal: ${e.message}")
            }

            if (statusCode in listOf(429, 500, 502, 503, 504) && attempt < 3) {
                Thread.sleep(5000L * (attempt + 1))
                continue
            }
            val low = respText.lowercase()
            if (statusCode == 400 && ("image_config" in low || "aspect_ratio" in low) && body.has("image_config")) {
                body.remove("image_config")
                continue
            }
            break
        }

        if (statusCode != 200) {
            val low = respText.lowercase()
            if (allowFallback && statusCode in listOf(400, 404, 405) &&
                ("images" in low || "modalit" in low || "not supported" in low)
            ) {
                return callOpenRouterImagesEndpoint(settings, key, model, prompt, refs, allowFallback = false)
            }
            val msg = try {
                JSONObject(respText).optJSONObject("error")?.optString("message", respText.take(250)) ?: respText.take(250)
            } catch (_: Exception) {
                respText.take(250)
            }
            val hint = when (statusCode) {
                402 -> " → saldo/kredit OpenRouter tidak cukup untuk model gambar ini."
                401, 403 -> " → cek API key OpenRouter di ⚙ Pengaturan."
                else -> ""
            }
            throw AiException("OpenRouter error $statusCode: $msg$hint")
        }

        val j = try {
            JSONObject(respText)
        } catch (_: Exception) {
            throw AiException("Respons OpenRouter tidak valid.")
        }

        val choices = j.optJSONArray("choices") ?: JSONArray()
        for (i in 0 until choices.length()) {
            val msg = choices.optJSONObject(i)?.optJSONObject("message") ?: continue
            val imgs = msg.optJSONArray("images")
            if (imgs != null) {
                for (k in 0 until imgs.length()) {
                    val imObj = imgs.optJSONObject(k) ?: continue
                    val u = imObj.optJSONObject("image_url")?.optString("url", "")
                        ?.ifBlank { imObj.optString("url", "") }
                        ?: imObj.optString("url", "")
                    if (u.isNotBlank()) return decodeImagePayloadUrl(u)
                }
            }
            val contentVal = msg.opt("content")
            if (contentVal is JSONArray) {
                for (k in 0 until contentVal.length()) {
                    val part = contentVal.optJSONObject(k) ?: continue
                    val u = part.optJSONObject("image_url")?.optString("url", "")
                    if (!u.isNullOrBlank()) return decodeImagePayloadUrl(u)
                    val b64 = part.optJSONObject("inline_data")?.optString("data", "")
                        ?: part.optJSONObject("inlineData")?.optString("data", "")
                    if (!b64.isNullOrBlank()) {
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            ?: throw AiException("Data gambar OpenRouter tidak terbaca.")
                    }
                }
            } else if (contentVal is String && "data:image/" in contentVal) {
                val m = Regex("(data:image/[\\w+.-]+;base64,[A-Za-z0-9+/=]+)").find(contentVal)
                if (m != null) return decodeImagePayloadUrl(m.groupValues[1])
            }
        }
        throw AiException("Model OpenRouter tidak mengembalikan gambar. Coba pilih model gambar lain di ⚙ Pengaturan.")
    }

    fun generateImage(settings: AppSettings, prompt: String, seed: Int? = null, refs: List<Bitmap>? = null): Bitmap {
        val bmp = when (settings.imageProvider) {
            "gemini" -> geminiImage(settings, prompt, refs)
            "openrouter" -> openRouterImage(settings, prompt, refs)
            else -> cfGenerate(settings, prompt, seed)
        }
        val maxSide = 1792
        return if (bmp.width > maxSide || bmp.height > maxSide) {
            val scale = min(maxSide.toFloat() / bmp.width, maxSide.toFloat() / bmp.height)
            val nw = (bmp.width * scale).toInt().coerceAtLeast(1)
            val nh = (bmp.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bmp, nw, nh, true).also {
                if (it !== bmp) bmp.recycle()
            }
        } else bmp
    }

    data class ImageTestResult(val size: String, val sec: Double, val model: String)

    fun testImageProvider(settings: AppSettings): ImageTestResult {
        val t0 = System.currentTimeMillis()
        val img = generateImage(settings, "simple pencil sketch of a small house on a hill, white background, no text", seed = 1)
        val sec = ((System.currentTimeMillis() - t0) / 100.0).roundToInt() / 10.0
        val size = "${img.width}x${img.height}"
        img.recycle()
        val model = when (settings.imageProvider) {
            "gemini" -> settings.gimg.model
            "openrouter" -> settings.orimg.model
            else -> settings.cf.model
        }
        return ImageTestResult(size, sec, model)
    }

    data class TtsAudioResult(val bytes: ByteArray, val extension: String)

    fun geminiTts(
        settings: AppSettings,
        narration: String,
        theme: String,
        narratorCue: String,
        sceneMood: String,
        voiceGender: String
    ): TtsAudioResult {
        val key = settings.providers["gemini"]?.key?.trim() ?: ""
        if (key.isEmpty()) {
            throw AiException("API key Google Gemini belum diisi di ⚙ Pengaturan (dibutuhkan untuk fitur TTS).")
        }
        val cleanText = narration.trim()
        if (cleanText.isEmpty()) {
            throw AiException("Teks narasi adegan kosong.")
        }

        val voiceName = StudioConstants.TTS_VOICES[voiceGender]?.second ?: "Kore"
        val themeLabel = StudioConstants.THEMES[theme]?.label ?: theme.ifBlank { "Dongeng" }
        val themeStyle = StudioConstants.THEME_VOICE_STYLES[theme]
            ?: StudioConstants.THEME_VOICE_STYLES["dongeng"]!!

        // Keep an identical, anchored vocal profile across every scene so timbre, pitch, and speed stay consistent.
        val prompt = buildString {
            append("Bacakan dengan satu suara narator bahasa Indonesia yang stabil, konsisten warna suaranya, ")
            append("terjaga nada dasar, volume, dan kecepatannya, tanpa perubahan karakter suara. ")
            append("Gaya bicara tema $themeLabel ($themeStyle): ")
            append("\"$cleanText\"")
        }

        val defaultModels = listOf("gemini-2.5-flash-preview-tts", "gemini-3.1-flash-tts-preview")
        return callTtsWithModel(
            key = key,
            prompt = prompt,
            voiceName = voiceName,
            model = defaultModels.first(),
            fallbackModels = defaultModels.drop(1),
            discoveredFallback = false
        )
    }

    private fun callTtsWithModel(
        key: String,
        prompt: String,
        voiceName: String,
        model: String,
        fallbackModels: List<String>,
        discoveredFallback: Boolean
    ): TtsAudioResult {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val speechCfg = JSONObject().apply {
            put("languageCode", "id-ID")
            put("voiceConfig", JSONObject().apply {
                put("prebuiltVoiceConfig", JSONObject().apply {
                    put("voiceName", voiceName)
                })
            })
        }
        val genCfg = JSONObject().apply {
            put("temperature", 0.0)
            put("responseModalities", JSONArray().put("AUDIO"))
            put("speechConfig", speechCfg)
        }
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            }))
            put("generationConfig", genCfg)
        }

        var statusCode = 0
        var respText = ""
        for (attempt in 0 until 4) {
            val req = Request.Builder()
                .url(url)
                .addHeader("x-goog-api-key", key)
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    statusCode = resp.code
                    respText = resp.body?.string() ?: ""
                }
            } catch (e: IOException) {
                if (attempt < 2) {
                    Thread.sleep(3000L * (attempt + 1))
                    continue
                }
                throw AiException("Koneksi TTS ke Gemini gagal: ${e.message}")
            }

            if (statusCode in listOf(429, 500, 502, 503, 504) && attempt < 3) {
                Thread.sleep(5000L * (attempt + 1))
                continue
            }
            val low = respText.lowercase()
            if (statusCode == 400 && ("language" in low || "unknown name" in low) && speechCfg.has("languageCode")) {
                speechCfg.remove("languageCode")
                continue
            }
            if (statusCode == 400 && "temperature" in low && genCfg.has("temperature")) {
                genCfg.remove("temperature")
                continue
            }
            break
        }

        val j = try {
            JSONObject(respText)
        } catch (_: Exception) {
            throw AiException("Gemini TTS error $statusCode: ${respText.take(200)}")
        }

        if (statusCode != 200) {
            val msg = j.optJSONObject("error")?.optString("message", respText.take(250)) ?: respText.take(250)
            val lowMsg = msg.lowercase()
            val isModelErr = statusCode in listOf(404, 400) &&
                ("not found" in lowMsg || "not supported" in lowMsg || "does not exist" in lowMsg)
            if (isModelErr) {
                if (fallbackModels.isNotEmpty()) {
                    return callTtsWithModel(
                        key = key,
                        prompt = prompt,
                        voiceName = voiceName,
                        model = fallbackModels.first(),
                        fallbackModels = fallbackModels.drop(1),
                        discoveredFallback = discoveredFallback
                    )
                }
                if (!discoveredFallback) {
                    val discovered = try {
                        geminiListModels(key, onlyImage = false).filter { "tts" in it.lowercase() && it != model }
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (discovered.isNotEmpty()) {
                        return callTtsWithModel(
                            key = key,
                            prompt = prompt,
                            voiceName = voiceName,
                            model = discovered.first(),
                            fallbackModels = discovered.drop(1),
                            discoveredFallback = true
                        )
                    }
                }
            }
            val hint = when (statusCode) {
                429 -> " → kuota Gemini TTS habis sementara, coba sebentar lagi."
                403, 404 -> " → periksa API key Gemini di ⚙ Pengaturan."
                else -> ""
            }
            throw AiException("Gemini TTS error $statusCode: $msg$hint")
        }

        val cands = j.optJSONArray("candidates") ?: JSONArray()
        for (i in 0 until cands.length()) {
            val parts = cands.optJSONObject(i)?.optJSONObject("content")?.optJSONArray("parts") ?: continue
            for (k in 0 until parts.length()) {
                val p = parts.optJSONObject(k) ?: continue
                val blob = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                val b64 = blob.optString("data", "")
                if (b64.isEmpty()) continue
                val rawBytes = Base64.decode(b64, Base64.DEFAULT)
                val mime = (blob.optString("mimeType").ifBlank { blob.optString("mime_type") }).lowercase()
                return when {
                    "wav" in mime -> TtsAudioResult(rawBytes, "wav")
                    "mpeg" in mime || "mp3" in mime -> TtsAudioResult(rawBytes, "mp3")
                    "mp4" in mime || "aac" in mime || "m4a" in mime -> TtsAudioResult(rawBytes, "m4a")
                    "ogg" in mime -> TtsAudioResult(rawBytes, "ogg")
                    else -> {
                        val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 24000
                        val ch = Regex("channels=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                        val normPcm = AudioProcessor.normalizeTtsPcm(rawBytes, sampleRate = rate, channels = ch)
                        TtsAudioResult(
                            bytes = AudioProcessor.wrapPcmAsWav(normPcm, sampleRate = rate, channels = ch, bitsPerSample = 16),
                            extension = "wav"
                        )
                    }
                }
            }
        }
        throw AiException("Gemini TTS tidak mengembalikan audio. Coba ulangi.")
    }
}
