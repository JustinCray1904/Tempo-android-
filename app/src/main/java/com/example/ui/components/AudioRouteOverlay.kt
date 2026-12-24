package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.playback.AudioRouteEvent
import com.example.playback.AudioRouteKind
import com.example.ui.theme.LocalTempoPalette

/**
 * Root-level live audio accessory feedback:
 * - Connected: centered spring-animated floating card
 * - Disconnected: top Dynamic Island pill respecting `statusBarsPadding()`
 */
@Composable
fun AudioRouteOverlay(
    event: AudioRouteEvent?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val connectedEvent = event as? AudioRouteEvent.Connected
    val disconnectedEvent = event as? AudioRouteEvent.Disconnected

    Box(modifier = modifier.fillMaxSize()) {
        // Disconnected: Dynamic Island top pill
        AnimatedVisibility(
            visible = disconnectedEvent != null,
            enter = slideInVertically(
                initialOffsetY = { -it },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            ) + fadeIn(tween(160)),
            exit = slideOutVertically(
                targetOffsetY = { -it },
                animationSpec = tween(180)
            ) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 10.dp, start = 16.dp, end = 16.dp)
        ) {
            disconnectedEvent?.let { ev ->
                val icon = when (ev.kind) {
                    AudioRouteKind.BLUETOOTH -> Icons.Rounded.BluetoothDisabled
                    AudioRouteKind.WIRED, AudioRouteKind.USB -> Icons.Rounded.HeadsetOff
                }
                val message = if (ev.playbackPaused) {
                    "${ev.deviceName} disconnected • Paused"
                } else {
                    "${ev.deviceName} disconnected"
                }
                Surface(
                    shape = CircleShape,
                    color = Color(0xEE101218),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .clip(CircleShape)
                        .clickable { onDismiss() }
                        .testTag("audio_route_disconnected_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = "Audio device disconnected",
                            tint = Color(0xFFFF8A80),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = message,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Connected: Centered spring card
        AnimatedVisibility(
            visible = connectedEvent != null,
            enter = scaleIn(
                initialScale = 0.82f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(tween(180)),
            exit = scaleOut(
                targetScale = 0.9f,
                animationSpec = tween(160)
            ) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp)
        ) {
            connectedEvent?.let { ev ->
                val icon = when (ev.kind) {
                    AudioRouteKind.BLUETOOTH -> Icons.Rounded.BluetoothConnected
                    AudioRouteKind.WIRED -> Icons.Rounded.Headphones
                    AudioRouteKind.USB -> Icons.Rounded.Usb
                }
                val subtitle = when (ev.kind) {
                    AudioRouteKind.BLUETOOTH -> "Bluetooth Audio Connected"
                    AudioRouteKind.WIRED -> "Wired Audio Connected"
                    AudioRouteKind.USB -> "USB Audio Connected"
                }
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = if (palette.isLight) Color(0xF5FFFFFF) else Color(0xEB101218),
                    border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.50f)),
                    shadowElevation = 20.dp,
                    modifier = Modifier
                        .widthIn(min = 210.dp, max = 300.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .clickable { onDismiss() }
                        .testTag("audio_route_connected_card")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(palette.primary.copy(alpha = 0.20f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = subtitle,
                                tint = palette.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = ev.deviceName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
