package it.studio2.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import it.studio2.ui.theme.LocalStudioColors

/**
 * Colori condivisi per heatmap e punteggi — unica fonte di verità per tutta l'app.
 * Sostituisce le copie private duplicate (heatmapColor ×3, scoreColor ×2) che
 * stavano in StudyScreen, ExamSimulatorScreen e InsegnanteScreen.
 *
 * Soglie heatmap allineate alla legenda della web app (parità heatmapClass):
 * >=90 verde, >=80 teal, >=70 lime, >=40 arancio, altrimenti rosso.
 */

/** Colore della cella heatmap in base al punteggio (null = non studiata). */
@Composable
fun heatmapColor(score: Int?): Color = when {
    score == null -> LocalStudioColors.current.surfaceXl
    score >= 90 -> LocalStudioColors.current.success
    score >= 80 -> LocalStudioColors.current.teal
    score >= 70 -> LocalStudioColors.current.lime
    score >= 40 -> LocalStudioColors.current.orange
    else -> LocalStudioColors.current.error
}

/** Colore di un punteggio (verde/ambra/rosso) per score card e riepiloghi. */
@Composable
fun scoreColor(score: Int): Color = when {
    score >= 80 -> LocalStudioColors.current.success
    score >= 50 -> LocalStudioColors.current.warning
    else -> LocalStudioColors.current.error
}
