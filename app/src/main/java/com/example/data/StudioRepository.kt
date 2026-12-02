package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.AppSettings
import com.example.model.AudioCut
import com.example.model.CloudflareConfig
import com.example.model.GeminiImageConfig
import com.example.model.OpenRouterImageConfig
import com.example.model.ProjectData
import com.example.model.ProjectOptions
import com.example.model.ProjectSummary
import com.example.model.ProviderConfig
import com.example.model.ScenePlan
import com.example.model.StoryCharacter
import com.example.model.StoryPlan
import com.example.model.StudioConstants
import com.example.model.StyleConfig
import com.example.model.parseReelsStrategy
import com.example.model.reelsStrategyToJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.min
import kotlin.random.Random

class StudioRepository(private val context: Context) {

    val dataDir: File by lazy {
        File(context.filesDir, "studio_data").apply { mkdirs() }
    }
    val projectsDir: File by lazy {
        File(dataDir, "projects").apply { mkdirs() }
    }
    private val settingsFile: File by lazy {
        File(dataDir, "settings.json")
    }
    private val lock = Any()

    fun projectDir(pid: String): File {
        require(Regex("[a-f0-9]{6,32}").matches(pid)) { "Invalid project id" }
        return File(projectsDir, pid)
    }

    fun imgDir(pid: String): File = File(projectDir(pid), "img").apply { mkdirs() }
    fun mediaDir(pid: String): File = File(projectDir(pid), "media").apply { mkdirs() }
    fun videoFile(pid: String): File = File(projectDir(pid), "out.mp4")

    fun loadSettings(): AppSettings = synchronized(lock) {
        val defaults = AppSettings()
        if (!settingsFile.exists()) return defaults
        return try {
            val saved = JSONObject(settingsFile.readText(Charsets.UTF_8))
            val providers = defaults.providers.toMutableMap()
            val savedProv = saved.optJSONObject("providers")
            if (savedProv != null) {
                for (key in savedProv.keys()) {
                    val pv = savedProv.optJSONObject(key) ?: continue
                    val base = providers[key] ?: ProviderConfig(label = pv.optString("label", key), baseUrl = "")
                    var model = pv.optString("model", base.model)
                    if (model in StudioConstants.DEPRECATED_MODELS) {
                        model = StudioConstants.DEPRECATED_MODELS[model]!!
                    }
                    providers[key] = base.copy(
                        label = pv.optString("label", base.label),
                        key = pv.optString("key", base.key),
                        model = model,
                        baseUrl = if (base.baseUrl != null || pv.has("base_url")) {
                            pv.optString("base_url", base.baseUrl ?: "")
                        } else null
                    )
                }
            }
            for ((k, v) in providers) {
                if (v.model in StudioConstants.DEPRECATED_MODELS) {
                    providers[k] = v.copy(model = StudioConstants.DEPRECATED_MODELS[v.model]!!)
                }
            }
            val cfObj = saved.optJSONObject("cf")
            val cf = if (cfObj != null) {
                CloudflareConfig(
                    accountId = cfObj.optString("account_id", defaults.cf.accountId),
                    token = cfObj.optString("token", defaults.cf.token),
                    model = cfObj.optString("model", defaults.cf.model),
                    steps = cfObj.optInt("steps", defaults.cf.steps).coerceIn(1, 8)
                )
            } else defaults.cf
            val gimgObj = saved.optJSONObject("gimg")
            val gimg = if (gimgObj != null) {
                GeminiImageConfig(model = gimgObj.optString("model", defaults.gimg.model))
            } else defaults.gimg
            val orimgObj = saved.optJSONObject("orimg")
            val orimg = if (orimgObj != null) {
                OpenRouterImageConfig(model = orimgObj.optString("model", defaults.orimg.model))
            } else defaults.orimg

            AppSettings(
                provider = saved.optString("provider", defaults.provider),
                providers = providers,
                cf = cf,
                imageProvider = saved.optString("image_provider", defaults.imageProvider),
                gimg = gimg,
                orimg = orimg,
                quality = saved.optString("quality", defaults.quality),
                layout = saved.optString("layout", defaults.layout),
                brand = saved.optString("brand", defaults.brand),
                musicVolume = saved.optDouble("music_volume", defaults.musicVolume.toDouble()).toFloat(),
                intro = saved.optBoolean("intro", defaults.intro),
                outro = saved.optBoolean("outro", defaults.outro),
                outroTitle = saved.optString("outro_title", defaults.outroTitle),
                outroSub = saved.optString("outro_sub", defaults.outroSub)
            )
        } catch (_: Exception) {
            defaults
        }
    }

