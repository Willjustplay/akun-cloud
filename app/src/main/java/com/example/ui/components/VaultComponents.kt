package com.example.ui.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.SyncStatus
import com.example.data.model.VaultCategory
import com.example.security.PasswordStrengthResult
import com.example.security.StrengthLevel
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.FileBlue
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NoteViolet
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.VaultEmerald
import com.example.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

fun copyToClipboard(context: Context, label: String, text: String, isSensitive: Boolean = true) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    if (isSensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    clipboard.setPrimaryClip(clip)
}

fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}

fun formatTimestamp(epochMillis: Long): String {
    if (epochMillis <= 0L) return "Never"
    val sdf = SimpleDateFormat("MMM dd, HH:mm", Locale.US)
    return sdf.format(Date(epochMillis))
}

fun categoryColor(category: VaultCategory): Color = when (category) {
    VaultCategory.ACCOUNT -> VaultEmerald
    VaultCategory.NOTE -> NoteViolet
    VaultCategory.FILE -> FileBlue
}

fun categoryIcon(category: VaultCategory): ImageVector = when (category) {
    VaultCategory.ACCOUNT -> Icons.Filled.Key
    VaultCategory.NOTE -> Icons.Filled.Description
    VaultCategory.FILE -> Icons.Filled.FolderZip
}

@Composable
fun ObsidianCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(18.dp),
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            tonalElevation = 2.dp
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(18.dp),
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            tonalElevation = 2.dp
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    }
}

@Composable
fun ObsidianShieldEmblem(
    size: Dp = 76.dp,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    secondaryAccent: Color = MaterialTheme.colorScheme.secondary
) {
    Canvas(modifier = Modifier.size(size)) {
        if (this.size.minDimension <= 0f) return@Canvas
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val radius = (this.size.minDimension * 0.44f).coerceAtLeast(1f)
        val glowRadius = (this.size.minDimension * 0.5f).coerceAtLeast(1f)

        // Soft radial obsidian glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accentColor.copy(alpha = 0.28f), Color.Transparent),
                center = Offset(cx, cy),
                radius = glowRadius
            ),
            radius = glowRadius,
            center = Offset(cx, cy)
        )

        // Outer hexagon path
        val hexPath = Path()
        for (i in 0 until 6) {
            val angleRad = Math.toRadians((60 * i - 90).toDouble())
            val x = cx + radius * cos(angleRad).toFloat()
            val y = cy + radius * sin(angleRad).toFloat()
            if (i == 0) hexPath.moveTo(x, y) else hexPath.lineTo(x, y)
        }
        hexPath.close()

        drawPath(
            path = hexPath,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF1F2A3D), Color(0xFF0E131C)),
                start = Offset(0f, 0f),
                end = Offset(this.size.width, this.size.height)
            )
        )
        drawPath(
            path = hexPath,
            brush = Brush.linearGradient(
                colors = listOf(accentColor, secondaryAccent),
                start = Offset(0f, 0f),
                end = Offset(this.size.width, this.size.height)
            ),
            style = Stroke(width = this.size.minDimension * 0.045f, cap = StrokeCap.Round)
        )

        // Glowing keyhole circle + stem
        val holeRadius = radius * 0.24f
        drawCircle(
            color = accentColor,
            radius = holeRadius,
            center = Offset(cx, cy - radius * 0.14f)
        )
        val stemPath = Path().apply {
            moveTo(cx - holeRadius * 0.55f, cy - radius * 0.02f)
            lineTo(cx + holeRadius * 0.55f, cy - radius * 0.02f)
            lineTo(cx + holeRadius * 0.85f, cy + radius * 0.44f)
            lineTo(cx - holeRadius * 0.85f, cy + radius * 0.44f)
            close()
        }
        drawPath(path = stemPath, color = accentColor)
    }
}

@Composable
fun SyncStatusBadge(
    status: SyncStatus,
    modifier: Modifier = Modifier
) {
    val (bg, fg, icon) = when (status) {
        SyncStatus.SYNCED -> Triple(
            VaultEmerald.copy(alpha = 0.14f),
            VaultEmerald,
            Icons.Filled.CloudDone
        )

        SyncStatus.PENDING_PUSH -> Triple(
            WarningAmber.copy(alpha = 0.16f),
            WarningAmber,
            Icons.Filled.CloudUpload
        )

        SyncStatus.PENDING_DELETE -> Triple(
            DangerCrimson.copy(alpha = 0.16f),
            DangerCrimson,
            Icons.Filled.DeleteSweep
        )

        SyncStatus.CONFLICT -> Triple(
            DangerCrimson.copy(alpha = 0.20f),
            DangerCrimson,
            Icons.Filled.Warning
        )
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = status.label,
            tint = fg,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg
        )
    }
}

@Composable
fun PasswordStrengthMeter(
    strength: PasswordStrengthResult,
    modifier: Modifier = Modifier
) {
    val color = when (strength.level) {
        StrengthLevel.WEAK -> DangerCrimson
        StrengthLevel.FAIR -> WarningAmber
        StrengthLevel.STRONG -> SyncCyan
        StrengthLevel.FORTRESS -> VaultEmerald
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Strength: ${strength.level.label}",
                style = MaterialTheme.typography.labelMedium,
                color = color,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "${strength.entropyBits.roundToInt()} bits entropy",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = JetBrainsMonoFontFamily
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { strength.score },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    }
}

@Composable
fun CryptoStatusPill(
    label: String,
    accent: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(accent.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent
        )
    }
}
