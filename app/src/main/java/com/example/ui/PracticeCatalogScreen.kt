package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.LessonProgressRecord
import com.example.model.CatalogGenre
import com.example.model.PianoLesson
import com.example.ui.theme.DuoCoral
import com.example.ui.theme.DuoEmerald
import com.example.ui.theme.DuoGold
import com.example.ui.theme.DuoSky
import com.example.ui.theme.DuoViolet
import java.text.Normalizer

private fun normalizeSearchText(raw: String): String {
    val decomposed = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
    return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
}

/**
 * Catálogo de práctica de 100+ canciones de teclado + partituras importadas (MusicXML, MEI, MIDI, JSON).
 * Cada canción incluye un botón dedicado de reproducción/escucha (preview) para saber cómo debe sonar
 * antes de practicar, además de filtros por género/artista y soporte completo Modo Claro / Oscuro.
 */
@Composable
fun PracticeCatalogContent(
    songs: List<PianoLesson>,
    currentLessonId: String,
    progressByLessonId: Map<String, LessonProgressRecord>,
    previewPlayingSongId: String?,
    previewProgress: Float,
    onSelectSong: (PianoLesson) -> Unit,
    onTogglePreview: (PianoLesson) -> Unit,
    onOpenImportScore: () -> Unit,
    onDeleteImportedSong: (String) -> Unit,
    modifier: Modifier = Modifier,
    showStandaloneTopBar: Boolean = false,
    onClose: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedGenre by rememberSaveable { mutableStateOf<CatalogGenre?>(null) }

    val filteredSongs by remember(songs, searchQuery, selectedGenre) {
        derivedStateOf {
            val normalizedQuery = normalizeSearchText(searchQuery.trim())
            songs.filter { song ->
                val matchesGenre = selectedGenre == null || song.catalogGenre == selectedGenre
                val matchesQuery = normalizedQuery.isEmpty() ||
                    normalizeSearchText(song.title).contains(normalizedQuery) ||
                    normalizeSearchText(song.artist).contains(normalizedQuery) ||
                    normalizeSearchText(song.subtitle).contains(normalizedQuery)
                matchesGenre && matchesQuery
            }
        }
    }

    val indexMap = remember(songs) {
        songs.mapIndexed { idx, lesson -> lesson.id to (idx + 1) }.toMap()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .testTag("practice_catalog_screen")
    ) {
        Surface(
            color = colors.surface,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showStandaloneTopBar) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.testTag("catalog_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_close),
                                tint = colors.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Icon(
                        imageVector = Icons.Default.LibraryMusic,
                        contentDescription = null,
                        tint = DuoEmerald,
                        modifier = Modifier.size(22.dp)
                    )

                    Text(
                        text = stringResource(R.string.catalog_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    // Botón para importar partituras estándar (MusicXML, MEI, MIDI, JSON)
                    Button(
                        onClick = onOpenImportScore,
                        colors = ButtonDefaults.buttonColors(containerColor = DuoSky, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("import_score_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = stringResource(R.string.import_button_label),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                // Buscador en fila completa
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.catalog_search_hint),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = DuoSky,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.action_close),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DuoSky,
                        unfocusedBorderColor = colors.outline,
                        focusedContainerColor = colors.background,
                        unfocusedContainerColor = colors.background
                    ),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("catalog_search_input")
                )

                // Filtros por género / artista + Mis Partituras
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedGenre == null,
                            onClick = { selectedGenre = null },
                            label = { Text("Todas (${songs.size})") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = DuoEmerald,
                                selectedLabelColor = Color.White
                            ),
                            modifier = Modifier.testTag("catalog_filter_all")
                        )
                    }
                    items(CatalogGenre.entries) { genre ->
                        val count = remember(songs, genre) {
                            songs.count { it.catalogGenre == genre }
                        }
                        if (genre != CatalogGenre.IMPORTED || count > 0) {
                            FilterChip(
                                selected = selectedGenre == genre,
                                onClick = {
                                    selectedGenre = if (selectedGenre == genre) null else genre
                                },
                                label = { Text("${genre.labelEs} ($count)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = if (genre == CatalogGenre.IMPORTED) DuoViolet else DuoSky,
                                    selectedLabelColor = Color.White
                                ),
                                modifier = Modifier.testTag("catalog_filter_${genre.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }

        if (filteredSongs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.catalog_empty_search),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurfaceVariant
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 310.dp),
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("catalog_song_grid")
            ) {
                itemsIndexed(filteredSongs, key = { _, item -> item.id }) { _, song ->
                    val catalogNum = indexMap[song.id] ?: 1
                    val record = progressByLessonId[song.id]
                    val isCurrent = song.id == currentLessonId
                    val isPreviewing = previewPlayingSongId == song.id
                    CatalogSongCard(
                        number = catalogNum,
                        song = song,
                        record = record,
                        isSelected = isCurrent,
                        isPreviewing = isPreviewing,
                        previewProgress = if (isPreviewing) previewProgress else 0f,
                        onSelect = { onSelectSong(song) },
                        onTogglePreview = { onTogglePreview(song) },
                        onDelete = if (song.isImported) {
                            { onDeleteImportedSong(song.id) }
                        } else {
                            null
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun PracticeCatalogScreen(
    songs: List<PianoLesson>,
    currentLessonId: String,
    progressByLessonId: Map<String, LessonProgressRecord>,
    previewPlayingSongId: String?,
    previewProgress: Float,
    onSelectSong: (PianoLesson) -> Unit,
    onTogglePreview: (PianoLesson) -> Unit,
    onOpenImportScore: () -> Unit,
    onDeleteImportedSong: (String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    PracticeCatalogContent(
        songs = songs,
        currentLessonId = currentLessonId,
        progressByLessonId = progressByLessonId,
        previewPlayingSongId = previewPlayingSongId,
        previewProgress = previewProgress,
        onSelectSong = onSelectSong,
        onTogglePreview = onTogglePreview,
        onOpenImportScore = onOpenImportScore,
        onDeleteImportedSong = onDeleteImportedSong,
        showStandaloneTopBar = true,
        onClose = onClose,
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
    )
}

@Composable
private fun CatalogSongCard(
    number: Int,
    song: PianoLesson,
    record: LessonProgressRecord?,
    isSelected: Boolean,
    isPreviewing: Boolean,
    previewProgress: Float,
    onSelect: () -> Unit,
    onTogglePreview: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val colors = MaterialTheme.colorScheme
    val badgeColor = when (song.catalogGenre) {
        CatalogGenre.IMPORTED -> DuoViolet
        CatalogGenre.MAGO_DE_OZ -> DuoViolet
        CatalogGenre.QUEEN -> Color(0xFFFF7A00)
        CatalogGenre.ABBA -> DuoSky
        CatalogGenre.ELTON_JOHN -> DuoGold
        CatalogGenre.JAZZ -> Color(0xFF0EA5E9)
        CatalogGenre.CLASSICAL_VIRTUOSO -> DuoEmerald
        else -> DuoSky
    }

    Surface(
        color = if (isSelected) colors.primaryContainer else colors.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (isSelected || isPreviewing) 2.dp else 1.2.dp,
            color = when {
                isPreviewing -> DuoSky
                isSelected -> DuoEmerald
                else -> colors.outline
            }
        ),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onSelect)
            .testTag("catalog_song_${song.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(badgeColor.copy(alpha = 0.18f))
                ) {
                    Text(
                        text = number.toString().padStart(2, '0'),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (song.catalogGenre == CatalogGenre.ELTON_JOHN) colors.onTertiaryContainer else badgeColor
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = song.artist.ifBlank { song.subtitle },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    val stars = record?.stars ?: 0
                    for (s in 1..3) {
                        Icon(
                            imageVector = if (s <= stars) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = null,
                            tint = if (s <= stars) DuoGold else colors.outline,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Etiquetas de BPM, dificultad, "Completa" o formato importado
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = colors.secondaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "${song.bpm} BPM",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        color = colors.tertiaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        val levelLabel = when (song.difficulty) {
                            1 -> "Fácil"
                            2 -> "Medio"
                            else -> "Virtuoso"
                        }
                        Text(
                            text = levelLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    if (song.isFullArrangement) {
                        Surface(
                            color = colors.primaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.lesson_full_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (!song.sourceFormat.isNullOrBlank()) {
                        Surface(
                            color = DuoViolet.copy(alpha = 0.20f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = song.sourceFormat,
                                style = MaterialTheme.typography.labelSmall,
                                color = DuoViolet,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Controles: Eliminar (si importada) + Botón de Reproducción Preview (48.dp) + Practicar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (onDelete != null) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_imported_${song.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = stringResource(R.string.delete_imported_cd),
                                tint = DuoCoral,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Botón de escucha / vista previa en cada canción (objetivo táctil >= 48.dp)
                    Box(contentAlignment = Alignment.Center) {
                        if (isPreviewing) {
                            CircularProgressIndicator(
                                progress = { previewProgress },
                                color = DuoSky,
                                trackColor = colors.outline.copy(alpha = 0.35f),
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                        IconButton(
                            onClick = onTogglePreview,
                            modifier = Modifier.testTag("catalog_preview_${song.id}")
                        ) {
                            Icon(
                                imageVector = if (isPreviewing) Icons.Default.Stop else Icons.Default.VolumeUp,
                                contentDescription = stringResource(
                                    if (isPreviewing) R.string.preview_stop_cd else R.string.preview_play_cd
                                ),
                                tint = if (isPreviewing) DuoCoral else DuoSky,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = onSelect,
                        color = DuoEmerald,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("catalog_practice_btn_${song.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.catalog_play_action),
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.catalog_play_action),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}
