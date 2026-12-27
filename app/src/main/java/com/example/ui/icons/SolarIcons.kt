package com.example.ui.icons

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource

/**
 * Unified icon reference supporting bundled Solar Icon Set drawables alongside
 * Tempo's custom vector marks ([TempoIcons.AudioModWave], [TempoIcons.CrossfadeOverlap]).
 */
@Immutable
sealed interface TempoIconRef {
    @Immutable
    data class Res(@DrawableRes val resId: Int) : TempoIconRef

    @Immutable
    data class Vector(val imageVector: ImageVector) : TempoIconRef
}

@Composable
fun TempoIconRef.asPainter(): Painter = when (this) {
    is TempoIconRef.Res -> painterResource(resId)
    is TempoIconRef.Vector -> rememberVectorPainter(imageVector)
}
