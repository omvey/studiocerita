package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.example.model.JobStatus
import com.example.model.ProjectData
import com.example.ui.components.ErrorBox
import com.example.ui.components.FieldLabel
import com.example.ui.components.InlineAudioPlayer
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioProgressBar
import com.example.ui.components.TagChip
import com.example.ui.theme.IndigoInk
import com.example.ui.theme.OkBg
import com.example.ui.theme.OkGreen
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RenderScreen(
    project: ProjectData,
    imgDir: File,
    mediaDir: File,
    videoFile: File,
    renderJob: JobStatus,
    onUploadBgm: (Uri) -> Unit,
    onDeleteBgm: () -> Unit,
    onStartRender: () -> Unit,
    onExportVideo: (Uri) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val plan = project.plan ?: return
    val scenes = plan.scenes
    val ni = scenes.count { it.image != null && File(imgDir, it.image).exists() }
    val na = scenes.count { (it.audio != null && File(mediaDir, it.audio).exists()) || it.acut != null }
    val bgmFile = project.bgm?.let { File(mediaDir, it) }?.takeIf { it.exists() }
    val context = LocalContext.current

    val bgmPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onUploadBgm(it) }
    }

    val safeTitle = (project.name.ifBlank { "cerita" })
        .replace(Regex("[^\\w\\- ]+"), "")
        .take(40)
        .trim()
        .ifEmpty { "cerita" }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        uri?.let { onExportVideo(it) }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 16.dp)
        ) {
            StudioCard {
                SectionHeader(
                    title = "Render MP4 9:16",
                    icon = Icons.Rounded.MovieCreation,
                    subtitle = "${scenes.size} adegan · siap dirangkai jadi video"
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ReadinessStatTile(
                        icon = Icons.Rounded.Image,
                        countText = "$ni/${scenes.size}",
                        label = "Gambar",
                        ready = ni == scenes.size && scenes.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    )
                    ReadinessStatTile(
                        icon = Icons.Rounded.Mic,
                        countText = "$na/${scenes.size}",
                        label = "Narasi",
                        ready = na == scenes.size && scenes.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Durasi tiap adegan mengikuti audio narasi. Adegan tanpa gambar memakai latar polos, tanpa audio memakai durasi rancangan. Kualitas & watermark diatur di Pengaturan. Biarkan layar tetap menyala.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 14.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    FieldLabel("Musik latar (opsional)", modifier = Modifier.padding(top = 0.dp, bottom = 0.dp))
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioButton(
                        text = if (bgmFile != null) "Ganti musik" else "Unggah musik",
                        icon = Icons.Rounded.MusicNote,
                        onClick = { bgmPicker.launch(arrayOf("audio/*")) },
                        style = StudioBtnStyle.SECONDARY,
                        small = true,
                        testTag = "upload_bgm_button"
                    )
                    if (bgmFile != null) {
                        StudioButton(
                            text = "Hapus",
                            icon = Icons.Rounded.DeleteOutline,
                            onClick = onDeleteBgm,
                            style = StudioBtnStyle.DANGER,
                            small = true
                        )
                    }
                }
                if (bgmFile != null) {
                    InlineAudioPlayer(file = bgmFile)
                }

                Spacer(Modifier.height(16.dp))
                StudioButton(
                    text = if (renderJob.state == "running") "Sedang merender…" else "Mulai render",
                    icon = Icons.Rounded.PlayArrow,
                    onClick = onStartRender,
                    style = StudioBtnStyle.PRIMARY,
                    enabled = renderJob.state != "running",
                    testTag = "start_render_button",
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (renderJob.message.isNotBlank()) renderJob.message else "Siap merender",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    TagChip(text = "${renderJob.progress.coerceIn(0, 100)}%")
                }
                Spacer(Modifier.height(8.dp))
                StudioProgressBar(progress = renderJob.progress)

                if (renderJob.state == "error" && renderJob.message.isNotBlank()) {
                    ErrorBox("⚠ ${renderJob.message}")
                }
            }

            if (renderJob.hasVideo && renderJob.state != "running" && videoFile.exists()) {
                StudioCard {
                    SectionHeader(
                        title = "Hasil Video",
                        icon = Icons.Rounded.VideoLibrary,
                        subtitle = "$safeTitle.mp4 · Siap diunduh atau dibagikan",
                        trailing = {
                            TagChip(text = "Selesai", textColor = OkGreen, bgColor = OkBg)
                        }
                    )
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = IndigoInk,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 360.dp)
                            .align(Alignment.CenterHorizontally)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(9f / 16f)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black)
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        val mc = MediaController(ctx)
                                        mc.setAnchorView(this)
                                        setMediaController(mc)
                                        setVideoPath(videoFile.absolutePath)
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = true
                                            start()
                                        }
                                    }
                                },
                                update = { vv ->
                                    vv.setVideoPath(videoFile.absolutePath)
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StudioButton(
                            text = "Unduh MP4",
                            icon = Icons.Rounded.Download,
                            onClick = { exportLauncher.launch("$safeTitle.mp4") },
                            style = StudioBtnStyle.GOLD,
                            testTag = "download_mp4_button",
                            modifier = Modifier.weight(1f)
                        )
                        StudioButton(
                            text = "Bagikan",
                            icon = Icons.Rounded.Share,
                            onClick = {
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    videoFile
                                )
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Bagikan Video MP4"))
                            },
                            style = StudioBtnStyle.SECONDARY,
                            testTag = "share_mp4_button",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ReadinessStatTile(
    icon: ImageVector,
    countText: String,
    label: String,
    ready: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = if (ready) OkBg.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(
            width = 1.dp,
            color = if (ready) OkGreen.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (ready) OkGreen.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (ready) OkGreen else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column {
                Text(
                    text = countText,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
