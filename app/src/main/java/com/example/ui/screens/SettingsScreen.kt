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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AppSettings
import com.example.model.ProviderConfig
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
import com.example.ui.theme.OkBg
import com.example.ui.theme.OkGreen
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    hasCustomFont: Boolean,
    providerModels: Map<String, List<String>>,
    geminiImageModels: List<String>,
    openRouterImageModels: List<String>,
    onLoadProviderModels: (String, String, String?) -> Unit,
    onLoadGeminiImageModels: (String) -> Unit,
    onLoadOpenRouterImageModels: (String) -> Unit,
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
        "gemini" to "Gemini Nano Banana",
        "openrouter" to "OpenRouter"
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
                SectionHeader(
                    title = "Penyedia AI Teks",
                    icon = Icons.Rounded.SmartToy,
                    subtitle = "Dipakai untuk merancang cerita & mencari ide"
                )
                FieldLabel("Penyedia aktif")
                StudioChoiceChips(
                    selectedKey = draft.provider,
                    options = textProviderOptions,
                    onSelected = { draft = draft.copy(provider = it) },
                    testTagPrefix = "settings_text_provider",
                    modifier = Modifier.testTag("settings_text_provider")
                )

                Spacer(Modifier.height(10.dp))
                draft.providers.forEach { (key, cfg) ->
                    val isOpen = expandedProviders[key] == true
                    val hasKey = cfg.key.isNotBlank()
                    val isActive = draft.provider == key
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                BorderStroke(
                                    width = if (isActive) 1.5.dp else 1.dp,
                                    color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.outline
                                ),
                                RoundedCornerShape(16.dp)
                            )
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { expandedProviders[key] = !isOpen },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (hasKey) OkGreen else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
                                )
                                Text(
                                    text = cfg.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (hasKey) {
                                    TagChip(text = "Terisi", textColor = OkGreen, bgColor = OkBg)
                                }
                            }
                            Icon(
                                imageVector = if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (isOpen) "Tutup" else "Buka",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AnimatedVisibility(visible = isOpen) {
                            Column(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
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
                                Spacer(Modifier.height(10.dp))
                                StudioButton(
                                    text = "Cek daftar model",
                                    icon = Icons.Rounded.Refresh,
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
                SectionHeader(
                    title = "Generator Gambar",
                    icon = Icons.Rounded.Palette,
                    subtitle = "Pilih mesin ilustrasi AI untuk tiap adegan"
                )
                FieldLabel("Penyedia gambar")
                StudioChoiceChips(
                    selectedKey = draft.imageProvider,
                    options = imgProviderOptions,
                    onSelected = { draft = draft.copy(imageProvider = it) },
                    testTagPrefix = "settings_image_provider",
                    modifier = Modifier.testTag("settings_image_provider")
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
                    Spacer(Modifier.height(10.dp))
                    StudioButton(
                        text = "Cek model gambar",
                        icon = Icons.Rounded.Refresh,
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
                } else if (draft.imageProvider == "openrouter") {
                    FieldLabel("Model gambar OpenRouter")
                    StudioTextField(
                        value = draft.orimg.model,
                        onValueChange = { v -> draft = draft.copy(orimg = draft.orimg.copy(model = v)) },
                        placeholder = "google/gemini-2.5-flash-image-preview"
                    )
                    val combinedOrModels = (StudioConstants.OR_IMAGE_MODELS.keys + openRouterImageModels).distinct()
                    if (combinedOrModels.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        StudioDropdown(
                            selectedKey = draft.orimg.model,
                            options = combinedOrModels.map { id ->
                                id to (StudioConstants.OR_IMAGE_MODELS[id] ?: id)
                            },
                            onSelected = { chosen ->
                                draft = draft.copy(orimg = draft.orimg.copy(model = chosen))
                            }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    StudioButton(
                        text = "Cek model gambar",
                        icon = Icons.Rounded.Refresh,
                        onClick = {
                            val orKey = draft.providers["openrouter"]?.key?.trim() ?: ""
                            onLoadOpenRouterImageModels(orKey)
                        },
                        style = StudioBtnStyle.SECONDARY,
                        small = true,
                        testTag = "load_openrouter_image_models_button"
                    )
                    HintText(
                        if (openRouterImageModels.isNotEmpty()) {
                            "${openRouterImageModels.size} model gambar OpenRouter ditemukan. Memakai API key OpenRouter di bagian Penyedia AI Teks di atas."
                        } else {
                            "Memakai API key OpenRouter di bagian Penyedia AI Teks di atas. Mendukung model multimodal (Gemini, GPT-Image) maupun generator gambar khusus (FLUX, Seedream); membutuhkan saldo kredit OpenRouter."
                        }
                    )
                } else {
                    HorizontalDivider(
                        modifier = Modifier.padding(top = 14.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                    )
                    FieldLabel("Account ID (Cloudflare)")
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

                Spacer(Modifier.height(12.dp))
                StudioButton(
                    text = "Uji generator gambar",
                    icon = Icons.Rounded.Science,
                    onClick = { onTestImage(draft) },
                    style = StudioBtnStyle.SECONDARY,
                    small = true,
                    testTag = "test_image_generator_button"
                )
            }

            StudioCard {
                SectionHeader(
                    title = "Pengaturan Render",
                    icon = Icons.Rounded.MovieFilter,
                    subtitle = "Resolusi, tata letak frame, kartu judul, & audio"
                )
                FieldLabel("Kualitas")
                StudioChoiceChips(
                    selectedKey = draft.quality,
                    options = qualityOptions,
                    onSelected = { draft = draft.copy(quality = it) }
                )

                FieldLabel("Tata letak gambar")
                StudioChoiceChips(
                    selectedKey = draft.layout,
                    options = layoutOptions,
                    onSelected = { draft = draft.copy(layout = it) }
                )

                Spacer(Modifier.height(14.dp))
                SettingToggleRow(
                    title = "Kartu judul pembuka animasi",
                    subtitle = "Durasi ±2 detik di awal video",
                    checked = draft.intro,
                    onCheckedChange = { draft = draft.copy(intro = it) }
                )
                Spacer(Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Kartu penutup animasi",
                    subtitle = "Durasi ±2 detik di akhir video",
                    checked = draft.outro,
                    onCheckedChange = { draft = draft.copy(outro = it) }
                )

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

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FieldLabel("Volume musik latar", modifier = Modifier.padding(top = 0.dp, bottom = 0.dp))
                    TagChip(text = "${(draft.musicVolume * 100).roundToInt()}%")
                }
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
                        icon = Icons.Rounded.FontDownload,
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
                icon = Icons.Rounded.Save,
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
                            orimg = draft.orimg.copy(model = draft.orimg.model.trim()),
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

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}
