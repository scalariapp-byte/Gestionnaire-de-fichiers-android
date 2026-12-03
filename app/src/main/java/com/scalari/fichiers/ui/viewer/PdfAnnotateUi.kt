package com.scalari.fichiers.ui.viewer

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// ------------------------------------------------------------------ Mot de passe

@Composable
fun PdfPasswordPrompt(wrong: Boolean, onSubmit: (String) -> Unit, onOpenElsewhere: () -> Unit, modifier: Modifier = Modifier) {
    var pw by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Filled.Lock, null, tint = Color(0xFF475467), modifier = Modifier.size(40.dp))
        Text("Ce PDF est protégé par un mot de passe", textAlign = TextAlign.Center, color = Color(0xFF1D2939))
        OutlinedTextField(
            value = pw,
            onValueChange = { pw = it },
            label = { Text("Mot de passe") },
            singleLine = true,
            isError = wrong,
            supportingText = if (wrong) ({ Text("Mot de passe incorrect") }) else null,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (pw.isNotEmpty()) onSubmit(pw) }),
            modifier = Modifier.focusRequester(focus),
        )
        Button(onClick = { onSubmit(pw) }, enabled = pw.isNotEmpty()) { Text("Ouvrir") }
        TextButton(onClick = onOpenElsewhere) { Text("Ouvrir avec une autre application") }
    }
}

// ------------------------------------------------------------------ Dessin

