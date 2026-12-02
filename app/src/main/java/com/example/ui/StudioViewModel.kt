package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.StudioRepository
import com.example.media.AudioProcessor
import com.example.model.AiException
import com.example.model.AppSettings
import com.example.model.AudioCut
import com.example.model.JobStatus
import com.example.model.ProjectData
import com.example.model.ProjectOptions
import com.example.model.ProjectSummary
import com.example.model.ScenePlan
import com.example.model.StoryCharacter
import com.example.model.StoryIdea
import com.example.model.StoryPlan
import com.example.model.StudioConstants
import com.example.model.finalPrompt
import com.example.network.AiService
import com.example.render.VideoEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.round
import kotlin.random.Random

enum class StudioScreen {
    HOME, NEW, PLAN, VOICE, IMAGES, RENDER, SETTINGS
}

data class ToastMsg(val text: String, val isError: Boolean = false, val id: Long = System.currentTimeMillis())

data class StudioUiState(
    val screen: StudioScreen = StudioScreen.HOME,
    val projects: List<ProjectSummary> = emptyList(),
    val currentProject: ProjectData? = null,
    val settings: AppSettings = AppSettings(),
    val hasCustomFont: Boolean = false,
    val ideas: List<StoryIdea> = emptyList(),
    val draftIdea: String = "",
    val draftOpts: ProjectOptions = ProjectOptions(),
    val busyMessage: String? = null,
    val toast: ToastMsg? = null,
    val imgJob: JobStatus = JobStatus(),
    val renderJob: JobStatus = JobStatus(),
    val ttsJob: JobStatus = JobStatus(),
    val generatingTtsSceneId: Int? = null,
    val providerModels: Map<String, List<String>> = emptyMap(),
    val geminiImageModels: List<String> = emptyList(),
    val openRouterImageModels: List<String> = emptyList()
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    val repo = StudioRepository(application)
    private val ai = AiService(repo)
    private val encoder = VideoEncoder(application, repo)

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private val imageJobs = ConcurrentHashMap<String, JobStatus>()
    private val renderJobs = ConcurrentHashMap<String, JobStatus>()
    private val ttsJobs = ConcurrentHashMap<String, JobStatus>()

    init {
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val settings = repo.loadSettings()
            val projects = repo.listProjects()
            val hasFont = repo.hasCustomFont()
            _uiState.update {
                it.copy(
                    settings = settings,
                    projects = projects,
                    hasCustomFont = hasFont
                )
            }
        }
    }

    fun clearToast() {
        _uiState.update { it.copy(toast = null) }
    }

    fun showToast(msg: String, isError: Boolean = false) {
        _uiState.update { it.copy(toast = ToastMsg(msg, isError)) }
    }

    fun navigate(target: StudioScreen, autoSavePlan: StoryPlan? = null) {
        val state = _uiState.value
        if (state.screen == StudioScreen.PLAN && target != StudioScreen.PLAN && autoSavePlan != null && state.currentProject != null) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val saved = persistPlanInternal(state.currentProject, autoSavePlan)
                    _uiState.update {
                        it.copy(
                            currentProject = saved,
                            screen = target,
                            imgJob = imageJobs[saved.id] ?: JobStatus(),
                            renderJob = getRenderStatus(saved.id),
                            ttsJob = ttsJobs[saved.id] ?: JobStatus()
                        )
                    }
                } catch (e: Exception) {
                    showToast(e.message ?: "Gagal menyimpan rancangan", isError = true)
                }
            }
            return
        }

        val pid = state.currentProject?.id
        _uiState.update {
            it.copy(
                screen = target,
                imgJob = if (pid != null) (imageJobs[pid] ?: JobStatus()) else JobStatus(),
                renderJob = if (pid != null) getRenderStatus(pid) else JobStatus(),
                ttsJob = if (pid != null) (ttsJobs[pid] ?: JobStatus()) else JobStatus()
            )
        }
        if (target == StudioScreen.HOME) {
            refreshAll()
        }
    }

    private fun getRenderStatus(pid: String): JobStatus {
        val job = renderJobs[pid] ?: JobStatus()
        return job.copy(hasVideo = repo.videoFile(pid).exists())
    }

    fun startNewProject() {
        _uiState.update {
            it.copy(
                currentProject = null,
                ideas = emptyList(),
                draftIdea = "",
                draftOpts = ProjectOptions(provider = it.settings.provider),
                screen = StudioScreen.NEW
            )
        }
    }

    fun openProject(pid: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val proj = repo.loadProject(pid)
            if (proj == null) {
                showToast("Proyek tidak ditemukan", isError = true)
                return@launch
            }
            _uiState.update {
                it.copy(
                    currentProject = proj,
                    draftIdea = proj.idea,
                    draftOpts = proj.opts,
                    screen = if (proj.plan != null) StudioScreen.PLAN else StudioScreen.NEW,
                    imgJob = imageJobs[pid] ?: JobStatus(),
                    renderJob = getRenderStatus(pid),
                    ttsJob = ttsJobs[pid] ?: JobStatus()
                )
            }
        }
    }

    fun deleteProject(pid: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.deleteProject(pid)
            val projects = repo.listProjects()
            _uiState.update { it.copy(projects = projects) }
            showToast("Proyek dihapus")
        }
    }

    fun updateDraftIdea(idea: String) {
        _uiState.update { it.copy(draftIdea = idea) }
    }

    fun updateDraftOpts(opts: ProjectOptions) {
        _uiState.update { it.copy(draftOpts = opts) }
    }

    fun requestIdeas() {
        val state = _uiState.value
        val o = state.draftOpts
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "AI sedang mencari ide…") }
            try {
                val ideas = withContext(Dispatchers.IO) {
                    ai.generateIdeas(
                        settings = state.settings,
                        text = state.draftIdea,
                        lang = o.lang,
                        target = o.target,
                        tone = o.tone,
                        providerOverride = o.provider
                    )
                }
                _uiState.update { it.copy(ideas = ideas, busyMessage = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Gagal mencari ide", isError = true)
            }
        }
    }

    fun pickIdea(idea: StoryIdea) {
        val text = "${idea.title}. ${idea.logline} Hook: ${idea.hook}".trim()
        _uiState.update { it.copy(draftIdea = text) }
        showToast("Ide dipilih ✓")
    }

    fun createProjectAndGeneratePlan() {
        val state = _uiState.value
        val idea = state.draftIdea.trim()
        if (idea.isEmpty()) {
            showToast("Tulis ide dulu, atau minta rekomendasi", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Tahap 1/2: AI meriset audiens, hook & retensi Facebook Reels…") }
            try {
                val proj = withContext(Dispatchers.IO) {
                    val created = repo.createProject(idea, state.draftOpts)
                    val plan = ai.generateOrRevisePlan(
                        settings = state.settings,
                        project = created,
                        instruction = null,
                        onStageProgress = { msg ->
                            _uiState.update { it.copy(busyMessage = msg) }
                        }
                    )
                    val updated = created.copy(plan = plan, name = plan.title)
                    repo.saveProject(updated)
                    updated
                }
                _uiState.update {
                    it.copy(
                        currentProject = proj,
                        screen = StudioScreen.PLAN,
                        busyMessage = null,
                        projects = withContext(Dispatchers.IO) { repo.listProjects() }
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Gagal membuat rancangan", isError = true)
            }
        }
    }

    fun savePlan(plan: StoryPlan, silent: Boolean = false, onSaved: (() -> Unit)? = null) {
        val proj = _uiState.value.currentProject ?: return
        if (plan.scenes.isEmpty()) {
            showToast("Rencana kosong.", isError = true)
            return
        }
        viewModelScope.launch {
            if (!silent) _uiState.update { it.copy(busyMessage = "Menyimpan…") }
            try {
                val updated = withContext(Dispatchers.IO) {
                    persistPlanInternal(proj, plan)
                }
                _uiState.update { it.copy(currentProject = updated, busyMessage = null) }
                if (!silent) showToast("Tersimpan ✓")
                onSaved?.invoke()
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Gagal menyimpan", isError = true)
            }
        }
    }

    private fun persistPlanInternal(proj: ProjectData, plan: StoryPlan): ProjectData {
        val cleanedScenes = plan.scenes.mapIndexed { i, s ->
            s.copy(
                id = i + 1,
                camera = if (s.camera in StudioConstants.CAMERAS) s.camera else "zoom_in",
                transition = if (s.transition in StudioConstants.TRANSITIONS) s.transition else "fade",
                duration = s.duration.coerceAtLeast(1.5),
                fx = s.fx.filter { it in StudioConstants.FX_LIST }.take(2),
                grade = if (s.grade in StudioConstants.GRADES) s.grade else "none",
                callout = s.callout.take(24)
            )
        }
        val cleanedStrategy = plan.reelsStrategy.copy(
            angle = plan.reelsStrategy.angle.trim(),
            hookConcept = plan.reelsStrategy.hookConcept.trim(),
            retentionPlan = plan.reelsStrategy.retentionPlan.trim(),
            engagementTrigger = plan.reelsStrategy.engagementTrigger.trim(),
            caption = plan.reelsStrategy.caption.trim()
        )
        val cleanedPlan = plan.copy(
            theme = if (plan.theme in StudioConstants.THEMES) plan.theme else "dongeng",
            reelsStrategy = cleanedStrategy,
            scenes = cleanedScenes
        )
        val updated = proj.copy(
            plan = cleanedPlan,
            name = cleanedPlan.title.ifBlank { proj.name }
        )
        repo.saveProject(updated)
        return updated
    }

    fun revisePlanWithAi(currentEditedPlan: StoryPlan, instruction: String) {
        val proj = _uiState.value.currentProject ?: return
        val instr = instruction.trim()
        if (instr.isEmpty()) {
            showToast("Tulis permintaan revisi dulu", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "AI menyelaraskan strategi & merevisi rancangan…") }
            try {
                val updated = withContext(Dispatchers.IO) {
                    val savedFirst = persistPlanInternal(proj, currentEditedPlan)
                    val revised = ai.generateOrRevisePlan(
                        settings = _uiState.value.settings,
                        project = savedFirst,
                        instruction = instr,
                        onStageProgress = { msg ->
                            _uiState.update { it.copy(busyMessage = msg) }
                        }
                    )
                    val result = savedFirst.copy(plan = revised, name = revised.title)
                    repo.saveProject(result)
                    result
                }
                _uiState.update { it.copy(currentProject = updated, busyMessage = null) }
                showToast("Rancangan direvisi ✓")
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Gagal merevisi rancangan", isError = true)
            }
        }
    }

    // ---------- Narasi (Audio) ----------

    fun uploadFullAudio(uri: Uri) {
        val proj = _uiState.value.currentProject ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Mengunggah & membagi audio…") }
            try {
                val updated = withContext(Dispatchers.IO) {
                    val file = repo.importMediaFromUri(proj.id, uri, "full")
                        ?: throw AiException("Pilih file audio narasi.")
                    if (AudioProcessor.mediaDuration(file) <= 0.0) {
                        file.delete()
                        throw AiException("File audio tidak terbaca. Coba format mp3 / m4a / wav.")
                    }
                    val withAudio = proj.copy(fullAudio = file.name)
                    val split = AudioProcessor.splitFullAudio(withAudio, file)
                    repo.saveProject(split)
                    split
                }
                _uiState.update { it.copy(currentProject = updated, busyMessage = null) }
                showToast("Audio dibagi per adegan ✓")
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Gagal mengunggah audio", isError = true)
            }
        }
    }

    fun saveAudioCuts(durs: List<Double>) {
        val proj = _uiState.value.currentProject ?: return
        val plan = proj.plan ?: return
        if (durs.size != plan.scenes.size || proj.fullAudio == null) {
            showToast("Data durasi tidak cocok.", isError = true)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            var t = 0.0
            val updatedScenes = plan.scenes.zip(durs).map { (sc, rawD) ->
                val dd = rawD.coerceAtLeast(1.2)
                val st = round(t * 100.0) / 100.0
                val durR = round(dd * 100.0) / 100.0
                t += dd
                sc.copy(acut = AudioCut(st, durR))
            }
            val updated = proj.copy(plan = plan.copy(scenes = updatedScenes))
            repo.saveProject(updated)
            _uiState.update { it.copy(currentProject = updated) }
            showToast("Durasi disimpan ✓")
        }
    }

    fun deleteFullAudio() {
        val proj = _uiState.value.currentProject ?: return
        val plan = proj.plan ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val updated = proj.copy(
                fullAudio = null,
                plan = plan.copy(scenes = plan.scenes.map { it.copy(acut = null) })
            )
            repo.saveProject(updated)
            _uiState.update { it.copy(currentProject = updated) }
        }
    }

    fun uploadSceneAudio(sceneId: Int, uri: Uri) {
        val proj = _uiState.value.currentProject ?: return
        val plan = proj.plan ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Mengunggah audio…") }
            try {
                val updated = withContext(Dispatchers.IO) {
                    val file = repo.importMediaFromUri(proj.id, uri, "a$sceneId")
                        ?: throw AiException("Pilih file audio.")
                    if (AudioProcessor.mediaDuration(file) <= 0.0) {
                        file.delete()
                        throw AiException("File audio tidak terbaca. Coba format mp3 / m4a / wav.")
                    }
                    val updatedScenes = plan.scenes.map {
                        if (it.id == sceneId) it.copy(audio = file.name) else it
                    }
                    val res = proj.copy(plan = plan.copy(scenes = updatedScenes))
                    repo.saveProject(res)
                    res
                }
                _uiState.update { it.copy(currentProject = updated, busyMessage = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Gagal mengunggah audio", isError = true)
            }
        }
    }

    fun deleteSceneAudio(sceneId: Int) {
        val proj = _uiState.value.currentProject ?: return
        val plan = proj.plan ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val updatedScenes = plan.scenes.map {
                if (it.id == sceneId) it.copy(audio = null) else it
            }
            val updated = proj.copy(plan = plan.copy(scenes = updatedScenes))
            repo.saveProject(updated)
            _uiState.update { it.copy(currentProject = updated) }
        }
    }

    fun setTtsVoice(voice: String) {
        val proj = _uiState.value.currentProject ?: return
        val valid = if (voice in StudioConstants.TTS_VOICES) voice else "female"
        if (proj.ttsVoice == valid) return
        val updated = proj.copy(ttsVoice = valid)
        _uiState.update { it.copy(currentProject = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            repo.saveProject(updated)
        }
    }

    fun generateSceneTts(sceneId: Int, voiceGender: String) {
        val proj = _uiState.value.currentProject ?: return
        val plan = proj.plan ?: return
        val sc = plan.scenes.firstOrNull { it.id == sceneId } ?: return
        val pid = proj.id
        if (_uiState.value.generatingTtsSceneId != null || ttsJobs[pid]?.state == "running") {
            showToast("Pembuatan suara TTS sedang berjalan.", isError = true)
            return
        }
        val settings = _uiState.value.settings
        if ((settings.providers["gemini"]?.key ?: "").isBlank()) {
            showToast("Isi API key Google Gemini di ⚙ Pengaturan dulu untuk fitur TTS.", isError = true)
            return
        }

        val validVoice = if (voiceGender in StudioConstants.TTS_VOICES) voiceGender else "female"
        _uiState.update { it.copy(generatingTtsSceneId = sceneId) }

        viewModelScope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    val res = ai.geminiTts(
                        settings = settings,
                        narration = sc.narration,
                        theme = plan.theme,
                        narratorCue = plan.narrator,
                        sceneMood = sc.mood,
                        voiceGender = validVoice
                    )
                    val file = repo.saveMediaBytes(pid, "tts_s$sceneId", res.extension, res.bytes)
                    if (AudioProcessor.mediaDuration(file) <= 0.0) {
                        file.delete()
                        throw AiException("Audio TTS yang dihasilkan tidak valid.")
                    }
                    synchronized(repo) {
                        val p2 = repo.loadProject(pid) ?: proj
                        val p2Plan = p2.plan ?: plan
                        val oldName = p2Plan.scenes.firstOrNull { it.id == sceneId }?.audio
                        if (oldName != null && oldName != file.name) {
                            File(repo.mediaDir(pid), oldName).takeIf { it.exists() }?.delete()
                        }
                        val next = p2.copy(
                            ttsVoice = validVoice,
                            plan = p2Plan.copy(
                                scenes = p2Plan.scenes.map {
                                    if (it.id == sceneId) it.copy(audio = file.name) else it
                                }
                            )
                        )
                        repo.saveProject(next)
                        next
                    }
                }
                _uiState.update {
                    it.copy(
                        currentProject = if (it.currentProject?.id == pid) updated else it.currentProject,
                        generatingTtsSceneId = null
                    )
                }
                showToast("Suara TTS adegan $sceneId siap ✓")
            } catch (e: Exception) {
                _uiState.update { it.copy(generatingTtsSceneId = null) }
                showToast(e.message ?: "Gagal membuat suara TTS", isError = true)
            }
        }
    }

    fun generateBatchTts(voiceGender: String, force: Boolean = false) {
        val proj = _uiState.value.currentProject ?: return
        val plan = proj.plan ?: return
        val pid = proj.id
        if (_uiState.value.generatingTtsSceneId != null || ttsJobs[pid]?.state == "running") {
            showToast("Pembuatan suara TTS sedang berjalan.", isError = true)
            return
        }
        val settings = _uiState.value.settings
        if ((settings.providers["gemini"]?.key ?: "").isBlank()) {
            showToast("Isi API key Google Gemini di ⚙ Pengaturan dulu untuk fitur TTS.", isError = true)
            return
        }

        val mediaDir = repo.mediaDir(pid)
        val todo = plan.scenes.filter {
            force || it.audio == null || !File(mediaDir, it.audio).exists()
        }.map { it.id }
        if (todo.isEmpty()) {
            showToast("Semua adegan sudah memiliki audio.")
            return
        }

        val validVoice = if (voiceGender in StudioConstants.TTS_VOICES) voiceGender else "female"
        updateTtsJob(pid, JobStatus(state = "running", progress = 0, message = "Menyiapkan suara TTS…"))

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val errors = linkedMapOf<String, String>()
                var doneCount = 0
                var finishedCount = 0
                val totalTodo = todo.size.coerceAtLeast(1)

                for (sid in todo) {
                    try {
                        val p2 = repo.loadProject(pid) ?: continue
                        val p2Plan = p2.plan ?: continue
                        val sc = p2Plan.scenes.firstOrNull { it.id == sid } ?: continue
                        val res = ai.geminiTts(
                            settings = settings,
                            narration = sc.narration,
                            theme = p2Plan.theme,
                            narratorCue = p2Plan.narrator,
                            sceneMood = sc.mood,
                            voiceGender = validVoice
                        )
                        val file = repo.saveMediaBytes(pid, "tts_s$sid", res.extension, res.bytes)
                        if (AudioProcessor.mediaDuration(file) <= 0.0) {
                            file.delete()
                            throw AiException("Audio TTS tidak terbaca.")
                        }
                        synchronized(repo) {
                            val p3 = repo.loadProject(pid) ?: return@synchronized
                            val p3Plan = p3.plan ?: return@synchronized
                            val oldName = p3Plan.scenes.firstOrNull { it.id == sid }?.audio
                            if (oldName != null && oldName != file.name) {
                                File(repo.mediaDir(pid), oldName).takeIf { it.exists() }?.delete()
                            }
                            val updated = p3.copy(
                                ttsVoice = validVoice,
                                plan = p3Plan.copy(
                                    scenes = p3Plan.scenes.map {
                                        if (it.id == sid) it.copy(audio = file.name) else it
                                    }
                                )
                            )
                            repo.saveProject(updated)
                            if (_uiState.value.currentProject?.id == pid) {
                                _uiState.update { it.copy(currentProject = updated) }
                            }
                        }
                        doneCount++
                    } catch (e: Exception) {
                        val msg = e.message ?: "Error TTS"
                        errors[sid.toString()] = msg
                        if (listOf("API key", "401", "403").any { it in msg }) {
                            finishedCount++
                            updateTtsJob(
                                pid,
                                JobStatus(
                                    state = "running",
                                    progress = (100 * finishedCount / totalTodo),
                                    message = "Membuat suara TTS… $finishedCount/$totalTodo",
                                    errors = errors.toMap(),
                                    done = doneCount
                                )
                            )
                            break
                        }
                    } finally {
                        finishedCount++
                        updateTtsJob(
                            pid,
                            JobStatus(
                                state = "running",
                                progress = (100 * finishedCount / totalTodo),
                                message = "Membuat suara TTS… $finishedCount/$totalTodo",
                                errors = errors.toMap(),
                                done = doneCount
                            )
                        )
                    }
                }

                val finalErrs = errors.toMap()
                val doneMsg = if (finalErrs.isEmpty()) "TTS selesai" else "Selesai dengan ${finalErrs.size} error"
                updateTtsJob(
                    pid,
                    JobStatus(
                        state = "done",
                        progress = 100,
                        message = doneMsg,
                        errors = finalErrs,
                        done = doneCount
                    )
                )
                showToast(
                    if (finalErrs.isEmpty()) "Semua suara TTS siap ✓" else "TTS selesai (${finalErrs.size} gagal)",
                    isError = finalErrs.isNotEmpty()
                )
            } catch (e: Exception) {
                updateTtsJob(pid, JobStatus(state = "error", progress = 0, message = e.message ?: "Error TTS"))
            }
        }
    }

    private fun updateTtsJob(pid: String, status: JobStatus) {
        ttsJobs[pid] = status
        if (_uiState.value.currentProject?.id == pid) {
            _uiState.update { it.copy(ttsJob = status) }
        }
    }

    // ---------- Gambar ----------

    fun uploadRefImage(uri: Uri) {
        val proj = _uiState.value.currentProject ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Mengunggah acuan…") }
            try {
                val updated = withContext(Dispatchers.IO) {
                    val name = repo.importImageFromUri(proj.id, uri, maxSide = 1536, prefix = "ref")
                        ?: throw AiException("File bukan gambar yang valid.")
                    val res = proj.copy(refImage = name)
                    repo.saveProject(res)
                    res
                }
                _uiState.update { it.copy(currentProject = updated, busyMessage = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Gagal mengunggah acuan", isError = true)
            }
        }
    }

    fun deleteRefImage() {
        val proj = _uiState.value.currentProject ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val updated = proj.copy(refImage = null)
            repo.saveProject(updated)
            _uiState.update { it.copy(currentProject = updated) }
        }
    }

    fun uploadSceneImage(sceneId: Int, uri: Uri) {
        val proj = _uiState.value.currentProject ?: return
        val plan = proj.plan ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Mengunggah gambar…") }
            try {
                val updated = withContext(Dispatchers.IO) {
                    val name = repo.importImageFromUri(proj.id, uri, maxSide = null, prefix = "s${sceneId}_up")
                        ?: throw AiException("File bukan gambar yang valid.")
                    val updatedScenes = plan.scenes.map {
                        if (it.id == sceneId) it.copy(image = name) else it
                    }
                    val res = proj.copy(plan = plan.copy(scenes = updatedScenes))
                    repo.saveProject(res)
                    res
                }
                _uiState.update { it.copy(currentProject = updated, busyMessage = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Gagal mengunggah gambar", isError = true)
            }
        }
    }

    fun generateImages(ids: List<Int>? = null, force: Boolean = false) {
        val proj = _uiState.value.currentProject ?: return
        val plan = proj.plan ?: run {
            showToast("Buat rancangan dulu.", isError = true)
            return
        }
        val pid = proj.id
        if (imageJobs[pid]?.state == "running") {
            showToast("Pembuatan gambar sedang berjalan.", isError = true)
            return
        }
        val settings = _uiState.value.settings
        when (settings.imageProvider) {
            "gemini" -> {
                if ((settings.providers["gemini"]?.key ?: "").isBlank()) {
                    showToast("Isi API key Gemini di ⚙ Pengaturan dulu (dipakai untuk Nano Banana).", isError = true)
                    return
                }
            }
            "openrouter" -> {
                if ((settings.providers["openrouter"]?.key ?: "").isBlank()) {
                    showToast("Isi API key OpenRouter di ⚙ Pengaturan dulu.", isError = true)
                    return
                }
            }
            else -> {
                if (settings.cf.accountId.isBlank() || settings.cf.token.isBlank()) {
                    showToast("Isi Cloudflare Account ID & API Token di ⚙ Pengaturan dulu.", isError = true)
                    return
                }
            }
        }

        val initialStatus = JobStatus(state = "running", progress = 0, message = "Menyiapkan…")
        updateImageJob(pid, initialStatus)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val useRefs = settings.imageProvider == "gemini" || settings.imageProvider == "openrouter"
                val todo = plan.scenes
                    .filter { (ids == null || it.id in ids) && (force || it.image == null) }
                    .map { it.id }
                    .toMutableList()

                val errors = ConcurrentHashMap<String, String>()
                val doneCount = AtomicInteger(0)
                val finishedCount = AtomicInteger(0)
                val stopFlag = AtomicBoolean(false)
                val totalTodo = todo.size.coerceAtLeast(1)

                fun getRefs(sid: Int): List<File> {
                    val p2 = repo.loadProject(pid) ?: return emptyList()
                    val ref = p2.refImage
                    if (ref != null) {
                        val rf = File(repo.imgDir(pid), ref)
                        if (rf.exists()) return listOf(rf)
                    }
                    val p2Plan = p2.plan ?: return emptyList()
                    for (s in p2Plan.scenes) {
                        if (s.id != sid && s.image != null) {
                            val sf = File(repo.imgDir(pid), s.image)
                            if (sf.exists()) return listOf(sf)
                        }
                    }
                    return emptyList()
                }

                fun work(sid: Int) {
                    if (stopFlag.get()) return
                    try {
                        val p2 = repo.loadProject(pid) ?: return
                        val p2Plan = p2.plan ?: return
                        val sc = p2Plan.scenes.firstOrNull { it.id == sid } ?: return
                        val refs = if (useRefs) {
                            getRefs(sid).mapNotNull { BitmapFactory.decodeFile(it.absolutePath) }
                        } else null
                        val seed = p2.seed + sid * 7 + (if (force) Random.nextInt(1, 9999) else 0)
                        val img: Bitmap = try {
                            ai.generateImage(settings, finalPrompt(p2Plan, sc), seed, refs)
                        } finally {
                            refs?.forEach { it.recycle() }
                        }
                        val name = "s${sid}_${System.currentTimeMillis() % 1_000_000_000L}.jpg"
                        repo.saveBitmapAsJpeg(pid, name, img, 93)
                        img.recycle()

                        synchronized(repo) {
                            val p3 = repo.loadProject(pid) ?: return@synchronized
                            val p3Plan = p3.plan ?: return@synchronized
                            val updated = p3.copy(
                                plan = p3Plan.copy(
                                    scenes = p3Plan.scenes.map { if (it.id == sid) it.copy(image = name) else it }
                                )
                            )
                            repo.saveProject(updated)
                            if (_uiState.value.currentProject?.id == pid) {
                                _uiState.update { it.copy(currentProject = updated) }
                            }
                        }
                        doneCount.incrementAndGet()
                    } catch (e: Exception) {
                        val msg = e.message ?: "Error tidak diketahui"
                        errors[sid.toString()] = msg
                        if (listOf("Token", "Account ID", "401", "403", "API key").any { it in msg }) {
                            stopFlag.set(true)
                        }
                    } finally {
                        val fin = finishedCount.incrementAndGet()
                        val prev = imageJobs[pid] ?: JobStatus()
                        updateImageJob(
                            pid,
                            prev.copy(
                                state = "running",
                                progress = (100 * fin / totalTodo),
                                message = "Membuat gambar… $fin/$totalTodo",
                                errors = errors.toMap(),
                                done = doneCount.get()
                            )
                        )
                    }
                }

                if (useRefs && todo.isNotEmpty() && getRefs(todo.first()).isEmpty()) {
                    val anchorId = todo.removeAt(0)
                    updateImageJob(
                        pid,
                        (imageJobs[pid] ?: JobStatus()).copy(message = "Membuat gambar acuan gaya & tokoh…")
                    )
                    work(anchorId)
                }

                val sem = Semaphore(if (useRefs) 2 else 3)
                val jobs = todo.map { sid ->
                    launch(Dispatchers.IO) {
                        sem.withPermit {
                            work(sid)
                        }
                    }
                }
                jobs.forEach { it.join() }

                val finalErrs = errors.toMap()
                val doneMsg = if (finalErrs.isEmpty()) "Selesai" else "Selesai dengan ${finalErrs.size} error"
                updateImageJob(
                    pid,
                    JobStatus(
                        state = "done",
                        progress = 100,
                        message = doneMsg,
                        errors = finalErrs,
                        done = doneCount.get()
                    )
                )
                showToast("Selesai ✓", isError = finalErrs.isNotEmpty())
            } catch (e: Exception) {
                updateImageJob(
                    pid,
                    JobStatus(state = "error", progress = 0, message = e.message ?: "Error")
                )
            }
        }
    }

    private fun updateImageJob(pid: String, status: JobStatus) {
        imageJobs[pid] = status
        if (_uiState.value.currentProject?.id == pid) {
            _uiState.update { it.copy(imgJob = status) }
        }
    }

    // ---------- Render ----------

    fun uploadBgm(uri: Uri) {
        val proj = _uiState.value.currentProject ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Mengunggah musik…") }
            try {
                val updated = withContext(Dispatchers.IO) {
                    val file = repo.importMediaFromUri(proj.id, uri, "bgm")
                        ?: throw AiException("Pilih file musik.")
                    if (AudioProcessor.mediaDuration(file) <= 0.0) {
                        file.delete()
                        throw AiException("File musik tidak terbaca.")
                    }
                    val res = proj.copy(bgm = file.name)
                    repo.saveProject(res)
                    res
                }
                _uiState.update { it.copy(currentProject = updated, busyMessage = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Gagal mengunggah musik", isError = true)
            }
        }
    }

    fun deleteBgm() {
        val proj = _uiState.value.currentProject ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val updated = proj.copy(bgm = null)
            repo.saveProject(updated)
            _uiState.update { it.copy(currentProject = updated) }
        }
    }

    fun startRender() {
        val proj = _uiState.value.currentProject ?: return
        if (proj.plan == null) {
            showToast("Buat rancangan dulu.", isError = true)
            return
        }
        val pid = proj.id
        if (renderJobs[pid]?.state == "running") {
            showToast("Render sedang berjalan.", isError = true)
            return
        }

        updateRenderJob(pid, JobStatus(state = "running", progress = 0, message = "Menyiapkan…", hasVideo = false))
        viewModelScope.launch(Dispatchers.Default) {
            try {
                encoder.renderProject(pid) { status ->
                    updateRenderJob(pid, status)
                }
                val list = withContext(Dispatchers.IO) { repo.listProjects() }
                _uiState.update { it.copy(projects = list) }
            } catch (e: Exception) {
                e.printStackTrace()
                updateRenderJob(
                    pid,
                    JobStatus(
                        state = "error",
                        progress = 0,
                        message = e.message ?: "Render gagal",
                        hasVideo = repo.videoFile(pid).exists()
                    )
                )
            }
        }
    }

    private fun updateRenderJob(pid: String, status: JobStatus) {
        renderJobs[pid] = status
        if (_uiState.value.currentProject?.id == pid) {
            _uiState.update { it.copy(renderJob = status) }
        }
    }

    fun exportVideo(uri: Uri) {
        val pid = _uiState.value.currentProject?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Menyimpan MP4…") }
            val ok = withContext(Dispatchers.IO) { repo.exportVideoToUri(pid, uri) }
            _uiState.update { it.copy(busyMessage = null) }
            if (ok) showToast("Video MP4 disimpan ✓") else showToast("Gagal menyimpan video", isError = true)
        }
    }

    // ---------- Settings ----------

    fun saveSettings(newSettings: AppSettings) {
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Menyimpan…") }
            withContext(Dispatchers.IO) {
                repo.saveSettings(newSettings)
            }
            _uiState.update { it.copy(settings = newSettings, busyMessage = null) }
            showToast("Pengaturan tersimpan ✓")
        }
    }

    fun loadProviderModels(providerKey: String, apiKey: String, baseUrl: String?) {
        if (apiKey.isBlank()) {
            showToast("Isi API key dulu", isError = true)
            return
        }
        viewModelScope.launch {
            try {
                val models = withContext(Dispatchers.IO) {
                    ai.listModels(_uiState.value.settings, providerKey, apiKey, baseUrl, onlyImage = false)
                }
                _uiState.update {
                    val map = it.providerModels.toMutableMap()
                    map[providerKey] = models
                    it.copy(providerModels = map)
                }
                showToast("${models.size} model ditemukan ✓")
            } catch (e: Exception) {
                showToast(e.message ?: "Gagal ambil daftar model", isError = true)
            }
        }
    }

    fun loadGeminiImageModels(geminiKey: String) {
        if (geminiKey.isBlank()) {
            showToast("Isi API key Gemini dulu (di bagian Google Gemini)", isError = true)
            return
        }
        viewModelScope.launch {
            try {
                val models = withContext(Dispatchers.IO) {
                    ai.listModels(_uiState.value.settings, "gemini", geminiKey, null, onlyImage = true)
                }
                _uiState.update { it.copy(geminiImageModels = models) }
                showToast("${models.size} model gambar ditemukan ✓")
            } catch (e: Exception) {
                showToast(e.message ?: "Gagal ambil daftar model gambar", isError = true)
            }
        }
    }

    fun loadOpenRouterImageModels(openRouterKey: String) {
        if (openRouterKey.isBlank()) {
            showToast("Isi API key OpenRouter dulu (di bagian OpenRouter)", isError = true)
            return
        }
        viewModelScope.launch {
            try {
                val models = withContext(Dispatchers.IO) {
                    ai.openRouterImageModels(openRouterKey)
                }
                _uiState.update { it.copy(openRouterImageModels = models) }
                showToast("${models.size} model gambar OpenRouter ditemukan ✓")
            } catch (e: Exception) {
                showToast(e.message ?: "Gagal ambil daftar model gambar OpenRouter", isError = true)
            }
        }
    }

    fun testImageGenerator(draftSettings: AppSettings) {
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Menguji generator gambar…") }
            try {
                val res = withContext(Dispatchers.IO) {
                    ai.testImageProvider(draftSettings)
                }
                _uiState.update { it.copy(busyMessage = null) }
                showToast("Berhasil ✓ ${res.model.substringAfterLast('/')} · ${res.size} (${res.sec} dtk)")
            } catch (e: Exception) {
                _uiState.update { it.copy(busyMessage = null) }
                showToast(e.message ?: "Uji gambar gagal", isError = true)
            }
        }
    }

    fun uploadCustomFont(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "Menyimpan font…") }
            val ok = withContext(Dispatchers.IO) { repo.importCustomFont(uri) }
            val hasFont = withContext(Dispatchers.IO) { repo.hasCustomFont() }
            _uiState.update { it.copy(busyMessage = null, hasCustomFont = hasFont) }
            if (ok) showToast("Font tersimpan ✓") else showToast("Format font harus .ttf atau .otf", isError = true)
        }
    }
}
