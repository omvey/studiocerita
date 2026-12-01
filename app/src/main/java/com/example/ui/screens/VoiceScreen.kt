package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.model.JobStatus
import com.example.model.ProjectData
import com.example.model.StudioConstants
import com.example.ui.components.ErrorBox
import com.example.ui.components.FieldLabel
import com.example.ui.components.GoldAccentCard
import com.example.ui.components.HintText
import com.example.ui.components.InlineAudioPlayer
import com.example.ui.components.PreBox
import com.example.ui.components.SectionHeader
import com.example.ui.components.StickyBottomBar
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioChoiceChips
import com.example.ui.components.StudioProgressBar
import com.example.ui.components.StudioTextField
import com.example.ui.components.TagChip
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.OkBg
import com.example.ui.theme.OkGreen
import java.io.File
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceScreen(
    project: ProjectData,
    mediaDir: File,
    ttsJob: JobStatus,
    generatingTtsSceneId: Int?,
    onSelectTtsVoice: (String) -> Unit,
    onGenerateSceneTts: (Int, String) -> Unit,
    onGenerateBatchTts: (String, Boolean) -> Unit,
    onUploadFullAudio: (Uri) -> Unit,
    onSaveAudioCuts: (List<Double>) -> Unit,
    onDeleteFullAudio: () -> Unit,
    onUploadSceneAudio: (Int, Uri) -> Unit,
    onDeleteSceneAudio: (Int) -> Unit,
    onCopied: () -> Unit,
    onNextImages: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val plan = project.plan ?: return
    val scenes = plan.scenes
    val context = LocalContext.current
    val fullScript = remember(scenes) { scenes.joinToString("\n\n") { it.narration } }

    var pendingSceneId by remember { mutableIntStateOf(-1) }
    val fullAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onUploadFullAudio(it) }
    }
    val sceneAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && pendingSceneId > 0) {
            onUploadSceneAudio(pendingSceneId, uri)
        }
    }

    var cutInputs by remember(project.fullAudio, scenes.size, scenes.map { it.acut?.dur }) {
        mutableStateOf(scenes.map { sc -> sc.acut?.dur?.toString() ?: "" })
    }
    val totalCutDur = cutInputs.sumOf { it.toDoubleOrNull() ?: 0.0 }

    val selectedVoice = project.ttsVoice.takeIf { it in StudioConstants.TTS_VOICES } ?: "female"
    val voiceOptions = StudioConstants.TTS_VOICES.entries.map { (k, v) -> k to v.first }
    val themeLabel = StudioConstants.THEMES[plan.theme]?.label ?: plan.theme
    val missingTtsCount = scenes.count { sc ->
        sc.audio == null || !File(mediaDir, sc.audio).exists()
    }
    val isTtsBusy = ttsJob.state == "running" || generatingTtsSceneId != null

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 800.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            StudioCard {
                SectionHeader(
                    title = "Naskah Narasi",
                    subtitle = "Buat suara otomatis (TTS) per adegan atau unggah rekaman sendiri",
                    icon = Icons.Rounded.Mic
                )
                FieldLabel("🎙 Arahan narator")
                PreBox(plan.narrator.ifBlank { "-" })
                FieldLabel("Naskah lengkap")
                PreBox(fullScript)
                Spacer(Modifier.height(6.dp))
                StudioButton(
                    text = "Salin naskah",
                    onClick = { copyToClipboard(context, fullScript, onCopied) },
                    icon = Icons.Rounded.ContentCopy,
                    style = StudioBtnStyle.SECONDARY,
                    small = true,
                    testTag = "copy_full_script_button"
                )
            }

            StudioCard {
                SectionHeader(
                    title = "Opsi A · Audio Narasi Penuh",
                    subtitle = "Unggah 1 file audio, aplikasi membagi otomatis lewat jeda suara",
                    icon = Icons.Rounded.AudioFile
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioButton(
                        text = if (project.fullAudio != null) "Ganti file" else "Unggah audio penuh",
                        onClick = { fullAudioPicker.launch(arrayOf("audio/*", "video/*")) },
                        icon = Icons.Rounded.UploadFile,
                        style = StudioBtnStyle.GOLD,
                        small = true,
                        testTag = "upload_full_audio_button"
                    )
                    if (project.fullAudio != null) {
                        StudioButton(
                            text = "Hapus",
                            onClick = onDeleteFullAudio,
                            icon = Icons.Rounded.DeleteOutline,
                            style = StudioBtnStyle.DANGER,
                            small = true,
                            testTag = "delete_full_audio_button"
                        )
                    }
                }

                val fullFile = project.fullAudio?.let { File(mediaDir, it) }?.takeIf { it.exists() }
                if (fullFile != null) {
                    InlineAudioPlayer(file = fullFile)
                    HintText("Periksa & sesuaikan durasi tiap adegan bila batasnya kurang pas (detik):")
                    Spacer(Modifier.height(8.dp))
                    scenes.forEachIndexed { idx, sc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${idx + 1}. ${sc.title}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            StudioTextField(
                                value = cutInputs.getOrElse(idx) { "" },
                                onValueChange = { v ->
                                    val next = cutInputs.toMutableList()
                                    next[idx] = v
                                    cutInputs = next
                                },
                                modifier = Modifier.width(96.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StudioButton(
                            text = "Simpan durasi",
                            onClick = {
                                val parsed = cutInputs.map { (it.toDoubleOrNull() ?: 1.5).coerceAtLeast(1.2) }
                                onSaveAudioCuts(parsed)
                            },
                            icon = Icons.Rounded.Save,
                            style = StudioBtnStyle.PRIMARY,
                            small = true,
                            testTag = "save_cuts_button"
                        )
                        TagChip(String.format(Locale.US, "Total %.1f dtk", totalCutDur))
                    }
                }
            }

            StudioCard {
                SectionHeader(
                    title = "Opsi B · Audio & TTS Per Adegan",
                    subtitle = "Lebih presisi. Bisa buat TTS otomatis atau unggah per adegan",
                    icon = Icons.Rounded.GraphicEq,
                    trailing = {
                        TagChip("Tema: $themeLabel")
                    }
                )
                FieldLabel("Suara TTS (Bahasa Indonesia · gaya sesuai tema)")
                StudioChoiceChips(
                    selectedKey = selectedVoice,
                    options = voiceOptions,
                    onSelected = onSelectTtsVoice,
                    testTagPrefix = "tts_voice"
                )
                HintText("Gaya bicara menyesuaikan tema $themeLabel dan suasana tiap adegan (pakai API key Gemini).")
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (missingTtsCount > 0) {
                        StudioButton(
                            text = "Buat TTS ($missingTtsCount kosong)",
                            onClick = { onGenerateBatchTts(selectedVoice, false) },
                            icon = Icons.Rounded.AutoAwesome,
                            style = StudioBtnStyle.PRIMARY,
                            small = true,
                            enabled = !isTtsBusy,
                            testTag = "generate_missing_tts_button"
                        )
                    }
                    StudioButton(
                        text = if (missingTtsCount == 0) "Buat ulang semua TTS" else "Buat ulang semua",
                        onClick = { onGenerateBatchTts(selectedVoice, true) },
                        icon = Icons.Rounded.Refresh,
                        style = if (missingTtsCount == 0) StudioBtnStyle.PRIMARY else StudioBtnStyle.SECONDARY,
                        small = true,
                        enabled = !isTtsBusy,
                        testTag = "generate_all_tts_button"
                    )
                }
                if (ttsJob.state == "running") {
                    Spacer(Modifier.height(12.dp))
                    StudioProgressBar(progress = ttsJob.progress)
                    HintText(ttsJob.message)
                } else if (ttsJob.errors.isNotEmpty()) {
                    ErrorBox("⚠ ${ttsJob.errors.entries.joinToString(" | ") { "Adegan ${it.key}: ${it.value}" }}")
                }
            }

            scenes.forEachIndexed { idx, sc ->
                val sceneFile = sc.audio?.let { File(mediaDir, it) }?.takeIf { it.exists() }
                val isThisGenerating = generatingTtsSceneId == sc.id
                GoldAccentCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${idx + 1}. ${sc.title}",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        if (sceneFile != null) {
                            TagChip("✓ Audio Siap", textColor = OkGreen, bgColor = OkBg)
                        }
                    }
                    PreBox(sc.narration)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StudioButton(
                            text = when {
                                isThisGenerating -> "Membuat suara…"
                                sceneFile != null -> "Buat ulang TTS"
                                else -> "Buat TTS"
                            },
                            onClick = { onGenerateSceneTts(sc.id, selectedVoice) },
                            icon = Icons.Rounded.RecordVoiceOver,
                            style = StudioBtnStyle.PRIMARY,
                            small = true,
                            enabled = !isTtsBusy,
                            testTag = "tts_scene_${sc.id}"
                        )
                        StudioButton(
                            text = "Salin",
                            onClick = { copyToClipboard(context, sc.narration, onCopied) },
                            icon = Icons.Rounded.ContentCopy,
                            style = StudioBtnStyle.SECONDARY,
                            small = true
                        )
                        StudioButton(
                            text = if (sceneFile != null) "Ganti audio" else "Unggah audio",
                            onClick = {
                                pendingSceneId = sc.id
                                sceneAudioPicker.launch(arrayOf("audio/*", "video/*"))
                            },
                            icon = Icons.Rounded.UploadFile,
                            style = StudioBtnStyle.GOLD,
                            small = true,
                            testTag = "upload_scene_audio_${sc.id}"
                        )
                        if (sceneFile != null) {
                            StudioButton(
                                text = "Hapus",
                                onClick = { onDeleteSceneAudio(sc.id) },
                                icon = Icons.Rounded.DeleteOutline,
                                style = StudioBtnStyle.DANGER,
                                small = true
                            )
                        }
                    }
                    if (sceneFile != null) {
                        InlineAudioPlayer(file = sceneFile)
                    }
                }
            }
        }

        StickyBottomBar {
            StudioButton(
                text = "Lanjut ke gambar",
                onClick = onNextImages,
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                style = StudioBtnStyle.PRIMARY,
                testTag = "next_images_button",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
