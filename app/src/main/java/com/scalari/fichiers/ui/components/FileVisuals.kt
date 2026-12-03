@file:OptIn(ExperimentalFoundationApi::class)

package com.scalari.fichiers.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.scalari.fichiers.data.FileItem
import com.scalari.fichiers.data.FileType
import com.scalari.fichiers.data.formatDate
import com.scalari.fichiers.data.formatSize

@Suppress("DEPRECATION")
fun FileType.icon(): ImageVector = when (this) {
    FileType.FOLDER -> Icons.Filled.Folder
    FileType.IMAGE -> Icons.Filled.Image
    FileType.VIDEO -> Icons.Filled.Movie
    FileType.AUDIO -> Icons.Filled.AudioFile
    FileType.PDF -> Icons.Filled.PictureAsPdf
    FileType.DOCUMENT -> Icons.Filled.Description
    FileType.SPREADSHEET -> Icons.Filled.TableChart
    FileType.PRESENTATION -> Icons.Filled.Slideshow
    FileType.TEXT -> Icons.Filled.TextFields
    FileType.CODE -> Icons.Filled.Code
    FileType.ARCHIVE -> Icons.Filled.FolderZip
    FileType.APK -> Icons.Filled.Android
    FileType.OTHER -> Icons.Filled.InsertDriveFile
}

@Composable
fun FileType.tint(): Color = when (this) {
    FileType.FOLDER -> MaterialTheme.colorScheme.primary
    FileType.IMAGE -> Color(0xFF43A047)
    FileType.VIDEO -> Color(0xFFE53935)
    FileType.AUDIO -> Color(0xFF8E24AA)
    FileType.PDF -> Color(0xFFD32F2F)
    FileType.DOCUMENT -> Color(0xFF1E88E5)
    FileType.SPREADSHEET -> Color(0xFF2E7D32)
    FileType.PRESENTATION -> Color(0xFFEF6C00)
    FileType.TEXT -> Color(0xFF607D8B)
    FileType.CODE -> Color(0xFF00897B)
    FileType.ARCHIVE -> Color(0xFF8D6E63)
    FileType.APK -> Color(0xFF7CB342)
    FileType.OTHER -> Color(0xFF757575)
}

@Composable
fun FileThumbnail(item: FileItem, modifier: Modifier = Modifier, iconSize: Int = 26) {
    val color = item.type.tint()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(item.type.icon(), contentDescription = null, tint = color, modifier = Modifier.size(iconSize.dp))
        if (item.type == FileType.IMAGE || item.type == FileType.VIDEO) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(item.file)
                    .size(256)
                    .memoryCacheKey("${item.path}:${item.lastModified}")
                    .apply {
                        // Vignettes fixes : pas d'animation (GIF) dans les listes, économise la batterie.
                        if (item.type == FileType.IMAGE) decoderFactory(coil.decode.BitmapFactoryDecoder.Factory())
                    }
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (item.type == FileType.VIDEO) {
                Icon(
                    Icons.Filled.PlayCircle,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size((iconSize * 0.8f).dp),
                )
            }
        }
    }
}

fun FileItem.subtitle(): String =
    if (isDirectory && childCount < 0) formatDate(lastModified)
    else if (isDirectory) "${childCount} élément${if (childCount > 1) "s" else ""} · ${formatDate(lastModified)}"
    else "${formatSize(size)} · ${formatDate(lastModified)}"

@Composable
fun FileRow(
    item: FileItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    supporting: String = item.subtitle(),
    compact: Boolean = false,
) {
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        label = "rowBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            FileThumbnail(item, Modifier.size(if (compact) 34.dp else 48.dp))
            if (selected) SelectedBadge(Modifier.align(Alignment.BottomEnd))
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 16.dp)
        ) {
            Text(
                item.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (item.isHidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (item.isDirectory && !selected) {
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SelectedBadge(modifier: Modifier = Modifier) {
    Icon(
        Icons.Filled.CheckCircle,
        contentDescription = "Sélectionné",
        tint = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .size(20.dp)
            .background(MaterialTheme.colorScheme.surface, CircleShape),
    )
}

@Composable
fun FileGridItem(
    item: FileItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    gallery: Boolean = false,
) {
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        label = "gridBg",
    )
    if (gallery) {
        // Galerie : vignette seule, bord à bord ; les dossiers gardent leur nom.
        Box(
            modifier
                .padding(1.dp)
                .background(bg)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(if (selected) 6.dp else 0.dp),
        ) {
            FileThumbnail(item, Modifier.fillMaxWidth().aspectRatio(1f), iconSize = 40)
            if (item.isDirectory) {
                Text(
                    item.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(4.dp),
                )
            }
            if (selected) SelectedBadge(Modifier.align(Alignment.TopEnd).padding(4.dp))
        }
        return
    }
    Column(
        modifier = modifier
            .padding(4.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
    ) {
        Box {
            FileThumbnail(
                item,
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                iconSize = 44,
            )
            if (selected) SelectedBadge(Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Text(
            item.name,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
        )
        if (item.isDirectory && item.childCount >= 0) {
            Text(
                "${item.childCount} élément${if (item.childCount > 1) "s" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
