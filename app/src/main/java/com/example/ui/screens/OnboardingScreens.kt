package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import com.example.ui.components.TempoAppBackdrop
import com.example.ui.icons.TempoIcons
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoBadgeStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Animated Tempo launch splash screen respecting the user's active theme & accent color.
 */
@Composable
fun TempoSplashScreen(
    onFinished: () -> Unit
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current

    val logoScale = remember { Animatable(0.72f) }
    val logoAlpha = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }

    val pulseTransition = rememberInfiniteTransition(label = "splash_pulse")
    val ringPulse by pulseTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ring_pulse"
    )
    val barPhase by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bar_phase"
    )

    LaunchedEffect(Unit) {
        launch {
            logoAlpha.animateTo(1f, tween(if (motion.performanceModeEnabled) 180 else 420))
        }
        launch {
            logoScale.animateTo(
                targetValue = 1f,
                animationSpec = if (motion.performanceModeEnabled) tween(180)
                else spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
            )
        }
        delay(if (motion.performanceModeEnabled) 120L else 280L)
        textAlpha.animateTo(1f, tween(if (motion.performanceModeEnabled) 160 else 360))
        delay(if (motion.performanceModeEnabled) 420L else 850L)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("tempo_splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        TempoAppBackdrop(modifier = Modifier.fillMaxSize())

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(164.dp),
                contentAlignment = Alignment.Center
            ) {
                // Radiating soft ring glow
                Box(
                    modifier = Modifier
                        .size((138f * if (motion.performanceModeEnabled) 1f else ringPulse).dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(palette.primary.copy(alpha = 0.28f), Color.Transparent)
                            )
                        )
                )

                // Frosted glass emblem tile
                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .graphicsLayer {
                            scaleX = logoScale.value
                            scaleY = logoScale.value
                            alpha = logoAlpha.value
                        }
                        .clip(RoundedCornerShape(28.dp))
                        .background(palette.cardSurfaceBrush(accentTint = palette.primary))
                        .border(1.5.dp, palette.cardBorderBrush(palette.primary), RoundedCornerShape(28.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    // Animated 5-bar waveform icon inside the emblem
                    Canvas(modifier = Modifier.size(44.dp)) {
                        val barCount = 5
                        val gap = size.width * 0.08f
                        val barW = (size.width - gap * (barCount - 1)) / barCount
                        val baseHeights = floatArrayOf(0.36f, 0.72f, 0.96f, 0.64f, 0.42f)
                        for (i in 0 until barCount) {
                            val mod = if (motion.performanceModeEnabled) 1f
                            else (0.76f + 0.24f * kotlin.math.sin(barPhase + i * 0.95f))
                            val h = (size.height * baseHeights[i] * mod).coerceIn(size.height * 0.2f, size.height)
                            drawRoundRect(
                                brush = Brush.verticalGradient(listOf(palette.primaryHighlight, palette.primary)),
                                topLeft = Offset(i * (barW + gap), (size.height - h) / 2f),
                                size = Size(barW, h),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer { alpha = textAlpha.value }
            ) {
                Text(
                    text = "Tempo",
                    style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.inkPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "OFFLINE HI-FI STUDIO",
                    style = MonoBadgeStyle,
                    color = palette.primary
                )
            }
        }
    }
}

private data class OnboardingSlide(
    val badge: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val highlight: String
)

/**
 * First-startup interactive onboarding tutorial with live theme & accent color
 * customization on the final slide.
 */
@Composable
fun TempoOnboardingScreen(
    themeMode: TempoThemeMode,
    accentColor: TempoAccentColor,
    onSelectTheme: (TempoThemeMode) -> Unit,
    onSelectAccent: (TempoAccentColor) -> Unit,
    onFinish: () -> Unit
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val slides = remember {
        listOf(
            OnboardingSlide(
                badge = "OFFLINE FIRST",
                title = "Your Music, Ready Now",
                description = "A built-in test track (\"Gone\" by Juice WRLD) is already loaded so you can press Play immediately. Scan your device or import any folder with zero ads.",
                icon = Icons.Rounded.LibraryMusic,
                highlight = "Test track included"
            ),
            OnboardingSlide(
                badge = "DUAL-DECK ENGINE",
                title = "Crossfade & Gapless Flow",
                description = "Blend back-to-back songs with smooth equal-power crossfade (2–12s) or listen with zero silence in Gapless mode, powered by native Media3.",
                icon = TempoIcons.CrossfadeOverlap,
                highlight = "Equal-power 2–12s blend"
            ),
            OnboardingSlide(
                badge = "LIVE AUDIO DSP",
                title = "Studio Audio Mod",
                description = "Tap Audio Mod for Slowed + Reverb, Daycore, Bass Boost, Lo-fi & more — plus save or share your own .tempmod presets with clean Tape Mode resampling.",
                icon = Icons.Rounded.GraphicEq,
                highlight = "11 built-in presets"
            ),
            OnboardingSlide(
                badge = "PERSONALIZE",
                title = "Make Tempo Yours",
                description = "Switch between Dark, Light, or Apple Liquid Glass and pick your signature accent color below anytime — and watch local videos with clean bypassed audio.",
                icon = Icons.Rounded.Palette,
                highlight = "Live preview"
            )
        )
    }

    val pagerState = rememberPagerState(pageCount = { slides.size })
    val isLastPage = pagerState.currentPage == slides.lastIndex

    Box(modifier = Modifier.fillMaxSize().testTag("tempo_onboarding_screen")) {
        TempoAppBackdrop(modifier = Modifier.fillMaxSize())

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .align(Alignment.Center)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: brand label + Skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = palette.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Tempo",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.inkPrimary
                    )
                }
                TextButton(
                    onClick = {
                        motion.tick(haptics)
                        onFinish()
                    },
                    modifier = Modifier.testTag("onboarding_skip_button")
                ) {
                    Text(
                        text = if (isLastPage) "Done" else "Skip",
                        color = palette.inkSecondary
                    )
                }
            }

            // Pager slides
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { page ->
                val slide = slides[page]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    // Glass hero icon card
                    Box(
                        modifier = Modifier
                            .size(116.dp)
                            .clip(RoundedCornerShape(32.dp))
                            .background(palette.cardSurfaceBrush(accentTint = palette.primary))
                            .border(1.5.dp, palette.cardBorderBrush(palette.primary), RoundedCornerShape(32.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = slide.icon,
                            contentDescription = slide.title,
                            tint = palette.primary,
                            modifier = Modifier.size(50.dp)
                        )
                    }

                    Spacer(Modifier.height(22.dp))

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = palette.primaryContainer,
                        border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = slide.badge,
                            style = MonoBadgeStyle,
                            color = palette.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Text(
                        text = slide.title,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.inkPrimary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = slide.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )

                    // Live interactive theme & accent selector on the final slide
                    if (page == slides.lastIndex) {
                        Spacer(Modifier.height(22.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(palette.cardSurfaceBrush())
                                .border(1.dp, palette.cardBorderBrush(), RoundedCornerShape(20.dp))
                                .padding(14.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TempoThemeMode.entries.chunked(2).forEach { pair ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            pair.forEach { mode ->
                                                val selected = themeMode == mode
                                                Surface(
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = if (selected) palette.primaryContainer else palette.surfaceHigh.copy(alpha = 0.35f),
                                                    border = BorderStroke(
                                                        width = if (selected) 1.5.dp else 1.dp,
                                                        color = if (selected) palette.primary else palette.border
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .clickable {
                                                            motion.tick(haptics)
                                                            onSelectTheme(mode)
                                                        }
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Text(
                                                            text = when (mode) {
                                                                TempoThemeMode.LIGHT -> "Light"
                                                                TempoThemeMode.DARK -> "Dark"
                                                                TempoThemeMode.SYSTEM -> "System"
                                                                TempoThemeMode.LIQUID_GLASS -> "Glass"
                                                            },
                                                            style = MaterialTheme.typography.labelLarge.copy(
                                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                                            ),
                                                            color = if (selected) palette.primary else palette.inkPrimary
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    TempoAccentColor.entries.forEach { option ->
                                        val swatch = Color(
                                            if (palette.isLight) option.lightPrimaryHex
                                            else option.darkPrimaryHex
                                        )
                                        val selected = accentColor == option
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable {
                                                    motion.tick(haptics)
                                                    onSelectAccent(option)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(if (selected) 34.dp else 28.dp)
                                                    .clip(CircleShape)
                                                    .border(
                                                        width = if (selected) 2.dp else 0.dp,
                                                        color = if (selected) palette.inkPrimary else Color.Transparent,
                                                        shape = CircleShape
                                                    )
                                                    .padding(if (selected) 2.5.dp else 0.dp)
                                                    .clip(CircleShape)
                                                    .background(swatch),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (selected) {
                                                    Icon(
                                                        Icons.Rounded.Check,
                                                        contentDescription = "${option.label} selected",
                                                        tint = if (palette.isLight) Color.White else Color(option.darkOnPrimaryHex),
                                                        modifier = Modifier.size(14.dp)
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
            }

            // Animated page indicator dots
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 16.dp)
            ) {
                repeat(slides.size) { idx ->
                    val active = pagerState.currentPage == idx
                    val dotW by animateDpAsState(
                        targetValue = if (active) 24.dp else 8.dp,
                        animationSpec = motion.pillSpec(),
                        label = "onboard_dot"
                    )
                    Box(
                        modifier = Modifier
                            .height(8.dp)
                            .width(dotW)
                            .clip(CircleShape)
                            .background(if (active) palette.primary else palette.inkMuted.copy(alpha = 0.4f))
                    )
                }
            }

            // Primary CTA button
            Button(
                onClick = {
                    motion.confirm(haptics)
                    if (isLastPage) {
                        onFinish()
                    } else {
                        scope.launch {
                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                        }
                    }
                },
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary,
                    contentColor = palette.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("onboarding_next_button")
            ) {
                AnimatedContent(
                    targetState = isLastPage,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "onboard_cta"
                ) { last ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (last) "Start Listening" else "Next",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = if (last) Icons.Rounded.PlayArrow else Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
