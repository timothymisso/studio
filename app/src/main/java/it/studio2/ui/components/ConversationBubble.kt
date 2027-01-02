package it.studio2.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import it.studio2.ui.theme.LocalStudioColors

@Composable
internal fun ConversationBubble(
    author: String,
    fromStudent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalStudioColors.current
    val alignment = if (fromStudent) Alignment.End else Alignment.Start
    val shape = if (fromStudent) RoundedCornerShape(16.dp, 5.dp, 16.dp, 16.dp)
                else RoundedCornerShape(5.dp, 16.dp, 16.dp, 16.dp)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.align(if (fromStudent) Alignment.TopEnd else Alignment.TopStart)
                .widthIn(max = minOf(maxWidth * 0.88f, 500.dp))
                .semantics(mergeDescendants = true) {},
            horizontalAlignment = alignment,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(author, modifier = Modifier.padding(horizontal = 3.dp),
                color = if (fromStudent) colors.textMid else colors.primaryDim,
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Surface(
                shape = shape,
                color = if (fromStudent) colors.primary else colors.surface,
                contentColor = if (fromStudent) colors.onAccent else colors.textHi,
                border = if (fromStudent) null else BorderStroke(1.dp, colors.line),
            ) {
                Column(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
internal fun ConversationText(text: String, fromStudent: Boolean) {
    val colors = LocalStudioColors.current
    val paragraphs = remember(text) { text.trim().split(Regex("\\n\\s*\\n")) }
    paragraphs.forEach { paragraph ->
        val quoted = !fromStudent && paragraph.startsWith("«") && paragraph.endsWith("»")
        val inset = if (quoted) Modifier.drawBehind {
            val width = 3.dp.toPx()
            val x = if (layoutDirection == LayoutDirection.Ltr) width / 2 else size.width - width / 2
            drawLine(colors.primary, Offset(x, 0f), Offset(x, size.height), width)
        }.padding(start = 12.dp) else Modifier
        Text(paragraph, modifier = inset,
            color = if (quoted) colors.textMid else androidx.compose.material3.LocalContentColor.current,
            style = MaterialTheme.typography.bodyLarge)
    }
}
