package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.model.ProjectSummary
import com.example.ui.components.StudioBtnStyle
import com.example.ui.components.StudioButton
import com.example.ui.components.StudioCard
import com.example.ui.theme.IndigoHero
import com.example.ui.theme.IndigoInk

@Composable
fun HomeScreen(
    projects: List<ProjectSummary>,
    onNewProject: () -> Unit,
    onOpenProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit
) {
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    pendingDeleteId?.let { delId ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("Hapus proyek?") },
            text = { Text("Hapus proyek ini beserta semua file?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteId = null
                        onDeleteProject(delId)
                    }
                ) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text("Batal")
                }
            }
        )
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 16.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(IndigoInk, IndigoHero)))
                        .padding(18.dp)
                ) {
                    Text(
                        text = "Video story telling, otomatis ✨",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Tulis ide → AI merancang naskah & visual → rekam narasi → gambar dibuat konsisten → render MP4 9:16 dengan motion graphic.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFC7CDF3)
                    )
                    Spacer(Modifier.height(14.dp))
                    StudioButton(
                        text = "+ Cerita baru",
                        onClick = onNewProject,
                        style = StudioBtnStyle.GOLD,
                        testTag = "new_project_button"
                    )
                }
            }

            if (projects.isEmpty()) {
                item {
                    Text(
                        text = "Belum ada proyek.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp)
                    )
                }
            } else {
                items(projects, key = { it.id }) { proj ->
                    StudioCard {
                        Text(
                            text = proj.name,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        val renderedLabel = if (proj.hasVideo) " · 🎬 sudah dirender" else ""
                        Text(
                            text = "${proj.created} · ${proj.scenes} adegan$renderedLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudioButton(
                                text = "Buka",
                                onClick = { onOpenProject(proj.id) },
                                style = StudioBtnStyle.PRIMARY,
                                small = true,
                                testTag = "open_project_${proj.id}"
                            )
                            StudioButton(
                                text = "Hapus",
                                onClick = { pendingDeleteId = proj.id },
                                style = StudioBtnStyle.DANGER,
                                small = true,
                                testTag = "delete_project_${proj.id}"
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
