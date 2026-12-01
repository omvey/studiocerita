package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.model.ScenePlan
import com.example.model.StoryCharacter
import com.example.model.StoryPlan
import com.example.model.StudioConstants
import com.example.model.wordsOf
import com.example.ui.components.FieldLabel
import com.example.ui.components.GoldAccentCard
import com.example.ui.components.HintText
import com.example.ui.components.StickyBottomBar
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioDropdown
import com.example.ui.components.StudioTextField
import com.example.ui.components.TagChip
import java.util.Locale

@Composable
fun PlanScreen(
    plan: StoryPlan,
    onPlanDraftChanged: (StoryPlan) -> Unit,
    onSavePlan: (StoryPlan) -> Unit,
    onNextVoice: (StoryPlan) -> Unit,
    onReviseWithAi: (StoryPlan, String) -> Unit,
    onToastError: (String) -> Unit,
    onBack: (StoryPlan) -> Unit
) {
    var charsText by remember(plan) {
        mutableStateOf(plan.characters.joinToString("\n") { "${it.name} | ${it.look}" })
    }
    var revisionText by remember { mutableStateOf("") }

    fun parseChars(raw: String): List<StoryCharacter> {
        return raw.lines()
            .mapNotNull { line ->
                val idx = line.indexOf('|')
                if (idx <= 0) return@mapNotNull null
                val n = line.substring(0, idx).trim()
                val l = line.substring(idx + 1).trim()
                if (n.isEmpty()) null else StoryCharacter(n, l)
            }
    }

    fun currentPlanWithChars(): StoryPlan = plan.copy(characters = parseChars(charsText))

    BackHandler { onBack(currentPlanWithChars()) }

    val themeOptions = StudioConstants.THEMES.entries.map { it.key to it.value.label }
    val styleOptions = StudioConstants.IMG_STYLES.entries.map { it.key to it.value.label }
    val fxOptions = listOf("" to "— tidak ada —") + StudioConstants.FX_LIST.map { it to it }
    val gradeOptions = StudioConstants.GRADES.map { it to it }
    val cameraOptions = StudioConstants.CAMERAS.map { it to it }
    val transitionOptions = StudioConstants.TRANSITIONS.map { it to it }

    val totalDur = plan.scenes.sumOf { it.duration }
    val totalWords = plan.scenes.sumOf { wordsOf(it.narration) }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 16.dp)
        ) {
            StudioCard {
                Text("Rancangan", style = MaterialTheme.typography.headlineMedium)
                FieldLabel("Judul")
                StudioTextField(
                    value = plan.title,
                    onValueChange = { onPlanDraftChanged(plan.copy(title = it)) },
                    testTag = "plan_title_input"
                )
                FieldLabel("Logline")
                StudioTextField(
                    value = plan.logline,
                    onValueChange = { onPlanDraftChanged(plan.copy(logline = it)) },
                    minLines = 2
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        FieldLabel("Tema motion graphic")
                        StudioDropdown(
                            selectedKey = plan.theme,
                            options = themeOptions,
                            onSelected = { onPlanDraftChanged(plan.copy(theme = it)) }
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        FieldLabel("Gaya gambar")
                        StudioDropdown(
                            selectedKey = plan.style.key,
                            options = styleOptions,
                            onSelected = { key ->
                                val newPrompt = StudioConstants.IMG_STYLES[key]?.prompt ?: plan.style.prompt
                                onPlanDraftChanged(plan.copy(style = plan.style.copy(key = key, prompt = newPrompt)))
                            }
                        )
                    }
                }
                FieldLabel("Prompt gaya (dipakai di setiap gambar)")
                StudioTextField(
                    value = plan.style.prompt,
                    onValueChange = { onPlanDraftChanged(plan.copy(style = plan.style.copy(prompt = it))) },
                    minLines = 3
                )
                FieldLabel("Palet warna (Inggris)")
                StudioTextField(
                    value = plan.style.extra,
                    onValueChange = { onPlanDraftChanged(plan.copy(style = plan.style.copy(extra = it))) }
                )
                FieldLabel("Arahan suara narator")
                StudioTextField(
                    value = plan.narrator,
                    onValueChange = { onPlanDraftChanged(plan.copy(narrator = it)) },
                    minLines = 2
                )
                HintText(
                    String.format(
                        Locale.US,
                        "%d adegan · ±%.0f detik · %d kata narasi",
                        plan.scenes.size, totalDur, totalWords
                    )
                )
            }

            StudioCard {
                Text(
                    text = "Tokoh tetap (agar wajah & pakaian konsisten)",
                    style = MaterialTheme.typography.titleMedium
                )
                HintText("Format per baris: Nama | deskripsi bahasa Inggris")
                Spacer(Modifier.height(6.dp))
                StudioTextField(
                    value = charsText,
                    onValueChange = {
                        charsText = it
                        onPlanDraftChanged(plan.copy(characters = parseChars(it)))
                    },
                    minLines = 4
                )
            }

            plan.scenes.forEachIndexed { idx, sc ->
                fun updateScene(transform: (ScenePlan) -> ScenePlan) {
                    val list = plan.scenes.toMutableList()
                    list[idx] = transform(sc)
                    onPlanDraftChanged(plan.copy(scenes = list))
                }

                var durStr by remember(idx, sc.duration) { mutableStateOf(sc.duration.toString()) }
                var charsField by remember(idx, sc.characters) { mutableStateOf(sc.characters.joinToString(", ")) }

                GoldAccentCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Adegan ${idx + 1}", style = MaterialTheme.typography.titleMedium)
                            TagChip(sc.mood)
                        }
                        StudioButton(
                            text = "Hapus",
                            onClick = {
                                if (plan.scenes.size <= 1) {
                                    onToastError("Minimal 1 adegan")
                                } else {
                                    val list = plan.scenes.toMutableList().apply { removeAt(idx) }
                                    onPlanDraftChanged(plan.copy(scenes = list))
                                }
                            },
                            style = StudioBtnStyle.DANGER,
                            small = true,
                            testTag = "delete_scene_$idx"
                        )
                    }

                    FieldLabel("Judul adegan")
                    StudioTextField(
                        value = sc.title,
                        onValueChange = { updateScene { s -> s.copy(title = it) } }
                    )

                    FieldLabel("Narasi")
                    StudioTextField(
                        value = sc.narration,
                        onValueChange = { updateScene { s -> s.copy(narration = it) } },
                        minLines = 3
                    )

                    FieldLabel("Teks layar (*kata* = disorot)")
                    StudioTextField(
                        value = sc.headline,
                        onValueChange = { updateScene { s -> s.copy(headline = it) } }
                    )

                    FieldLabel("Prompt gambar (Inggris)")
                    StudioTextField(
                        value = sc.imagePrompt,
                        onValueChange = { updateScene { s -> s.copy(imagePrompt = it) } },
                        minLines = 3
                    )

                    FieldLabel("Tokoh di adegan (pisah koma)")
                    StudioTextField(
                        value = charsField,
                        onValueChange = { raw ->
                            charsField = raw
                            val list = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                            updateScene { s -> s.copy(characters = list) }
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            FieldLabel("Efek animasi 1")
                            StudioDropdown(
                                selectedKey = sc.fx.getOrElse(0) { "" },
                                options = fxOptions,
                                onSelected = { f1 ->
                                    val f2 = sc.fx.getOrElse(1) { "" }
                                    updateScene { s -> s.copy(fx = listOf(f1, f2).filter { it.isNotEmpty() }) }
                                }
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            FieldLabel("Efek animasi 2")
                            StudioDropdown(
                                selectedKey = sc.fx.getOrElse(1) { "" },
                                options = fxOptions,
                                onSelected = { f2 ->
                                    val f1 = sc.fx.getOrElse(0) { "" }
                                    updateScene { s -> s.copy(fx = listOf(f1, f2).filter { it.isNotEmpty() }) }
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            FieldLabel("Warna suasana")
                            StudioDropdown(
                                selectedKey = sc.grade,
                                options = gradeOptions,
                                onSelected = { updateScene { s -> s.copy(grade = it) } }
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            FieldLabel("Lencana teks (maks 3 kata)")
                            StudioTextField(
                                value = sc.callout,
                                onValueChange = { updateScene { s -> s.copy(callout = it) } },
                                placeholder = "misal: 3 hari"
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            FieldLabel("Kamera")
                            StudioDropdown(
                                selectedKey = sc.camera,
                                options = cameraOptions,
                                onSelected = { updateScene { s -> s.copy(camera = it) } }
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            FieldLabel("Transisi → berikutnya")
                            StudioDropdown(
                                selectedKey = sc.transition,
                                options = transitionOptions,
                                onSelected = { updateScene { s -> s.copy(transition = it) } }
                            )
                        }
                    }

                    FieldLabel("Durasi (dtk)")
                    StudioTextField(
                        value = durStr,
                        onValueChange = { raw ->
                            durStr = raw
                            raw.toDoubleOrNull()?.let { d ->
                                updateScene { s -> s.copy(duration = d) }
                            }
                        }
                    )
                }
            }

            StudioButton(
                text = "+ Tambah adegan",
                onClick = {
                    val newId = plan.scenes.size + 1
                    val newList = plan.scenes + ScenePlan(
                        id = newId,
                        title = "Adegan baru",
                        narration = "Tulis narasi di sini.",
                        headline = "",
                        imagePrompt = "Describe the scene here",
                        duration = 4.0
                    )
                    onPlanDraftChanged(plan.copy(scenes = newList))
                },
                style = StudioBtnStyle.SECONDARY,
                testTag = "add_scene_button",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
            )

            StudioCard {
                Text("Revisi dengan AI", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                StudioTextField(
                    value = revisionText,
                    onValueChange = { revisionText = it },
                    placeholder = "Contoh: buat hook lebih mengejutkan, akhiri dengan twist, tambah satu adegan kejar-kejaran…",
                    minLines = 3,
                    testTag = "revision_input"
                )
                Spacer(Modifier.height(10.dp))
                StudioButton(
                    text = "🔁 Revisi",
                    onClick = { onReviseWithAi(currentPlanWithChars(), revisionText) },
                    style = StudioBtnStyle.GOLD,
                    small = true,
                    testTag = "revise_ai_button"
                )
            }
        }

        StickyBottomBar {
            StudioButton(
                text = "💾 Simpan",
                onClick = { onSavePlan(currentPlanWithChars()) },
                style = StudioBtnStyle.SECONDARY,
                testTag = "save_plan_button"
            )
            StudioButton(
                text = "Lanjut ke narasi →",
                onClick = { onNextVoice(currentPlanWithChars()) },
                style = StudioBtnStyle.PRIMARY,
                testTag = "next_voice_button",
                modifier = Modifier.weight(1f)
            )
        }
    }
}
