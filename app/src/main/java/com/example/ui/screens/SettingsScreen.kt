package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AppSettings
import com.example.model.ProviderConfig
import com.example.model.StudioConstants
import com.example.ui.components.FieldLabel
import com.example.ui.components.HintText
import com.example.ui.components.StickyBottomBar
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioDropdown
import com.example.ui.components.StudioTextField
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    hasCustomFont: Boolean,
    providerModels: Map<String, List<String>>,
    geminiImageModels: List<String>,
    onLoadProviderModels: (String, String, String?) -> Unit,
    onLoadGeminiImageModels: (String) -> Unit,
    onTestImage: (AppSettings) -> Unit,
    onUploadFont: (Uri) -> Unit,
    onSaveSettings: (AppSettings) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var draft by remember(settings) { mutableStateOf(settings) }
    val expandedProviders = remember { mutableStateMapOf<String, Boolean>() }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onUploadFont(it) }
    }

    val textProviderOptions = draft.providers.entries.map { it.key to it.value.label }
    val imgProviderOptions = listOf(
        "cloudflare" to "Cloudflare Workers AI",
        "gemini" to "Gemini Nano Banana (pakai API key Gemini)"
    )
    val qualityOptions = StudioConstants.QUALITY.entries.map { it.key to it.value.label }
    val layoutOptions = StudioConstants.LAYOUT_OPTIONS.entries.map { it.key to it.value }

    fun updateProvider(key: String, transform: (ProviderConfig) -> ProviderConfig) {
        val map = draft.providers.toMutableMap()
        val cur = map[key] ?: return
        map[key] = transform(cur)
        draft = draft.copy(providers = map)
    }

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
                Text("Pengaturan", style = MaterialTheme.typography.headlineMedium)
                FieldLabel("Penyedia AI teks (perancang cerita)")
                StudioDropdown(
                    selectedKey = draft.provider,
                    options = textProviderOptions,
                    onSelected = { draft = draft.copy(provider = it) },
                    testTag = "settings_text_provider"
                )

                Spacer(Modifier.height(10.dp))
                draft.providers.forEach { (key, cfg) ->
                    val isOpen = expandedProviders[key] == true
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandedProviders[key] = !isOpen },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = (if (isOpen) "▾ " else "▸ ") + cfg.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        AnimatedVisibility(visible = isOpen) {
                            Column(modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)) {
                                FieldLabel("API key")
                                StudioTextField(
                                    value = cfg.key,
                                    onValueChange = { v -> updateProvider(key) { it.copy(key = v) } },
                                    placeholder = "isi API key",
                                    isPassword = true
                                )
                                if (cfg.baseUrl != null) {
                                    FieldLabel("Base URL")
                                    StudioTextField(
                                        value = cfg.baseUrl,
                                        onValueChange = { v -> updateProvider(key) { it.copy(baseUrl = v) } }
                                    )
                                }
                                FieldLabel("Model")
                                StudioTextField(
                                    value = cfg.model,
                                    onValueChange = { v -> updateProvider(key) { it.copy(model = v) } }
                                )
                                val fetched = providerModels[key].orEmpty()
                                if (fetched.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    StudioDropdown(
                                        selectedKey = cfg.model,
                                        options = fetched.map { it to it },
                                        onSelected = { chosen -> updateProvider(key) { it.copy(model = chosen) } }
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                StudioButton(
                                    text = "🔄 Cek daftar model",
                                    onClick = { onLoadProviderModels(key, cfg.key.trim(), cfg.baseUrl?.trim()) },
                                    style = StudioBtnStyle.SECONDARY,
                                    small = true
                                )
                                HintText(
                                    if (fetched.isNotEmpty()) "${fetched.size} model ditemukan. Pilih dari daftar atau ketik manual."
                                    else "Ketuk 'Cek daftar model' untuk mengambil daftar model."
                                )
                            }
                        }
                    }
                }
            }

            StudioCard {
                Text("🎨 Generator gambar", style = MaterialTheme.typography.titleMedium)
                FieldLabel("Penyedia gambar")
                StudioDropdown(
                    selectedKey = draft.imageProvider,
                    options = imgProviderOptions,
                    onSelected = { draft = draft.copy(imageProvider = it) },
                    testTag = "settings_image_provider"
                )

                if (draft.imageProvider == "gemini") {
                    FieldLabel("Model Nano Banana")
                    StudioTextField(
                        value = draft.gimg.model,
                        onValueChange = { v -> draft = draft.copy(gimg = draft.gimg.copy(model = v)) }
                    )
                    if (geminiImageModels.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        StudioDropdown(
                            selectedKey = draft.gimg.model,
                            options = geminiImageModels.map { it to it },
                            onSelected = { chosen -> draft = draft.copy(gimg = draft.gimg.copy(model = chosen)) }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    StudioButton(
                        text = "🔄 Cek model gambar",
                        onClick = {
                            val gKey = draft.providers["gemini"]?.key?.trim() ?: ""
                            onLoadGeminiImageModels(gKey)
                        },
                        style = StudioBtnStyle.SECONDARY,
                        small = true
                    )
                    HintText(
                        if (geminiImageModels.isNotEmpty()) {
                            "Model gambar di akunmu: ${geminiImageModels.joinToString(", ")}."
                        } else {
                            "Memakai API key Gemini di atas. Tokoh & gaya dijaga konsisten lewat gambar acuan. Model gambar Gemini berbayar per gambar dan sebagian akun butuh billing aktif."
                        }
                    )
                } else {
                    Spacer(Modifier.height(12.dp))
                    Text("Cloudflare Workers AI", style = MaterialTheme.typography.titleMedium)
                    FieldLabel("Account ID")
                    StudioTextField(
                        value = draft.cf.accountId,
                        onValueChange = { v -> draft = draft.copy(cf = draft.cf.copy(accountId = v)) },
                        placeholder = "32 karakter dari dashboard Cloudflare"
                    )
                    FieldLabel("API Token (izin Workers AI)")
                    StudioTextField(
                        value = draft.cf.token,
                        onValueChange = { v -> draft = draft.copy(cf = draft.cf.copy(token = v)) },
                        isPassword = true
                    )
                    FieldLabel("Model gambar")
                    StudioTextField(
                        value = draft.cf.model,
                        onValueChange = { v -> draft = draft.copy(cf = draft.cf.copy(model = v)) }
                    )
                    Spacer(Modifier.height(6.dp))
                    StudioDropdown(
                        selectedKey = draft.cf.model,
                        options = StudioConstants.CF_MODELS.entries.map { it.key to it.key.substringAfterLast('/') },
                        onSelected = { chosen -> draft = draft.copy(cf = draft.cf.copy(model = chosen)) }
                    )
                    HintText(
                        StudioConstants.CF_MODELS.entries.joinToString(" · ") { (k, v) ->
                            "${k.substringAfterLast('/')}: $v"
                        }
                    )
                    FieldLabel("Langkah (steps)")
                    var stepsStr by remember(draft.cf.steps) { mutableStateOf(draft.cf.steps.toString()) }
                    StudioTextField(
                        value = stepsStr,
                        onValueChange = { raw ->
                            stepsStr = raw
                            raw.toIntOrNull()?.let { n ->
                                draft = draft.copy(cf = draft.cf.copy(steps = n.coerceIn(1, 8)))
                            }
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))
                StudioButton(
                    text = "🧪 Uji generator gambar",
                    onClick = { onTestImage(draft) },
                    style = StudioBtnStyle.SECONDARY,
                    small = true,
                    testTag = "test_image_generator_button"
                )
            }

            StudioCard {
                Text("🎬 Render", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        FieldLabel("Kualitas")
                        StudioDropdown(
                            selectedKey = draft.quality,
                            options = qualityOptions,
                            onSelected = { draft = draft.copy(quality = it) }
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        FieldLabel("Tata letak gambar")
                        StudioDropdown(
                            selectedKey = draft.layout,
                            options = layoutOptions,
                            onSelected = { draft = draft.copy(layout = it) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { draft = draft.copy(intro = !draft.intro) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = draft.intro,
                        onCheckedChange = { draft = draft.copy(intro = it) }
                    )
                    Text("Kartu judul pembuka animasi (±2 dtk)", style = MaterialTheme.typography.bodyMedium)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { draft = draft.copy(outro = !draft.outro) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = draft.outro,
                        onCheckedChange = { draft = draft.copy(outro = it) }
                    )
                    Text("Kartu penutup animasi (±2 dtk)", style = MaterialTheme.typography.bodyMedium)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        FieldLabel("Judul penutup")
                        StudioTextField(
                            value = draft.outroTitle,
                            onValueChange = { draft = draft.copy(outroTitle = it) }
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        FieldLabel("Teks bawah penutup")
                        StudioTextField(
                            value = draft.outroSub,
                            onValueChange = { draft = draft.copy(outroSub = it) }
                        )
                    }
                }

                FieldLabel("Watermark / nama channel")
                StudioTextField(
                    value = draft.brand,
                    onValueChange = { draft = draft.copy(brand = it) },
                    placeholder = "@channelku"
                )

                FieldLabel(String.format(Locale.US, "Volume musik latar: %.2f", draft.musicVolume))
                Slider(
                    value = draft.musicVolume,
                    onValueChange = { v ->
                        val stepped = (v * 100f).toInt() / 100f
                        draft = draft.copy(musicVolume = stepped.coerceIn(0.03f, 0.5f))
                    },
                    valueRange = 0.03f..0.5f
                )

                FieldLabel("Font kustom (.ttf / .otf, opsional)")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioButton(
                        text = if (hasCustomFont) "Ganti font" else "Unggah font",
                        onClick = { fontPicker.launch(arrayOf("*/*")) },
                        style = StudioBtnStyle.SECONDARY,
                        small = true
                    )
                }
                HintText(if (hasCustomFont) "✓ Font kustom aktif · Renderer MP4 native siap" else "✓ Renderer MP4 native siap")
            }
        }

        StickyBottomBar {
            StudioButton(
                text = "Simpan pengaturan",
                onClick = {
                    val trimmedProviders = draft.providers.mapValues { (_, v) ->
                        v.copy(
                            key = v.key.trim(),
                            model = v.model.trim(),
                            baseUrl = v.baseUrl?.trim()
                        )
                    }
                    onSaveSettings(
                        draft.copy(
                            providers = trimmedProviders,
                            cf = draft.cf.copy(
                                accountId = draft.cf.accountId.trim(),
                                token = draft.cf.token.trim(),
                                model = draft.cf.model.trim()
                            ),
                            gimg = draft.gimg.copy(model = draft.gimg.model.trim()),
                            brand = draft.brand.trim(),
                            outroTitle = draft.outroTitle.trim(),
                            outroSub = draft.outroSub.trim()
                        )
                    )
                },
                style = StudioBtnStyle.PRIMARY,
                testTag = "save_settings_button",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