/** Affiche les annotations d'une page et, si [annotations] est actif, capte le dessin. */
@Composable
fun PdfMarksLayer(
    page: Int,
    annotations: PdfAnnotations,
    listState: LazyListState,
    onTextRequest: (Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier.pointerInput(page, annotations) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                fun norm(p: Offset) = Offset(p.x / w, p.y / h)
                val tool = annotations.tool.value
                var stroke: PdfMark.Stroke? = null
                if (tool != PdfTool.TEXT) {
                    val hl = tool == PdfTool.HIGHLIGHT
                    stroke = PdfMark.Stroke(
                        page = page,
                        highlight = hl,
                        color = if (hl) PdfAnnotations.HIGHLIGHT_COLOR else annotations.color.value,
                        width = if (hl) PdfAnnotations.HIGHLIGHT_WIDTH else PdfAnnotations.PEN_WIDTH,
                    ).also { it.points += norm(down.position) }
                    annotations.marks += stroke
                }
                down.consume()
                var moved = false
                var multi = false
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.count { it.pressed }
                    if (pressed == 0) break
                    if (pressed >= 2) {
                        // Deux doigts : faire défiler les pages au lieu de dessiner.
                        if (!multi) {
                            multi = true
                            stroke?.let { annotations.marks.remove(it) }
                            stroke = null
                        }
                        listState.dispatchRawDelta(-event.calculatePan().y)
                    } else if (!multi) {
                        val c = event.changes.first { it.pressed }
                        if ((c.position - down.position).getDistance() > 6f) moved = true
                        stroke?.points?.add(norm(c.position))
                    }
                    event.changes.forEach { it.consume() }
                }
                if (tool == PdfTool.TEXT && !moved && !multi) onTextRequest(norm(down.position))
            }
        },
    ) {
        val w = size.width
        val h = size.height
        for (m in annotations.marks) {
            if (m.page != page) continue
            when (m) {
                is PdfMark.Stroke -> {
                    if (m.points.isEmpty()) continue
                    val path = Path()
                    val first = m.points.first()
                    path.moveTo(first.x * w, first.y * h)
                    if (m.points.size == 1) path.lineTo(first.x * w + 0.5f, first.y * h)
                    for (i in 1 until m.points.size) path.lineTo(m.points[i].x * w, m.points[i].y * h)
                    drawPath(
                        path,
                        color = Color(m.color).copy(alpha = if (m.highlight) 0.38f else 1f),
                        style = Stroke(width = m.width * w, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                is PdfMark.Text -> drawIntoCanvas { c ->
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color(m.color).toArgb()
                        textSize = m.size * w
                        typeface = android.graphics.Typeface.SANS_SERIF
                    }
                    c.nativeCanvas.drawText(m.text, m.at.x * w, m.at.y * h + paint.textSize, paint)
                }
            }
        }
    }
}

@Composable
fun PdfAnnotationToolbar(annotations: PdfAnnotations, modifier: Modifier = Modifier) {
    val tool by annotations.tool
    val color by annotations.color
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                for (t in PdfTool.entries) {
                    FilterChip(selected = tool == t, onClick = { annotations.tool.value = t }, label = { Text(t.label) })
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { annotations.marks.removeLastOrNull() }, enabled = annotations.marks.isNotEmpty()) {
                    Icon(Icons.AutoMirrored.Filled.Undo, "Annuler le dernier tracé")
                }
            }
            if (tool != PdfTool.HIGHLIGHT) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (c in PdfAnnotations.penColors) {
                        Box(
                            Modifier
                                .size(30.dp)
                                .background(Color(c), CircleShape)
                                .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (c == color) 1f else 0f), CircleShape)
                                .clickable { annotations.color.value = c },
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (tool == PdfTool.TEXT) "Touchez la page pour écrire" else "1 doigt : dessiner (signature…) · 2 doigts : défiler",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text("Passez sur le texte à surligner · 2 doigts : défiler", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun PdfTextDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter du texte") },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text("Ajouter") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Choix d'enregistrement : copie (par défaut) ou remplacement de l'original. */
@Composable
fun PdfSaveDialog(copyName: String, canReplace: Boolean, onDismiss: () -> Unit, onCopy: () -> Unit, onReplace: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enregistrer") },
        text = {
            Text(
                if (canReplace) "Enregistrer une copie « $copyName », ou remplacer le fichier d'origine ?"
                else "Le PDF d'origine est protégé : une copie sans mot de passe « $copyName » sera créée à côté."
            )
        },
        confirmButton = { TextButton(onClick = onCopy) { Text("Copie") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Annuler") }
                if (canReplace) TextButton(onClick = onReplace) { Text("Remplacer") }
            }
        },
    )
}

// ------------------------------------------------------------------ Formulaire

@Composable
fun PdfFormDialog(fields: List<FormField>, onDismiss: () -> Unit, onSave: (List<FormField>) -> Unit) {
    val values = remember(fields) { mutableStateListOf<FormField>().apply { addAll(fields) } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 640.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("Remplir le formulaire", style = MaterialTheme.typography.titleLarge)
                Text("${fields.size} champ${if (fields.size > 1) "s" else ""}", style = MaterialTheme.typography.bodySmall)
                LazyColumn(
                    Modifier.weight(1f, fill = false).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(values.indices.toList(), key = { values[it].name }) { i ->
                        when (val f = values[i]) {
                            is FormField.TextValue -> OutlinedTextField(
                                value = f.value,
                                onValueChange = { values[i] = f.copy(value = it) },
                                label = { Text(f.label) },
                                singleLine = !f.multiline,
                                minLines = if (f.multiline) 3 else 1,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            is FormField.Check -> Row(
                                Modifier.fillMaxWidth().clickable { values[i] = f.copy(checked = !f.checked) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = f.checked, onCheckedChange = { values[i] = f.copy(checked = it) })
                                Text(f.label)
                            }
                            is FormField.Choice -> {
                                var open by remember { mutableStateOf(false) }
                                Box {
                                    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                                        Text("${f.label} : ${f.value.ifEmpty { "—" }}")
                                    }
                                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                        for (o in f.options) DropdownMenuItem(text = { Text(o) }, onClick = { open = false; values[i] = f.copy(value = o) })
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Annuler") }
                    TextButton(onClick = { onSave(values.toList()) }) { Text("Enregistrer") }
                }
            }
        }
    }
}
