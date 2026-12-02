package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.model.AppSettings
import com.example.model.JobStatus
import com.example.model.ProjectData
import com.example.model.StudioConstants
import com.example.model.finalPrompt
import com.example.ui.components.ErrorBox
import com.example.ui.components.FieldLabel
import com.example.ui.components.GoldAccentCard
import com.example.ui.components.HintText
import com.example.ui.components.PreBox
import com.example.ui.components.SectionHeader
import com.example.ui.components.StickyBottomBar
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioProgressBar
import com.example.ui.components.TagChip
import com.example.ui.components.copyToClipboard
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImagesScreen(
    project: ProjectData,
    imgDir: File,
    settings: AppSettings,
    jobStatus: JobStatus,
    onUploadRef: (Uri) -> Unit,
    onDeleteRef: () -> Unit,
    onGenerateMissing: () -> Unit,
    onGenerateAllForce: () -> Unit,
    onGenerateOne: (Int) -> Unit,
    onUploadSceneImage: (Int, Uri) -> Unit,
    onCopied: () -> Unit,
    onNextRender: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val plan = project.plan ?: return
    val scenes = plan.scenes
    val context = LocalContext.current
    val readyCount = scenes.count { sc ->
        sc.image != null && File(imgDir, sc.image).exists()
    }

    var confirmRegenAll by remember { mutableStateOf(false) }
    var pendingSceneId by remember { mutableIntStateOf(-1) }
    var previewFile by remember { mutableStateOf<File?>(null) }

    val refPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { onUploadRef(it) }
    }
    val sceneImgPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && pendingSceneId > 0) {
            onUploadSceneImage(pendingSceneId, uri)
        }
    }

    previewFile?.let { file ->
        Dialog(onDismissRequest = { previewFile = null }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Black
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    AsyncImage(
                        model = file,
                        contentDescription = "Pratinjau gambar",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(9f / 16f)
                    )
                    IconButton(
                        onClick = { previewFile = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }

    if (confirmRegenAll) {
        AlertDialog(
            onDismissRequest = { confirmRegenAll = false },
            title = { Text("Buat ulang semua?") },
            text = { Text("Semua gambar akan dibuat ulang. Lanjutkan?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRegenAll = false
                        onGenerateAllForce()
                    }
                ) {
                    Text("Lanjutkan")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRegenAll = false }) {
                    Text("Batal")
                }
            }
        )
    }

    val provLabel = when (settings.imageProvider) {
        "gemini" -> "Gemini Nano Banana"
        "openrouter" -> "OpenRouter"
        else -> "Cloudflare Workers AI"
    }
    val styleLabel = StudioConstants.IMG_STYLES[plan.style.key]?.label ?: "kustom"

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
                    title = "Ilustrasi Adegan",
                    subtitle = "$provLabel · $styleLabel",
                    icon = Icons.Rounded.Brush,
                    trailing = {
                        TagChip("$readyCount/${scenes.size} Siap")
                    }
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Dibuat dengan tokoh tetap yang sama di semua adegan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FieldLabel("Gambar acuan tokoh / gaya (opsional)")
                val refFile = project.refImage?.let { File(imgDir, it) }?.takeIf { it.exists() }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    if (refFile != null) {
                        AsyncImage(
                            model = refFile,
                            contentDescription = "Gambar acuan",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .height(64.dp)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { previewFile = refFile }
                        )
                    }
                    StudioButton(
                        text = if (refFile != null) "Ganti acuan" else "Unggah acuan",
                        onClick = {
                            refPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        icon = Icons.Rounded.UploadFile,
                        style = StudioBtnStyle.SECONDARY,
                        small = true,
                        testTag = "upload_ref_button"
                    )
                    if (refFile != null) {
                        StudioButton(
                            text = "Hapus",
                            onClick = onDeleteRef,
                            icon = Icons.Rounded.DeleteOutline,
                            style = StudioBtnStyle.DANGER,
                            small = true
                        )
                    }
                }
                HintText("Dipakai oleh Nano Banana / OpenRouter (model multimodal) agar semua adegan meniru acuan ini. Tanpa acuan, gambar pertama yang jadi dipakai sebagai acuan adegan lainnya.")

                Spacer(Modifier.height(14.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioButton(
                        text = "Buat gambar yang kosong",
                        onClick = onGenerateMissing,
                        icon = Icons.Rounded.AutoAwesome,
                        style = StudioBtnStyle.GOLD,
                        enabled = jobStatus.state != "running",
                        testTag = "generate_missing_images_button"
                    )
                    StudioButton(
                        text = "Buat ulang semua",
                        onClick = { confirmRegenAll = true },
                        icon = Icons.Rounded.Refresh,
                        style = StudioBtnStyle.SECONDARY,
                        enabled = jobStatus.state != "running",
                        testTag = "regenerate_all_images_button"
                    )
                    StudioButton(
                        text = "Salin semua prompt",
                        onClick = {
                            val allPrompts = scenes.joinToString("\n\n") { sc ->
                                "Adegan ${sc.id} (${sc.title}):\n${finalPrompt(plan, sc)}"
                            }
                            copyToClipboard(context, allPrompts, onCopied)
                        },
                        icon = Icons.Rounded.ContentCopy,
                        style = StudioBtnStyle.SECONDARY,
                        small = true,
                        testTag = "copy_all_prompts_button"
                    )
                }

                Spacer(Modifier.height(12.dp))
                StudioProgressBar(progress = jobStatus.progress)
                if (jobStatus.message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = jobStatus.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                jobStatus.errors.forEach { (sid, msg) ->
                    ErrorBox("Adegan $sid: $msg")
                }
            }

            scenes.forEach { sc ->
                val imgFile = sc.image?.let { File(imgDir, it) }?.takeIf { it.exists() }
                var promptExpanded by remember(sc.id) { mutableStateOf(false) }

                GoldAccentCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(106.dp)
                                .aspectRatio(4f / 5f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .then(
                                    if (imgFile != null) Modifier.clickable { previewFile = imgFile }
                                    else Modifier
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (imgFile != null) {
                                AsyncImage(
                                    model = imgFile,
                                    contentDescription = "Gambar adegan ${sc.id}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Rounded.Image,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Belum ada",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${sc.id}. ${sc.title}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            val cleanHeadline = sc.headline.replace("*", "")
                            if (cleanHeadline.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = cleanHeadline,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StudioButton(
                                    text = if (imgFile != null) "Buat ulang" else "Buat",
                                    onClick = { onGenerateOne(sc.id) },
                                    icon = Icons.Rounded.AutoAwesome,
                                    style = StudioBtnStyle.GOLD,
                                    small = true,
                                    enabled = jobStatus.state != "running",
                                    testTag = "gen_scene_img_${sc.id}"
                                )
                                StudioButton(
                                    text = "Unggah",
                                    onClick = {
                                        pendingSceneId = sc.id
                                        sceneImgPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    icon = Icons.Rounded.UploadFile,
                                    style = StudioBtnStyle.SECONDARY,
                                    small = true,
                                    testTag = "upload_scene_img_${sc.id}"
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                            .clickable { promptExpanded = !promptExpanded }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Prompt gambar",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                imageVector = if (promptExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AnimatedVisibility(visible = promptExpanded) {
                            val scenePrompt = finalPrompt(plan, sc)
                            Column {
                                PreBox(scenePrompt)
                                Spacer(Modifier.height(6.dp))
                                StudioButton(
                                    text = "Salin prompt gambar",
                                    onClick = { copyToClipboard(context, scenePrompt, onCopied) },
                                    icon = Icons.Rounded.ContentCopy,
                                    style = StudioBtnStyle.SECONDARY,
                                    small = true,
                                    testTag = "copy_scene_prompt_${sc.id}"
                                )
                            }
                        }
                    }
                }
            }
        }

        StickyBottomBar {
            StudioButton(
                text = "Lanjut ke render",
                onClick = onNextRender,
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                style = StudioBtnStyle.PRIMARY,
                testTag = "next_render_button",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
