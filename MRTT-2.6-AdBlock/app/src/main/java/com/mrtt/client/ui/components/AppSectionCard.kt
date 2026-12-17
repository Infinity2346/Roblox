package com.mrtt.client.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp

@Composable
internal fun Modifier.mrttGlass(shape: Shape, selected: Boolean = false): Modifier {
    val colors = MaterialTheme.colorScheme
    val light = colors.background.luminance() > 0.5f
    val ink = if (selected) colors.onSurface else if (light) Color.Black else Color.White
    val fill = when {
        selected -> colors.onSurface.copy(alpha = if (light) .14f else .17f) to
            colors.onSurface.copy(alpha = if (light) .08f else .10f)
        light -> Color.White.copy(alpha = .80f) to Color(0xFFF8F8FA).copy(alpha = .63f)
        else -> Color.White.copy(alpha = .059f) to Color.White.copy(alpha = .035f)
    }
    return background(Brush.verticalGradient(listOf(fill.first, fill.second)), shape)
        .border(.75.dp, Brush.verticalGradient(listOf(
            ink.copy(alpha = if (selected) .35f else if (light) .078f else .118f),
            ink.copy(alpha = if (selected) .20f else if (light) .047f else .055f),
        )), shape)
}

@Composable
private fun appSectionCardColor(): Color {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.22f
    return if (isDark) {
        lerp(colors.surface, colors.surfaceVariant, 0.10f)
    } else {
        lerp(colors.surface, colors.surfaceVariant, 0.28f)
    }
}

@Composable
private fun appSectionCardBorderColor(): Color {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.22f
    return if (isDark) {
        colors.outlineVariant.copy(alpha = 0.26f)
    } else {
        colors.outlineVariant.copy(alpha = 0.24f)
    }
}

@Composable
fun AppSectionCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(16.dp),
    border: BorderStroke? = null,
    color: Color? = null,
    shadowElevation: Dp? = null,
    tonalElevation: Dp? = null,
    shape: Shape = RoundedCornerShape(28.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val glass = color == null && border == null
    Surface(
        shape = shape,
        color = if (glass) Color.Transparent else color ?: appSectionCardColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (glass) null else border ?: BorderStroke(1.dp, appSectionCardBorderColor()),
        shadowElevation = shadowElevation ?: 0.dp,
        tonalElevation = tonalElevation ?: 0.dp,
        modifier = modifier.fillMaxWidth().then(if (glass) Modifier.mrttGlass(shape) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = verticalArrangement,
            content = content
        )
    }
}
