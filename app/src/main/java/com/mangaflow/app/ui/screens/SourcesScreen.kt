package com.mangaflow.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.SourceInfo
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.SmallBadge
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets

@Composable
fun SourcesScreen(
    repository: MangaRepository,
    onBack: () -> Unit
) {
    val enabledSources by repository.preferences.enabledSources.collectAsState()
    val mangaSources = remember { repository.sourceRegistry.getInfoByType(ContentType.MANGA) }
    val ranobeSources = remember { repository.sourceRegistry.getInfoByType(ContentType.RANOBE) }
    val safeBottom = LocalSystemBarSafeInsets.current.bottom

    Column(modifier = Modifier.fillMaxSize()) {
        CompactTopBar(
            title = "Выбор сайтов",
            leading = {
                IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", modifier = Modifier.size(20.dp))
                }
            }
        )

        LazyColumn(
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 10.dp + safeBottom),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Text(
                    text = "Сайты манги (${mangaSources.count { it.id in enabledSources }}/${mangaSources.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }

            items(mangaSources, key = { it.id }) { src ->
                SourceToggleCard(
                    src = src,
                    checked = src.id in enabledSources,
                    onToggle = { repository.preferences.setSourceEnabled(src.id, it) }
                )
            }

            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Сайты ранобэ (${ranobeSources.count { it.id in enabledSources }}/${ranobeSources.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }

            items(ranobeSources, key = { it.id }) { src ->
                SourceToggleCard(
                    src = src,
                    checked = src.id in enabledSources,
                    onToggle = { repository.preferences.setSourceEnabled(src.id, it) }
                )
            }
        }
    }
}

@Composable
private fun SourceToggleCard(
    src: SourceInfo,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle(!checked) }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = onToggle
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = src.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.width(6.dp))
                    SmallBadge(
                        text = src.languageLabel,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (src.isAdult) {
                        Spacer(Modifier.width(4.dp))
                        SmallBadge(
                            text = "18+",
                            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                            contentColor = Color.White
                        )
                    }
                }
                Text(
                    text = src.description,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
