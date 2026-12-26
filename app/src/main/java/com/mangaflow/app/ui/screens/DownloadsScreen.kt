package com.mangaflow.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.DownloadStatus
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.SmallBadge
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(
    repository: MangaRepository,
    onOpenReader: (mangaKey: String, chapterId: String) -> Unit,
    onOpenManga: (mangaKey: String) -> Unit
) {
    val activeTasksMap by repository.downloadManager.activeTasks.collectAsState()
    val rawDownloaded by repository.observeAllDownloads().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    fun parseChNum(raw: String): Double {
        val clean = raw.trim().replace(',', '.')
        clean.toDoubleOrNull()?.let { return it }
        return Regex("(\\d+(?:\\.\\d+)?)").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.MAX_VALUE
    }

    // Group downloaded chapters by manga (newest activity first), and within each manga
    // strictly sort chapters in ascending order regardless of translator or download finish time!
    val downloaded = remember(rawDownloaded) {
        if (rawDownloaded.size <= 1) return@remember rawDownloaded
        val grouped = rawDownloaded.groupBy { it.mangaKey }
        val mangaOrder = grouped.entries
            .sortedByDescending { entry -> entry.value.maxOfOrNull { it.downloadedAt } ?: 0L }
        mangaOrder.flatMap { (_, list) ->
            val numToVols = HashMap<Double, MutableSet<Double>>()
            list.forEach { e ->
                val n = parseChNum(e.chapterNumber)
                val v = parseChNum(e.chapterVolume)
                if (n < Double.MAX_VALUE && v < Double.MAX_VALUE && v > 0.0) {
                    numToVols.getOrPut(n) { HashSet() }.add(v)
                }
            }
            val resetPerVol = numToVols.values.any { it.size > 1 }
            if (resetPerVol) {
                list.sortedWith(compareBy({ parseChNum(it.chapterVolume) }, { parseChNum(it.chapterNumber) }, { it.chapterId }))
            } else {
                list.sortedWith(compareBy({ parseChNum(it.chapterNumber) }, { parseChNum(it.chapterVolume) }, { it.chapterId }))
            }
        }
    }

    val activeTasks = remember(activeTasksMap) {
        activeTasksMap.values.filter { it.status != DownloadStatus.COMPLETED }
    }
    val totalMb = remember(downloaded) {
        downloaded.sumOf { it.sizeBytes } / (1024.0 * 1024.0)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        CompactTopBar(
            title = "Загрузки (Оффлайн)",
            actions = {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(7.dp)
                ) {
                    Text(
                        text = "%.1f МБ".format(totalMb),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        )

        if (activeTasks.isEmpty() && downloaded.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadForOffline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Нет скачанных глав", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Скачивайте главы манги или ранобэ, чтобы читать их полностью оффлайн.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (activeTasks.isNotEmpty()) {
                    item {
                        val cancelRed = Color(0xFFFF4D67)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Очередь загрузки (${activeTasks.size})",
                                style = MaterialTheme.typography.titleMedium
                            )
                            OutlinedButton(
                                onClick = { repository.downloadManager.cancelAllDownloads() },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = cancelRed),
                                border = BorderStroke(1.dp, cancelRed.copy(alpha = 0.85f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Отменить все", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    items(activeTasks, key = { "task_${it.chapterKey}" }) { task ->
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = task.mangaTitle,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = task.chapterTitle,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { repository.downloadManager.cancelDownload(task.chapterKey) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Отменить",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                when (task.status) {
                                    DownloadStatus.QUEUED -> {
                                        Text("В очереди...", fontSize = 11.sp)
                                        Spacer(Modifier.height(3.dp))
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                    DownloadStatus.DOWNLOADING -> {
                                        val progress = if (task.totalPages > 0) {
                                            task.currentPage.toFloat() / task.totalPages.toFloat()
                                        } else 0f
                                        Text(
                                            text = if (task.totalPages > 0) {
                                                "Загрузка: ${task.currentPage} / ${task.totalPages}"
                                            } else {
                                                "Загрузка данных..."
                                            },
                                            fontSize = 11.sp
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        if (task.totalPages > 0) {
                                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                        } else {
                                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        }
                                    }
                                    DownloadStatus.FAILED -> {
                                        Text(
                                            text = "Ошибка: ${task.error ?: "не удалось скачать"}",
                                            color = MaterialTheme.colorScheme.error,
                                            fontSize = 11.sp
                                        )
                                    }
                                    DownloadStatus.COMPLETED -> Unit
                                }
                            }
                        }
                    }
                }

                if (downloaded.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Доступно оффлайн (${downloaded.size})",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    items(downloaded, key = { it.chapterKey }) { item ->
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenReader(item.mangaKey, item.chapterId) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onOpenManga(item.mangaKey) }
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        SmallBadge(
                                            text = item.contentType.labelRu,
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = item.mangaTitle,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = item.chapterTitle,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val unit = if (item.contentType == ContentType.RANOBE) "абз." else "стр."
                                    Text(
                                        text = "${item.pageCount} $unit • %.2f МБ".format(item.sizeBytes / (1024.0 * 1024.0)),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                                IconButton(
                                    onClick = { onOpenReader(item.mangaKey, item.chapterId) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Читать оффлайн",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch { repository.downloadManager.deleteDownload(item.chapterKey) }
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Удалить",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