    fun saveSettings(s: AppSettings) = synchronized(lock) {
        val obj = JSONObject().apply {
            put("provider", s.provider)
            put("providers", JSONObject().apply {
                s.providers.forEach { (k, v) ->
                    put(k, JSONObject().apply {
                        put("label", v.label)
                        put("key", v.key)
                        put("model", v.model)
                        if (v.baseUrl != null) put("base_url", v.baseUrl)
                    })
                }
            })
            put("cf", JSONObject().apply {
                put("account_id", s.cf.accountId)
                put("token", s.cf.token)
                put("model", s.cf.model)
                put("steps", s.cf.steps)
            })
            put("image_provider", s.imageProvider)
            put("gimg", JSONObject().apply {
                put("model", s.gimg.model)
            })
            put("orimg", JSONObject().apply {
                put("model", s.orimg.model)
            })
            put("quality", s.quality)
            put("layout", s.layout)
            put("brand", s.brand)
            put("music_volume", s.musicVolume.toDouble())
            put("intro", s.intro)
            put("outro", s.outro)
            put("outro_title", s.outroTitle)
            put("outro_sub", s.outroSub)
        }
        val tmp = File(dataDir, "settings.tmp")
        tmp.writeText(obj.toString(2), Charsets.UTF_8)
        tmp.renameTo(settingsFile)
    }

    fun listProjects(): List<ProjectSummary> = synchronized(lock) {
        val dirs = projectsDir.listFiles { f -> f.isDirectory && File(f, "project.json").exists() }
            ?: return emptyList()
        return dirs.sortedByDescending { File(it, "project.json").lastModified() }
            .mapNotNull { dir ->
                try {
                    val obj = JSONObject(File(dir, "project.json").readText(Charsets.UTF_8))
                    val plan = obj.optJSONObject("plan")
                    val scenesLen = plan?.optJSONArray("scenes")?.length() ?: 0
                    val title = plan?.optString("title", "")?.takeIf { it.isNotBlank() }
                        ?: obj.optString("name", "")
                    ProjectSummary(
                        id = obj.getString("id"),
                        name = title,
                        created = obj.optString("created", ""),
                        scenes = scenesLen,
                        hasVideo = File(dir, "out.mp4").exists()
                    )
                } catch (_: Exception) {
                    null
                }
            }
    }

    fun createProject(idea: String, opts: ProjectOptions): ProjectData = synchronized(lock) {
        val pid = UUID.randomUUID().toString().replace("-", "").take(10)
        imgDir(pid)
        mediaDir(pid)
        val created = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val density = if (opts.density in StudioConstants.DENSITY) opts.density else "padat"
        val cleanOpts = opts.copy(
            target = if (opts.target > 0) opts.target else 45,
            lang = opts.lang.ifBlank { "Indonesia" },
            style = opts.style.ifBlank { "auto" },
            density = density
        )
        val project = ProjectData(
            id = pid,
            name = idea.take(50),
            created = created,
            idea = idea,
            opts = cleanOpts,
            seed = Random.nextInt(1, Int.MAX_VALUE)
        )
        saveProject(project)
        return project
    }

    fun loadProject(pid: String): ProjectData? = synchronized(lock) {
        val f = File(projectDir(pid), "project.json")
        if (!f.exists()) return null
        return try {
            val obj = JSONObject(f.readText(Charsets.UTF_8))
            val optsObj = obj.optJSONObject("opts")
            val opts = if (optsObj != null) {
                ProjectOptions(
                    target = optsObj.optInt("target", 45),
                    lang = optsObj.optString("lang", "Indonesia"),
                    style = optsObj.optString("style", "auto"),
                    tone = optsObj.optString("tone", ""),
                    provider = optsObj.optString("provider", ""),
                    density = optsObj.optString("density", "padat").let {
                        if (it in StudioConstants.DENSITY) it else "padat"
                    }
                )
            } else ProjectOptions()

            val planObj = obj.optJSONObject("plan")
            val plan = if (planObj != null) parsePlan(planObj, pid) else null

            ProjectData(
                id = obj.getString("id"),
                name = obj.optString("name", ""),
                created = obj.optString("created", ""),
                idea = obj.optString("idea", ""),
                opts = opts,
                plan = plan,
                fullAudio = obj.optString("full_audio", "").takeIf { it.isNotEmpty() && !obj.isNull("full_audio") },
                bgm = obj.optString("bgm", "").takeIf { it.isNotEmpty() && !obj.isNull("bgm") },
                refImage = obj.optString("ref_image", "").takeIf { it.isNotEmpty() && !obj.isNull("ref_image") },
                seed = obj.optInt("seed", 1),
                ttsVoice = obj.optString("tts_voice", "female").let {
                    if (it in StudioConstants.TTS_VOICES) it else "female"
                }
            )
        } catch (_: Exception) {
            null
        }
    }

