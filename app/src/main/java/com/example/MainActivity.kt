package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.StoryPlan
import com.example.ui.StudioScreen
import com.example.ui.StudioViewModel
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.IdeScreen
import com.example.ui.screens.ImagesScreen
import com.example.ui.screens.PlanScreen
import com.example.ui.screens.RenderScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VoiceScreen
import com.example.ui.theme.BadRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.ElectricIndigoLight
import com.example.ui.theme.IndigoInk
import com.example.ui.theme.IndigoInk2
import com.example.ui.theme.OkGreen
import com.example.ui.theme.StudioCeritaTheme
import com.example.ui.theme.WarmGold
import com.example.ui.theme.WarmGoldInk
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            StudioCeritaTheme {
                StudioCeritaApp()
            }
        }
    }
}

@Composable
fun StudioCeritaApp(vm: StudioViewModel = viewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()

    var planDraft by remember(state.currentProject?.id, state.currentProject?.plan) {
        mutableStateOf(state.currentProject?.plan)
    }

    LaunchedEffect(state.toast?.id) {
        val toast = state.toast ?: return@LaunchedEffect
        delay(if (toast.isError) 5200L else 2400L)
        vm.clearToast()
    }

    val steps = listOf(
        StudioScreen.NEW to "Ide",
        StudioScreen.PLAN to "Rancangan",
        StudioScreen.VOICE to "Narasi",
        StudioScreen.IMAGES to "Gambar",
        StudioScreen.RENDER to "Render"
    )
    val showSteps = state.screen in steps.map { it.first }
    val proj = state.currentProject
    val hasPlan = proj?.plan != null
    val scenes = proj?.plan?.scenes.orEmpty()
    val hasAudio = scenes.isNotEmpty() && scenes.all { it.audio != null || it.acut != null }
    val hasImages = scenes.isNotEmpty() && scenes.all { it.image != null }
    val hasVideo = state.renderJob.hasVideo

    fun go(target: StudioScreen) {
        vm.navigate(target, autoSavePlan = if (state.screen == StudioScreen.PLAN) planDraft else null)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top App Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(IndigoInk, IndigoInk2)))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 800.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { go(StudioScreen.HOME) }
                            .padding(end = 6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Brush.linearGradient(listOf(WarmGold, Color(0xFFFF8A5B)))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoStories,
                                contentDescription = "Studio Cerita",
                                tint = WarmGoldInk,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = buildAnnotatedString {
                                append("Studio ")
                                withStyle(SpanStyle(color = WarmGold)) {
                                    append("Cerita")
                                }
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val onHome = state.screen == StudioScreen.HOME
                        Surface(
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { go(StudioScreen.HOME) }
                                .testTag("header_projects_button"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (onHome) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(
                                1.dp,
                                if (onHome) WarmGold.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.16f)
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderCopy,
                                    contentDescription = null,
                                    tint = if (onHome) WarmGold else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Proyek",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        val onSettings = state.screen == StudioScreen.SETTINGS
                        Surface(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { go(StudioScreen.SETTINGS) }
                                .testTag("header_settings_button"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (onSettings) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(
                                1.dp,
                                if (onSettings) WarmGold.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.16f)
                            )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Pengaturan",
                                    tint = if (onSettings) WarmGold else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Step navigation bar
            if (showSteps) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .widthIn(max = 800.dp)
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            steps.forEachIndexed { idx, (screen, label) ->
                                val isOn = state.screen == screen
                                val enabled = idx == 0 || hasPlan
                                val completed = when (screen) {
                                    StudioScreen.NEW -> hasPlan
                                    StudioScreen.PLAN -> hasPlan && (hasAudio || hasImages || hasVideo)
                                    StudioScreen.VOICE -> hasAudio
                                    StudioScreen.IMAGES -> hasImages
                                    StudioScreen.RENDER -> hasVideo
                                    else -> false
                                }
                                val bgColor by animateColorAsState(
                                    targetValue = when {
                                        isOn -> ElectricIndigo
                                        completed -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    },
                                    label = "step_bg"
                                )
                                val shape = RoundedCornerShape(14.dp)
                                Surface(
                                    modifier = Modifier
                                        .clip(shape)
                                        .clickable(enabled = enabled) { go(screen) }
                                        .testTag("step_${screen.name.lowercase()}"),
                                    shape = shape,
                                    color = bgColor,
                                    border = BorderStroke(
                                        1.dp,
                                        when {
                                            isOn -> ElectricIndigoLight
                                            completed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                            else -> MaterialTheme.colorScheme.outline
                                        }
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        isOn -> Color.White.copy(alpha = 0.22f)
                                                        completed -> OkGreen
                                                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
                                                    }
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (completed && !isOn) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            } else {
                                                Text(
                                                    text = "${idx + 1}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isOn) Color.White
                                                    else if (!enabled) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = when {
                                                isOn -> Color.White
                                                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                                completed -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Content
            Box(modifier = Modifier.weight(1f)) {
                when (state.screen) {
                    StudioScreen.HOME -> HomeScreen(
                        projects = state.projects,
                        onNewProject = { vm.startNewProject() },
                        onOpenProject = { vm.openProject(it) },
                        onDeleteProject = { vm.deleteProject(it) }
                    )

                    StudioScreen.NEW -> IdeScreen(
                        ideaText = state.draftIdea,
                        opts = state.draftOpts,
                        ideas = state.ideas,
                        settings = state.settings,
                        onIdeaChange = { vm.updateDraftIdea(it) },
                        onOptsChange = { vm.updateDraftOpts(it) },
                        onRequestIdeas = { vm.requestIdeas() },
                        onPickIdea = { vm.pickIdea(it) },
                        onGeneratePlan = { vm.createProjectAndGeneratePlan() },
                        onBack = { go(StudioScreen.HOME) }
                    )

                    StudioScreen.PLAN -> {
                        val activePlan: StoryPlan? = planDraft ?: state.currentProject?.plan
                        if (activePlan != null) {
                            PlanScreen(
                                plan = activePlan,
                                onPlanDraftChanged = { planDraft = it },
                                onSavePlan = { vm.savePlan(it) },
                                onNextVoice = { edited ->
                                    vm.savePlan(edited, silent = false) {
                                        vm.navigate(StudioScreen.VOICE)
                                    }
                                },
                                onReviseWithAi = { edited, instr -> vm.revisePlanWithAi(edited, instr) },
                                onCopied = { vm.showToast("Disalin ✓") },
                                onToastError = { vm.showToast(it, isError = true) },
                                onBack = { edited ->
                                    vm.navigate(StudioScreen.NEW, autoSavePlan = edited)
                                }
                            )
                        }
                    }

                    StudioScreen.VOICE -> {
                        val activeProj = state.currentProject
                        if (activeProj != null) {
                            VoiceScreen(
                                project = activeProj,
                                mediaDir = vm.repo.mediaDir(activeProj.id),
                                ttsJob = state.ttsJob,
                                generatingTtsSceneId = state.generatingTtsSceneId,
                                onSelectTtsVoice = { vm.setTtsVoice(it) },
                                onGenerateSceneTts = { sid, voice -> vm.generateSceneTts(sid, voice) },
                                onGenerateBatchTts = { voice, force -> vm.generateBatchTts(voice, force) },
                                onUploadFullAudio = { vm.uploadFullAudio(it) },
                                onSaveAudioCuts = { vm.saveAudioCuts(it) },
                                onDeleteFullAudio = { vm.deleteFullAudio() },
                                onUploadSceneAudio = { sid, uri -> vm.uploadSceneAudio(sid, uri) },
                                onDeleteSceneAudio = { vm.deleteSceneAudio(it) },
                                onCopied = { vm.showToast("Disalin ✓") },
                                onNextImages = { go(StudioScreen.IMAGES) },
                                onBack = { go(StudioScreen.PLAN) }
                            )
                        }
                    }

                    StudioScreen.IMAGES -> {
                        val activeProj = state.currentProject
                        if (activeProj != null) {
                            ImagesScreen(
                                project = activeProj,
                                imgDir = vm.repo.imgDir(activeProj.id),
                                settings = state.settings,
                                jobStatus = state.imgJob,
                                onUploadRef = { vm.uploadRefImage(it) },
                                onDeleteRef = { vm.deleteRefImage() },
                                onGenerateMissing = { vm.generateImages(ids = null, force = false) },
                                onGenerateAllForce = { vm.generateImages(ids = null, force = true) },
                                onGenerateOne = { sid -> vm.generateImages(ids = listOf(sid), force = true) },
                                onUploadSceneImage = { sid, uri -> vm.uploadSceneImage(sid, uri) },
                                onCopied = { vm.showToast("Prompt gambar disalin ✓") },
                                onNextRender = { go(StudioScreen.RENDER) },
                                onBack = { go(StudioScreen.VOICE) }
                            )
                        }
                    }

                    StudioScreen.RENDER -> {
                        val activeProj = state.currentProject
                        if (activeProj != null) {
                            RenderScreen(
                                project = activeProj,
                                imgDir = vm.repo.imgDir(activeProj.id),
                                mediaDir = vm.repo.mediaDir(activeProj.id),
                                videoFile = vm.repo.videoFile(activeProj.id),
                                renderJob = state.renderJob,
                                onUploadBgm = { vm.uploadBgm(it) },
                                onDeleteBgm = { vm.deleteBgm() },
                                onStartRender = { vm.startRender() },
                                onExportVideo = { vm.exportVideo(it) },
                                onBack = { go(StudioScreen.IMAGES) }
                            )
                        }
                    }

                    StudioScreen.SETTINGS -> SettingsScreen(
                        settings = state.settings,
                        hasCustomFont = state.hasCustomFont,
                        providerModels = state.providerModels,
                        geminiImageModels = state.geminiImageModels,
                        openRouterImageModels = state.openRouterImageModels,
                        onLoadProviderModels = { k, key, base -> vm.loadProviderModels(k, key, base) },
                        onLoadGeminiImageModels = { key -> vm.loadGeminiImageModels(key) },
                        onLoadOpenRouterImageModels = { key -> vm.loadOpenRouterImageModels(key) },
                        onTestImage = { vm.testImageGenerator(it) },
                        onUploadFont = { vm.uploadCustomFont(it) },
                        onSaveSettings = { vm.saveSettings(it) },
                        onBack = { go(StudioScreen.HOME) }
                    )
                }
            }
        }

        // Busy overlay
        if (state.busyMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x990A0D22))
                    .clickable(enabled = false) {},
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = IndigoInk,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .padding(24.dp)
                        .widthIn(min = 240.dp, max = 360.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp)
                    ) {
                        CircularProgressIndicator(
                            color = WarmGold,
                            strokeWidth = 3.5.dp,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = state.busyMessage ?: "Memproses…",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Toast banner
        AnimatedVisibility(
            visible = state.toast != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            state.toast?.let { toast ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (toast.isError) BadRed else IndigoInk,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    shadowElevation = 10.dp,
                    modifier = Modifier.widthIn(max = 520.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Icon(
                            imageVector = if (toast.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = if (toast.isError) Color.White else WarmGold,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = toast.text,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}
