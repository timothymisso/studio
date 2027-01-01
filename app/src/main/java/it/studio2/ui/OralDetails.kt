package it.studio2.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Column
import it.studio2.ai.Chat

@Composable
fun OralDetails(result: Chat.Evaluation) {
    Column {
        if (result.expression.isNotBlank()) Text("Esposizione · " + result.expression)
        for (item in result.incomplete) Text("Incompleto · $item")
        for (item in result.conflicts) Text("Discordanza da verificare · $item")
    }
}
