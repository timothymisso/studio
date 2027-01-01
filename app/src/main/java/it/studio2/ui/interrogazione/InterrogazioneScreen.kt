package it.studio2.ui.interrogazione

import androidx.compose.runtime.Composable
import it.studio2.ui.AppViewModel

/**
 * Tab Interrogazione — Esame Simulato.
 * (La banca domande è stata rimossa: resta solo l'esame simulato, come richiesto.)
 */
@Composable
fun InterrogazioneScreen(vm: AppViewModel) {
    ExamSimulatorScreen(vm)
}