    fun saveProject(p: ProjectData) = synchronized(lock) {
        val dir = projectDir(p.id).apply { mkdirs() }
        val f = File(dir, "project.json")
        val tmp = File(dir, "project.tmp")
        tmp.writeText(projectToJson(p).toString(1), Charsets.UTF_8)
        tmp.renameTo(f)
    }

    fun deleteProject(pid: String) = synchronized(lock) {
        projectDir(pid).deleteRecursively()
    }

    fun saveBitmapAsJpeg(pid: String, fileName: String, bmp: Bitmap, quality: Int = 93): File {
        val out = File(imgDir(pid), fileName)
        FileOutputStream(out).use { fos ->
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, fos)
        }
        return out
    }

    fun importImageFromUri(pid: String, uri: Uri, maxSide: Int? = null, prefix: String): String? {
        val rawBmp = context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input)
        } ?: return null

        val bmp = if (maxSide != null && (rawBmp.width > maxSide || rawBmp.height > maxSide)) {
            val scale = min(maxSide.toFloat() / rawBmp.width, maxSide.toFloat() / rawBmp.height)
            val nw = (rawBmp.width * scale).toInt().coerceAtLeast(1)
            val nh = (rawBmp.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(rawBmp, nw, nh, true).also {
                if (it != rawBmp) rawBmp.recycle()
            }
        } else rawBmp

        val name = "${prefix}_${System.currentTimeMillis() / 1000L}.jpg"
        saveBitmapAsJpeg(pid, name, bmp, 93)
        bmp.recycle()
        return name
    }

    fun importMediaFromUri(pid: String, uri: Uri, prefix: String): File? {
        val displayName = queryDisplayName(uri) ?: "audio.mp3"
        val ext = displayName.substringAfterLast('.', "mp3").lowercase(Locale.US)
            .let { if (it.isBlank() || it.length > 6) "bin" else it }
        val name = "${prefix}_${System.currentTimeMillis() / 1000L}.$ext"
        val out = File(mediaDir(pid), name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(out).use { fos ->
                input.copyTo(fos)
            }
        } ?: return null
        return out
    }

    fun saveMediaBytes(pid: String, prefix: String, ext: String, bytes: ByteArray): File {
        val cleanExt = ext.trimStart('.').lowercase(Locale.US).ifBlank { "wav" }
        val name = "${prefix}_${System.currentTimeMillis()}.$cleanExt"
        val out = File(mediaDir(pid), name)
        FileOutputStream(out).use { fos ->
            fos.write(bytes)
        }
        return out
    }

    fun importCustomFont(uri: Uri, role: String = "body"): Boolean {
        val displayName = queryDisplayName(uri) ?: "font.ttf"
        val ext = "." + displayName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext != ".ttf" && ext != ".otf") return false
        val base = if (role == "title") "font_title" else "font"
        listOf("$base.ttf", "$base.otf").forEach { File(dataDir, it).delete() }
        val out = File(dataDir, base + ext)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(out).use { fos ->
                input.copyTo(fos)
            }
        } ?: return false
        return true
    }

    fun hasCustomFont(): Boolean {
        return File(dataDir, "font.ttf").exists() ||
            File(dataDir, "font.otf").exists() ||
            File(dataDir, "font_title.ttf").exists() ||
            File(dataDir, "font_title.otf").exists()
    }

    fun exportVideoToUri(pid: String, uri: Uri): Boolean {
        val src = videoFile(pid)
        if (!src.exists()) return false
        context.contentResolver.openOutputStream(uri)?.use { os ->
            src.inputStream().use { ins -> ins.copyTo(os) }
        } ?: return false
        return true
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }

    private fun parsePlan(obj: JSONObject, pid: String): StoryPlan {
        val styleObj = obj.optJSONObject("style")
        val styleKey = styleObj?.optString("key", "cartoon2d") ?: "cartoon2d"
        val defaultPrompt = StudioConstants.IMG_STYLES[styleKey]?.prompt
            ?: StudioConstants.IMG_STYLES["cartoon2d"]!!.prompt
        val style = StyleConfig(
            key = styleKey,
            prompt = styleObj?.optString("prompt", defaultPrompt)?.ifBlank { defaultPrompt } ?: defaultPrompt,
            extra = styleObj?.optString("extra", "") ?: ""
        )

        val chars = mutableListOf<StoryCharacter>()
        val charsArr = obj.optJSONArray("characters")
        if (charsArr != null) {
            for (i in 0 until charsArr.length()) {
                val c = charsArr.optJSONObject(i) ?: continue
                chars.add(StoryCharacter(c.optString("name", ""), c.optString("look", "")))
            }
        }

        val scenes = mutableListOf<ScenePlan>()
        val scenesArr = obj.optJSONArray("scenes")
        if (scenesArr != null) {
            for (i in 0 until scenesArr.length()) {
                val s = scenesArr.optJSONObject(i) ?: continue
                val scChars = mutableListOf<String>()
                val scArr = s.optJSONArray("characters")
                if (scArr != null) {
                    for (j in 0 until scArr.length()) scChars.add(scArr.optString(j))
                }
                val fxList = mutableListOf<String>()
                val fxArr = s.optJSONArray("fx")
                if (fxArr != null) {
                    for (j in 0 until fxArr.length()) fxList.add(fxArr.optString(j))
                }
                val imgName = s.optString("image", "").takeIf {
                    it.isNotEmpty() && !s.isNull("image") && File(imgDir(pid), it).exists()
                }
                val audName = s.optString("audio", "").takeIf {
                    it.isNotEmpty() && !s.isNull("audio")
                }
                val acutObj = s.optJSONObject("acut")
                val acut = if (acutObj != null) {
                    AudioCut(acutObj.optDouble("start", 0.0), acutObj.optDouble("dur", 3.0))
                } else null

                scenes.add(
                    ScenePlan(
                        id = s.optInt("id", i + 1),
                        title = s.optString("title", "Adegan ${i + 1}"),
                        narration = s.optString("narration", ""),
                        headline = s.optString("headline", ""),
                        imagePrompt = s.optString("image_prompt", ""),
                        characters = scChars,
                        camera = s.optString("camera", "zoom_in"),
                        transition = s.optString("transition", "fade"),
                        mood = s.optString("mood", ""),
                        fx = fxList,
                        grade = s.optString("grade", "none"),
                        callout = s.optString("callout", ""),
                        duration = s.optDouble("duration", 4.0),
                        image = imgName,
                        audio = audName,
                        acut = acut
                    )
                )
            }
        }

        val reelsStrategy = parseReelsStrategy(obj.optJSONObject("reels_strategy"))

        return StoryPlan(
            title = obj.optString("title", ""),
            logline = obj.optString("logline", ""),
            genre = obj.optString("genre", ""),
            theme = obj.optString("theme", "dongeng"),
            narrator = obj.optString("narrator", ""),
            reelsStrategy = reelsStrategy,
            style = style,
            characters = chars,
            scenes = scenes
        )
    }

    private fun projectToJson(p: ProjectData): JSONObject {
        return JSONObject().apply {
            put("id", p.id)
            put("name", p.name)
            put("created", p.created)
            put("idea", p.idea)
            put("opts", JSONObject().apply {
                put("target", p.opts.target)
                put("lang", p.opts.lang)
                put("style", p.opts.style)
                put("tone", p.opts.tone)
                put("provider", p.opts.provider)
                put("density", p.opts.density)
            })
            if (p.plan == null) {
                put("plan", JSONObject.NULL)
            } else {
                put("plan", JSONObject().apply {
                    put("title", p.plan.title)
                    put("logline", p.plan.logline)
                    put("genre", p.plan.genre)
                    put("theme", p.plan.theme)
                    put("narrator", p.plan.narrator)
                    if (p.plan.reelsStrategy.hasContent) {
                        put("reels_strategy", reelsStrategyToJson(p.plan.reelsStrategy))
                    }
                    put("style", JSONObject().apply {
                        put("key", p.plan.style.key)
                        put("prompt", p.plan.style.prompt)
                        put("extra", p.plan.style.extra)
                    })
                    put("characters", JSONArray().apply {
                        p.plan.characters.forEach { c ->
                            put(JSONObject().apply {
                                put("name", c.name)
                                put("look", c.look)
                            })
                        }
                    })
                    put("scenes", JSONArray().apply {
                        p.plan.scenes.forEach { s ->
                            put(JSONObject().apply {
                                put("id", s.id)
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
                                if (s.image != null) put("image", s.image)
                                if (s.audio != null) put("audio", s.audio)
                                if (s.acut != null) {
                                    put("acut", JSONObject().apply {
                                        put("start", s.acut.start)
                                        put("dur", s.acut.dur)
                                    })
                                }
                            })
                        }
                    })
                })
            }
            put("full_audio", p.fullAudio ?: JSONObject.NULL)
            put("bgm", p.bgm ?: JSONObject.NULL)
            put("ref_image", p.refImage ?: JSONObject.NULL)
            put("seed", p.seed)
            put("tts_voice", p.ttsVoice)
        }
    }
}
