package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.example.model.JobStatus
import com.example.model.ProjectData
import com.example.ui.components.ErrorBox
import com.example.ui.components.FieldLabel
import com.example.ui.components.InlineAudioPlayer
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioProgressBar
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
                Text("Render MP4 9:16", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("$ni/${scenes.size}", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "Gambar",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("$na/${scenes.size}", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "Narasi",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Durasi tiap adegan mengikuti audio narasi. Adegan tanpa gambar memakai latar polos, tanpa audio memakai durasi rancangan. Kualitas & watermark diatur di ⚙ Pengaturan. Biarkan layar tetap menyala.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FieldLabel("🎵 Musik latar (opsional)")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioButton(
                        text = if (bgmFile != null) "Ganti musik" else "Unggah musik",
                        onClick = { bgmPicker.launch(arrayOf("audio/*")) },
                        style = StudioBtnStyle.SECONDARY,
                        small = true,
                        testTag = "upload_bgm_button"
                    )
                    if (bgmFile != null) {
                        StudioButton(
                            text = "Hapus",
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
                    text = "▶ Mulai render",
                    onClick = onStartRender,
                    style = StudioBtnStyle.PRIMARY,
                    enabled = renderJob.state != "running",
                    testTag = "start_render_button",
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                StudioProgressBar(progress = renderJob.progress)

                if (renderJob.state == "error" && renderJob.message.isNotBlank()) {
                    ErrorBox("⚠ ${renderJob.message}")
                } else if (renderJob.message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = renderJob.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (renderJob.hasVideo && renderJob.state != "running" && videoFile.exists()) {
                StudioCard {
                    Text("Hasil", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 360.dp)
                            .aspectRatio(9f / 16f)
                            .align(Alignment.CenterHorizontally)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StudioButton(
                            text = "⬇ Unduh MP4",
                            onClick = { exportLauncher.launch("$safeTitle.mp4") },
                            style = StudioBtnStyle.GOLD,
                            testTag = "download_mp4_button"
                        )
                        StudioButton(
                            text = "Bagikan",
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
                            testTag = "share_mp4_button"
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
