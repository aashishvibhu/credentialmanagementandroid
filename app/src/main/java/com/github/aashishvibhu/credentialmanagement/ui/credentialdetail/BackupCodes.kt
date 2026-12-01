package com.github.aashishvibhu.credentialmanagement.ui.credentialdetail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.github.aashishvibhu.credentialmanagement.domain.model.BackupCode
import com.github.aashishvibhu.credentialmanagement.ui.components.SoftField
import com.github.aashishvibhu.credentialmanagement.ui.theme.warningColor

/** Codes left at or below this show a warning. */
const val LOW_CODES = 2

/**
 * "Backup codes" section of the edit screen: an invitation to paste when empty, otherwise a
 * grid where tapping copies a code and used codes are struck through.
 */
@Composable
fun BackupCodesSection(
    codes: List<BackupCode>,
    unsaved: Boolean,
    onPaste: () -> Unit,
    onType: () -> Unit,
    onCodeTap: (BackupCode) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val left = codes.count { !it.isUsed }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Backup codes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                if (codes.isEmpty()) "Optional" else "$left of ${codes.size} left",
                style = MaterialTheme.typography.labelMedium,
                color = if (codes.isNotEmpty() && left <= LOW_CODES) warningColor else colors.onSurfaceVariant
            )
        }

        if (codes.isEmpty()) {
            EmptyCodes(onPaste = onPaste, onType = onType)
            return@Column
        }

        LinearProgressIndicator(
            progress = { left / codes.size.toFloat() },
            color = if (left <= LOW_CODES) warningColor else colors.tertiary,
            trackColor = colors.surfaceContainerHighest,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
        )
        if (left <= LOW_CODES) {
            Text(
                if (left == 0) "All codes are used. Get new ones from the website."
                else "Running low. Consider getting new codes from the website.",
                style = MaterialTheme.typography.bodySmall,
                color = warningColor
            )
        }

        codes.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { code ->
                    CodeTile(code, onClick = { onCodeTap(code) }, modifier = Modifier.weight(1f))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        Text(
            if (unsaved) "New codes are saved when you tap Save."
            else "Tap a code to copy it. Tap a used code to undo.",
            style = MaterialTheme.typography.bodySmall,
            color = if (unsaved) warningColor else colors.onSurfaceVariant
        )
        TextButton(onClick = onPaste, modifier = Modifier.align(Alignment.Start)) {
            Icon(Icons.Outlined.ContentPaste, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Paste new codes")
        }
    }
}

@Composable
private fun EmptyCodes(onPaste: () -> Unit, onType: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .dashedBorder(colors.outline, 16.dp)
            .padding(16.dp)
    ) {
        Icon(Icons.Outlined.Key, null, tint = colors.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Text(
            "Paste the codes exactly as the website shows them",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = onPaste, shape = RoundedCornerShape(50)) {
            Icon(Icons.Outlined.ContentPaste, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Paste from clipboard")
        }
        TextButton(onClick = onType) {
            Text("Type them instead", color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CodeTile(code: BackupCode, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .then(
                if (code.isUsed) Modifier.dashedBorder(colors.outline, 12.dp)
                else Modifier.background(colors.surfaceContainer)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp)
    ) {
        Text(
            code.code,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodyMedium,
            textDecoration = if (code.isUsed) TextDecoration.LineThrough else null,
            color = if (code.isUsed) colors.onSurfaceVariant.copy(alpha = 0.6f) else colors.onSurface,
            maxLines = 1
        )
    }
}

/** Shows codes found in pasted text so wrong ones can be removed before adding. */
@Composable
fun ReviewCodesDialog(
    review: CredentialDetailViewModel.CodeReview,
    onRemove: (String) -> Unit,
    onCancel: () -> Unit,
    onConfirm: (replace: Boolean) -> Unit
) {
    var replace by remember(review.hasExisting) { mutableStateOf(review.hasExisting) }
    val count = review.codes.size

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (count == 1) "1 code found" else "$count codes found") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Remove any that aren't codes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .height((count.coerceAtMost(6) * 46).dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    review.codes.forEach { code ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    code,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 12.dp)
                                )
                                IconButton(onClick = { onRemove(code) }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Outlined.Close, "Remove $code", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
                if (review.hasExisting) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { replace = !replace }
                    ) {
                        Checkbox(checked = replace, onCheckedChange = { replace = it })
                        Text("Replace the old codes", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(replace) }) {
                Text(if (count == 1) "Add 1 code" else "Add $count codes")
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}

/** For codes that can't be copied, e.g. read off a printout. */
@Composable
fun TypeCodesDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Type backup codes") },
        text = {
            SoftField(
                value = text,
                onValueChange = { text = it },
                label = "One code per line",
                singleLine = false
            )
        },
        confirmButton = {
            TextButton(onClick = { onDone(text) }, enabled = text.isNotBlank()) { Text("Find codes") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun Modifier.dashedBorder(color: Color, radius: androidx.compose.ui.unit.Dp) = drawBehind {
    drawRoundRect(
        color = color,
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
    )
}
