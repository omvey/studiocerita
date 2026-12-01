package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.model.AppSettings
import com.example.model.ProjectOptions
import com.example.model.StoryIdea
import com.example.model.StudioConstants
import com.example.ui.components.FieldLabel
import com.example.ui.components.HintText
import com.example.ui.components.StickyBottomBar
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioDropdown
import com.example.ui.components.StudioTextField
import com.example.ui.components.TagChip

@Composable
fun IdeScreen(
    ideaText: String,
    opts: ProjectOptions,
    ideas: List<StoryIdea>,
    settings: AppSettings,
    onIdeaChange: (String) -> Unit,
    onOptsChange: (ProjectOptions) -> Unit,
    onRequestIdeas: () -> Unit,
    onPickIdea: (StoryIdea) -> Unit,
    onGeneratePlan: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val durationOptions = listOf(30, 45, 60, 90).map { it.toString() to "$it detik" }
    val langOptions = listOf("Indonesia" to "Indonesia", "English" to "English")
    val densityOptions = StudioConstants.DENSITY_OPTIONS.entries.map { it.key to it.value }
    val styleOptions = listOf("auto" to "Biar AI memilih yang cocok") +
        StudioConstants.IMG_STYLES.entries.map { it.key to it.value.label }
    val providerOptions = settings.providers.entries.map { it.key to it.value.label }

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
                Text("Ide cerita", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(10.dp))
                StudioTextField(
                    value = ideaText,
                    onValueChange = onIdeaChange,
                    placeholder = "Contoh: Seorang penjaga mercusuar tua yang setiap malam menyalakan lampu untuk kapal yang tak pernah datang…",
                    minLines = 4,
                    testTag = "idea_input"
                )
                Spacer(Modifier.height(10.dp))
                StudioButton(
                    text = "✨ Minta rekomendasi cerita",
                    onClick = onRequestIdeas,
                    style = StudioBtnStyle.GOLD,
                    small = true,
                    testTag = "recommend_ideas_button"
                )

                ideas.forEachIndexed { idx, item ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                TagChip(item.genre)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(text = item.logline, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "🎣 ${item.hook}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            StudioButton(
                                text = "Pakai ide ini",
                                onClick = { onPickIdea(item) },
                                style = StudioBtnStyle.PRIMARY,
                                small = true,
                                testTag = "pick_idea_$idx"
                            )
                        }
                    }
                }
            }

            StudioCard {
                Text("Pengaturan cerita", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        FieldLabel("Durasi target")
                        StudioDropdown(
                            selectedKey = opts.target.toString(),
                            options = durationOptions,
                            onSelected = { onOptsChange(opts.copy(target = it.toIntOrNull() ?: 45)) },
                            testTag = "duration_dropdown"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        FieldLabel("Bahasa narasi")
                        StudioDropdown(
                            selectedKey = opts.lang,
                            options = langOptions,
                            onSelected = { onOptsChange(opts.copy(lang = it)) },
                            testTag = "language_dropdown"
                        )
                    }
                }

                FieldLabel("Kepadatan gambar")
                StudioDropdown(
                    selectedKey = opts.density,
                    options = densityOptions,
                    onSelected = { onOptsChange(opts.copy(density = it)) },
                    testTag = "density_dropdown"
                )
                HintText("Makin padat, makin banyak gambar (butuh lebih banyak kuota Cloudflare).")

                FieldLabel("Gaya visual (dipakai di semua gambar)")
                StudioDropdown(
                    selectedKey = opts.style,
                    options = styleOptions,
                    onSelected = { onOptsChange(opts.copy(style = it)) },
                    testTag = "style_dropdown"
                )

                FieldLabel("Nuansa / genre (opsional)")
                StudioTextField(
                    value = opts.tone,
                    onValueChange = { onOptsChange(opts.copy(tone = it)) },
                    placeholder = "misal: haru, misteri, lucu, inspiratif",
                    testTag = "tone_input"
                )

                FieldLabel("Penyedia AI (teks)")
                StudioDropdown(
                    selectedKey = opts.provider.ifBlank { settings.provider },
                    options = providerOptions,
                    onSelected = { onOptsChange(opts.copy(provider = it)) },
                    testTag = "text_provider_dropdown"
                )
            }
        }

        StickyBottomBar {
            StudioButton(
                text = "🧠 Buat rancangan lengkap",
                onClick = onGeneratePlan,
                style = StudioBtnStyle.PRIMARY,
                testTag = "create_plan_button",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
