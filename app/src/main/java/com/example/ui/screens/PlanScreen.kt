package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ScenePlan
import com.example.model.StoryCharacter
import com.example.model.StoryPlan
import com.example.model.StudioConstants
import com.example.model.finalPrompt
import com.example.model.wordsOf
import com.example.ui.components.CollapsibleSection
import com.example.ui.components.FieldLabel
import com.example.ui.components.GoldAccentCard
import com.example.ui.components.HintText
import com.example.ui.components.PreBox
import com.example.ui.components.SectionHeader
import com.example.ui.components.StickyBottomBar
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioDropdown
import com.example.ui.components.StudioTextField
import com.example.ui.components.TagChip
import com.example.ui.components.copyToClipboard
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanScreen(
    plan: StoryPlan,
    onPlanDraftChanged: (StoryPlan) -> Unit,
    onSavePlan: (StoryPlan) -> Unit,
    onNextVoice: (StoryPlan) -> Unit,
    onReviseWithAi: (StoryPlan, String) -> Unit,
    onCopied: () -> Unit,
    onToastError: (String) -> Unit,
    onBack: (StoryPlan) -> Unit
) {
    val context = LocalContext.current
    var charsText by remember(plan) {
        mutableStateOf(plan.characters.joinToString("\n") { "${it.name} | ${it.look}" })
    }
    var revisionText by remember { mutableStateOf("") }
    val expandedFxMap = remember { mutableStateMapOf<Int, Boolean>() }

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
                .widthIn(max = 800.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            // Compact summary header card
            StudioCard {
                Text(
                    text = plan.title.ifBlank { "Rancangan Cerita" },
                    style = MaterialTheme.typography.headlineMedium
                )
                if (plan.logline.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = plan.logline,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TagChip("${plan.scenes.size} adegan")
                    TagChip(String.format(Locale.US, "±%.0f detik", totalDur))
                    TagChip("$totalWords kata narasi")
                    StudioConstants.THEMES[plan.theme]?.let { TagChip("Tema: ${it.label}") }
                    StudioConstants.IMG_STYLES[plan.style.key]?.let { TagChip(it.label) }
                }
            }

            if (plan.reelsStrategy.hasContent) {
                val strategy = plan.reelsStrategy
                CollapsibleSection(
                    title = "Strategi Facebook Reels",
                    subtitle = "Hasil riset hook 3 detik, retensi, pemicu komen/share & caption",
                    icon = Icons.Rounded.Insights,
                    initiallyExpanded = true
                ) {
                    if (strategy.angle.isNotBlank()) {
                        FieldLabel("🎯 Sudut pandang & audiens", modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                        PreBox(strategy.angle)
                    }
                    if (strategy.hookConcept.isNotBlank()) {
                        FieldLabel("⚡ Hook 3 detik pertama", modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                        PreBox(strategy.hookConcept)
                    }
                    if (strategy.retentionPlan.isNotBlank()) {
                        FieldLabel("📈 Pola retensi penonton", modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                        PreBox(strategy.retentionPlan)
                    }
                    if (strategy.engagementTrigger.isNotBlank()) {
                        FieldLabel("💬 Pemicu komen & share", modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                        PreBox(strategy.engagementTrigger)
                    }
                    FieldLabel("📝 Caption & tagar Reels siap salin", modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                    StudioTextField(
                        value = strategy.caption,
                        onValueChange = { nextCap ->
                            onPlanDraftChanged(plan.copy(reelsStrategy = strategy.copy(caption = nextCap)))
                        },
                        placeholder = "Caption Facebook Reels dan tagar…",
                        minLines = 3,
                        testTag = "reels_caption_input"
                    )
                    Spacer(Modifier.height(10.dp))
                    StudioButton(
                        text = "Salin caption Reels",
                        onClick = { copyToClipboard(context, strategy.caption, onCopied) },
                        icon = Icons.Rounded.ContentCopy,
                        style = StudioBtnStyle.GOLD,
                        small = true,
                        enabled = strategy.caption.isNotBlank(),
                        testTag = "copy_reels_caption_button"
                    )
                }
            }

            CollapsibleSection(
                title = "Detail Rancangan & Gaya",
                subtitle = "Judul, tema motion graphic, gaya gambar, narator",
                icon = Icons.Rounded.EditNote,
                initiallyExpanded = false
            ) {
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
            }

            CollapsibleSection(
                title = "Tokoh Tetap",
                subtitle = "${plan.characters.size} tokoh agar wajah & pakaian konsisten",
                icon = Icons.Rounded.Groups,
                initiallyExpanded = false
            ) {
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
                val fxExpanded = expandedFxMap[idx] == true

                GoldAccentCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Text(
                                text = sc.title.ifBlank { "Adegan ${idx + 1}" },
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            TagChip(sc.mood)
                        }
                        IconButton(
                            onClick = {
                                if (plan.scenes.size <= 1) {
                                    onToastError("Minimal 1 adegan")
                                } else {
                                    val list = plan.scenes.toMutableList().apply { removeAt(idx) }
                                    onPlanDraftChanged(plan.copy(scenes = list))
                                }
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Hapus adegan",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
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
                        minLines = 2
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
                    Spacer(Modifier.height(6.dp))
                    StudioButton(
                        text = "Salin prompt gambar",
                        onClick = {
                            copyToClipboard(
                                context,
                                finalPrompt(currentPlanWithChars(), sc),
                                onCopied
                            )
                        },
                        icon = Icons.Rounded.ContentCopy,
                        style = StudioBtnStyle.SECONDARY,
                        small = true,
                        testTag = "copy_plan_scene_prompt_${sc.id}"
                    )

                    Spacer(Modifier.height(10.dp))
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { expandedFxMap[idx] = !fxExpanded },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MovieFilter,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Efek, Kamera, Transisi & Durasi (${sc.duration}s)",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                                Icon(
                                    imageVector = if (fxExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (fxExpanded) "Tutup" else "Buka",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            AnimatedVisibility(visible = fxExpanded) {
                                Column {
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
                        }
                    }
                }
            }

            StudioButton(
                text = "Tambah adegan",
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
                icon = Icons.Rounded.Add,
                style = StudioBtnStyle.SECONDARY,
                testTag = "add_scene_button",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
            )

            StudioCard {
                SectionHeader(
                    title = "Revisi dengan AI",
                    subtitle = "Minta AI mengubah alur, hook, atau adegan",
                    icon = Icons.Rounded.AutoFixHigh
                )
                Spacer(Modifier.height(10.dp))
                StudioTextField(
                    value = revisionText,
                    onValueChange = { revisionText = it },
                    placeholder = "Contoh: buat hook lebih mengejutkan, akhiri dengan twist, tambah satu adegan kejar-kejaran…",
                    minLines = 3,
                    testTag = "revision_input"
                )
                Spacer(Modifier.height(10.dp))
                StudioButton(
                    text = "Revisi dengan AI",
                    onClick = { onReviseWithAi(currentPlanWithChars(), revisionText) },
                    icon = Icons.Rounded.AutoFixHigh,
                    style = StudioBtnStyle.GOLD,
                    small = true,
                    testTag = "revise_ai_button"
                )
            }
        }

        StickyBottomBar {
            StudioButton(
                text = "Simpan",
                onClick = { onSavePlan(currentPlanWithChars()) },
                icon = Icons.Rounded.Save,
                style = StudioBtnStyle.SECONDARY,
                testTag = "save_plan_button"
            )
            StudioButton(
                text = "Lanjut ke narasi",
                onClick = { onNextVoice(currentPlanWithChars()) },
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                style = StudioBtnStyle.PRIMARY,
                testTag = "next_voice_button",
                modifier = Modifier.weight(1f)
            )
        }
    }
}
