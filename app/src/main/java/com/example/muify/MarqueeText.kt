package com.example.muify

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

private val loopSpacing = MarqueeSpacing(144.dp)

@Composable
internal fun MarqueeText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    restingLines: Int = 1
) {
    val velocity = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 22.dp else (-22).dp
    val style = LocalTextStyle.current.merge(fontSize = fontSize, fontWeight = fontWeight, lineHeight = lineHeight)
    val scrollingText: @Composable () -> Unit = {
        Text(
            text = text,
            modifier = Modifier.basicMarquee(
                iterations = Int.MAX_VALUE,
                initialDelayMillis = 0,
                repeatDelayMillis = 0,
                spacing = loopSpacing,
                velocity = velocity
            ),
            color = color,
            style = style,
            softWrap = false,
            maxLines = 1,
            overflow = TextOverflow.Clip
        )
    }

    if (restingLines == 1) {
        scrollingText()
    } else {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        BoxWithConstraints {
            val width = constraints.maxWidth
            val restingLayout = remember(measurer, text, style, width, restingLines) {
                measurer.measure(
                    text = text,
                    style = style,
                    maxLines = restingLines,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = width)
                )
            }
            if (restingLayout.hasVisualOverflow || restingLayout.isLineEllipsized(restingLayout.lineCount - 1)) {
                Box(Modifier.heightIn(min = with(density) { restingLayout.size.height.toDp() }),
                    contentAlignment = Alignment.CenterStart) {
                    scrollingText()
                }
            } else {
                Text(text, color = color, style = style, maxLines = restingLines, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
