package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.sp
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
import com.example.ui.theme.StudioCeritaTheme
import com.example.ui.theme.WarmGold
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
        StudioScreen.NEW to "1 Ide",
        StudioScreen.PLAN to "2 Rancangan",
        StudioScreen.VOICE to "3 Narasi",
        StudioScreen.IMAGES to "4 Gambar",
        StudioScreen.RENDER to "5 Render"
    )
    val showSteps = state.screen in steps.map { it.first }
    val hasPlan = state.currentProject?.plan != null

    fun go(target: StudioScreen) {
        vm.navigate(target, autoSavePlan = if (state.screen == StudioScreen.PLAN) planDraft else null)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(IndigoInk, IndigoInk2)))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.linearGradient(listOf(WarmGold, Color(0xFFFF8A5B)))),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("📖", fontSize = 16.sp)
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
                        Surface(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { go(StudioScreen.HOME) }
                                .testTag("header_projects_button"),
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "Proyek",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .widthIn(min = 42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { go(StudioScreen.SETTINGS) }
                                .testTag("header_settings_button"),
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "⚙",
                                    color = Color.White,
                                    fontSize = 16.sp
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
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        steps.forEachIndexed { idx, (screen, label) ->
                            val isOn = state.screen == screen
                            val enabled = idx == 0 || hasPlan
                            val shape = RoundedCornerShape(12.dp)
                            Box(
                                modifier = Modifier
                                    .widthIn(min = 92.dp)
                                    .clip(shape)
                                    .then(
                                        when {
                                            isOn -> Modifier.background(
                                                Brush.linearGradient(listOf(ElectricIndigo, ElectricIndigoLight))
                                            )
                                            else -> Modifier.background(MaterialTheme.colorScheme.primaryContainer)
                                        }
                                    )
                                    .clickable(enabled = enabled) { go(screen) }
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("step_${screen.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = when {
                                        isOn -> Color.White
                                        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1
                                )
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
                                onToastError = { vm.showToast(it, isError = true) },
                                onBack = { edited ->
                                    vm.navigate(StudioScreen.NEW, autoSavePlan = edited)
                                }
                            )
                        }
                    }

                    StudioScreen.VOICE -> {
                        val proj = state.currentProject
                        if (proj != null) {
                            VoiceScreen(
                                project = proj,
                                mediaDir = vm.repo.mediaDir(proj.id),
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
                        val proj = state.currentProject
                        if (proj != null) {
                            ImagesScreen(
                                project = proj,
                                imgDir = vm.repo.imgDir(proj.id),
                                settings = state.settings,
                                jobStatus = state.imgJob,
                                onUploadRef = { vm.uploadRefImage(it) },
                                onDeleteRef = { vm.deleteRefImage() },
                                onGenerateMissing = { vm.generateImages(ids = null, force = false) },
                                onGenerateAllForce = { vm.generateImages(ids = null, force = true) },
                                onGenerateOne = { sid -> vm.generateImages(ids = listOf(sid), force = true) },
                                onUploadSceneImage = { sid, uri -> vm.uploadSceneImage(sid, uri) },
                                onNextRender = { go(StudioScreen.RENDER) },
                                onBack = { go(StudioScreen.VOICE) }
                            )
                        }
                    }

                    StudioScreen.RENDER -> {
                        val proj = state.currentProject
                        if (proj != null) {
                            RenderScreen(
                                project = proj,
                                imgDir = vm.repo.imgDir(proj.id),
                                mediaDir = vm.repo.mediaDir(proj.id),
                                videoFile = vm.repo.videoFile(proj.id),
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
                        onLoadProviderModels = { k, key, base -> vm.loadProviderModels(k, key, base) },
                        onLoadGeminiImageModels = { key -> vm.loadGeminiImageModels(key) },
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
                    .background(Color(0xAA0B0E24))
                    .clickable(enabled = false) {},
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 4.dp,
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

        // Toast banner
        AnimatedVisibility(
            visible = state.toast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            state.toast?.let { toast ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (toast.isError) BadRed else IndigoInk,
                    shadowElevation = 8.dp,
                    modifier = Modifier.widthIn(max = 520.dp)
                ) {
                    Text(
                        text = toast.text,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)
                    )
                }
            }
        }
    }
}
