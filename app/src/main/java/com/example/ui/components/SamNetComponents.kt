package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.EntityStatus
import com.example.domain.model.NetworkItem
import com.example.domain.model.OrderStatus
import com.example.ui.theme.*

@Composable
fun SamNetLogoImage(
    modifier: Modifier = Modifier,
    size: Dp = 88.dp,
    onSecretTap: (() -> Unit)? = null,
) {
    val clickMod = if (onSecretTap != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onSecretTap,
        )
    } else {
        Modifier
    }
    Image(
        painter = painterResource(id = R.drawable.sam_net_logo),
        contentDescription = stringResource(id = R.string.app_logo_desc),
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(18.dp))
            .then(clickMod)
            .testTag("sam_net_logo_image"),
    )
}

@Composable
fun SandboxBanner(
    modifier: Modifier = Modifier,
    text: String = stringResource(id = R.string.sandbox_mode_badge),
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = StatusWarningContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Science,
                contentDescription = null,
                tint = StatusWarning,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = SamGoldLight,
            )
        }
    }
}

@Composable
fun NetworkLogoAvatar(
    network: NetworkItem,
    size: Dp = 56.dp,
) {
    val borderBrush = Brush.linearGradient(listOf(SamSkyBlue, SamGold))
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(SamObsidian)
            .border(1.5.dp, borderBrush, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (!network.customLogoUri.isNullOrBlank()) {
            AsyncImage(
                model = network.customLogoUri,
                contentDescription = "شعار ${network.name}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.sam_net_logo),
                contentDescription = "شعار ${network.name}",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp),
            )
        }
    }
}

@Composable
fun OrderStatusChip(status: OrderStatus) {
    val (bg, fg, icon) = when (status) {
        OrderStatus.COMPLETED -> Triple(StatusSuccessContainer, StatusSuccess, Icons.Filled.CheckCircle)
        OrderStatus.PAID, OrderStatus.DELIVERING -> Triple(StatusInfoContainer, StatusInfo, Icons.Filled.Sync)
        OrderStatus.PENDING_PAYMENT -> Triple(StatusWarningContainer, StatusWarning, Icons.Filled.Schedule)
        OrderStatus.PAYMENT_FAILED, OrderStatus.CANCELLED -> Triple(StatusErrorContainer, StatusError, Icons.Filled.Cancel)
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Text(status.arabicLabel, style = MaterialTheme.typography.labelSmall, color = fg)
        }
    }
}

@Composable
fun EntityStatusChip(status: EntityStatus) {
    val (bg, fg, icon) = when (status) {
        EntityStatus.ACTIVE -> Triple(StatusSuccessContainer, StatusSuccess, Icons.Filled.CheckCircle)
        EntityStatus.INACTIVE -> Triple(StatusWarningContainer, StatusWarning, Icons.Filled.PauseCircle)
        EntityStatus.ARCHIVED -> Triple(StatusErrorContainer, StatusError, Icons.Filled.Archive)
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(50),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
            Text(status.arabicLabel, style = MaterialTheme.typography.labelSmall, color = fg)
        }
    }
}

@Composable
fun EmptyStatePanel(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (actionLabel != null && onAction != null) {
                Button(
                    onClick = onAction,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun SamConfirmationDialog(
    title: String,
    message: String,
    confirmLabel: String,
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = if (isDestructive) Icons.Filled.Warning else Icons.AutoMirrored.Filled.HelpOutline,
                contentDescription = null,
                tint = if (isDestructive) StatusError else MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (isDestructive) {
                    ButtonDefaults.buttonColors(containerColor = StatusError)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("dialog_confirm_button"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("dialog_cancel_button"),
            ) {
                Text("إلغاء")
            }
        },
    )
}

@Composable
fun KpiTile(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
