package com.sistemrh.sentinel

import android.content.Context

object ThreatAnalyzer {

    const val SCORE_CALL = 70
    const val SCORE_ALERT = 40
    const val SCORE_PANIC = 100

    private val KEYWORDS = listOf(
        "socorro",
        "me ajuda",
        "me ajude",
        "ajuda",
        "polícia",
        "policia",
        "assalto",
        "assaltando",
        "me solta",
        "me larga",
        "larga de mim",
        "me deixa",
        "não me mata",
        "nao me mata",
        "vai me matar",
        "me mata",
        "não bate",
        "nao bate",
        "para",
        "pare",
        "estupro",
        "me soltam",
        "perigo",
        "tira a mão",
        "me deixam"
    )

    private val SEVERE = listOf(
        "socorro", "me ajuda", "me ajude", "polícia", "policia", "assalto",
        "assaltando", "me solta", "me larga", "larga de mim", "não me mata",
        "nao me mata", "vai me matar", "me mata", "estupro", "perigo"
    )

    fun scoreFromText(text: String?): Int {
        if (text.isNullOrBlank()) return 0
        val normalized = text.lowercase()
        var score = 0
        for (keyword in KEYWORDS) {
            if (normalized.contains(keyword)) {
                score += if (keyword in SEVERE) 40 else 20
            }
        }
        return score.coerceAtMost(100)
    }

    fun isScream(rms: Int, threshold: Int): Boolean =
        rms >= threshold * 3 && rms >= 1200

    fun escalate(context: Context, score: Int, reason: String) {
        when {
            score >= SCORE_CALL -> EmergencyManager.requestEscalation(context, score, reason)
            score >= SCORE_ALERT -> EmergencyManager.requestAlert(context, score, reason)
            else -> EventLog.add("Sinal fraco (pontuação $score) — sem acionamento")
        }
    }
}
