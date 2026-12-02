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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Tune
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
import com.example.ui.components.SectionHeader
import com.example.ui.components.StickyBottomBar
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioChoiceChips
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

    val durationOptions = listOf(30, 45, 60, 90).map { it.toString() to "$it dtk" }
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
                .widthIn(max = 800.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            StudioCard {
                SectionHeader(
                    title = "Ide Cerita Facebook Reels",
                    subtitle = "AI meriset hook 3 detik, retensi, & pemicu komen/share sebelum menulis naskah",
                    icon = Icons.Rounded.Lightbulb
                )
                Spacer(Modifier.height(14.dp))
                StudioTextField(
                    value = ideaText,
                    onValueChange = onIdeaChange,
                    placeholder = "Contoh: Seorang penjaga mercusuar tua yang setiap malam menyalakan lampu untuk kapal yang tak pernah datang…",
                    minLines = 4,
                    testTag = "idea_input"
                )
                Spacer(Modifier.height(12.dp))
                StudioButton(
                    text = "Minta rekomendasi cerita",
                    onClick = onRequestIdeas,
                    icon = Icons.Rounded.AutoAwesome,
                    style = StudioBtnStyle.GOLD,
                    small = true,
                    testTag = "recommend_ideas_button"
                )

                ideas.forEachIndexed { idx, item ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                TagChip(item.genre)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(text = item.logline, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Text(
                                    text = "🎣 ${item.hook}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            StudioButton(
                                text = "Pakai ide ini",
                                onClick = { onPickIdea(item) },
                                icon = Icons.Rounded.Check,
                                style = StudioBtnStyle.PRIMARY,
                                small = true,
                                testTag = "pick_idea_$idx"
                            )
                        }
                    }
                }
            }

            StudioCard {
                SectionHeader(
                    title = "Pengaturan Cerita",
                    subtitle = "Sesuaikan durasi, ritme visual, dan gaya gambar",
                    icon = Icons.Rounded.Tune
                )

                FieldLabel("Durasi target")
                StudioChoiceChips(
                    selectedKey = opts.target.toString(),
                    options = durationOptions,
                    onSelected = { onOptsChange(opts.copy(target = it.toIntOrNull() ?: 45)) },
                    testTagPrefix = "duration_chip"
                )

                FieldLabel("Bahasa narasi")
                StudioChoiceChips(
                    selectedKey = opts.lang,
                    options = langOptions,
                    onSelected = { onOptsChange(opts.copy(lang = it)) },
                    testTagPrefix = "language_chip"
                )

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
                text = "Buat rancangan lengkap",
                onClick = onGeneratePlan,
                icon = Icons.Rounded.Psychology,
                style = StudioBtnStyle.PRIMARY,
                testTag = "create_plan_button",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
