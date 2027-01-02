package it.studio2.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import it.studio2.data.StudyRepository
import it.studio2.ui.theme.LocalStudioColors

@Composable
fun PagePicker(cells: List<StudyRepository.HeatmapCell>, selected: Int?, onPage: (Int) -> Unit) {
    if (cells.isEmpty()) return
    val focus = LocalFocusManager.current
    val colors = LocalStudioColors.current
    var number by remember(cells.size, selected) { mutableStateOf("") }
    val page = number.toIntOrNull()?.takeIf { it in 1..cells.size }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = ((maxWidth + 4.dp) / 54.dp).toInt().coerceIn(1, 8)
        val count = cols * 3
        var start by remember(cells.size, selected, count) { mutableIntStateOf(((selected ?: 1)-1)/count*count) }
        val end = minOf(cells.size, start + count)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (cells.size > count) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(number, { number = it.filter(Char::isDigit).take(cells.size.toString().length) },
                        label = { Text("Pagina da 1 a " + cells.size) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = number.isNotEmpty() && page == null, modifier = Modifier.weight(1f))
                    Button(shape = MaterialTheme.shapes.small, enabled = page != null, onClick = {
                        focus.clearFocus()
                        if (page != null && page != selected) onPage(page)
                    }) { Text("Vai") }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = start > 0, onClick = { start -= count }) { Text("Indietro") }
                    Text((start+1).toString() + "–" + end + " / " + cells.size)
                    TextButton(enabled = end < cells.size, onClick = { start += count }) { Text("Avanti") }
                }
            }
            cells.subList(start, end).chunked(cols).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { cell ->
                        val shape = RoundedCornerShape(10.dp)
                        Column(Modifier.width(50.dp).height(54.dp).background(colors.surfaceHi, shape)
                            .then(if (cell.page == selected) Modifier.border(2.dp, colors.primary, shape) else Modifier)
                            .clickable { focus.clearFocus(); onPage(cell.page) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(cell.page.toString(), style = MaterialTheme.typography.labelLarge, color = colors.textHi)
                            cell.score?.let { score ->
                                Text("$score%", style = MaterialTheme.typography.labelSmall, color = colors.textMid)
                                Spacer(Modifier.width(32.dp).height(4.dp).background(heatmapColor(score), shape))
                            }
                        }
                    }
                }
            }
        }
    }
}
