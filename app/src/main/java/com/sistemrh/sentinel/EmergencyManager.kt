package com.sistemrh.sentinel

import android.content.Context
import android.content.Intent

object EmergencyManager {

    private const val PREFS = "sentinel_prefs"
    const val PREF_EMERGENCY_NUMBER = "emergency_number"
    const val PREF_CONTACTS = "contacts"
    const val PREF_THRESHOLD = "threshold"
    const val DEFAULT_EMERGENCY_NUMBER = "190"

    @Volatile
    private var countdownRunning = false

    @Volatile
    private var lastEscalation = 0L

    private const val ESCALATION_COOLDOWN_MS = 30000L

    fun requestEscalation(context: Context, score: Int, reason: String) {
        val now = System.currentTimeMillis()
        if (countdownRunning || now - lastEscalation < ESCALATION_COOLDOWN_MS) return
        countdownRunning = true
        lastEscalation = now
        EventLog.add("AMEAÇA CONFIRMADA ($reason, pontuação $score) — iniciando proteção")
        launchNativeRecorder(context)
        val intent = Intent(context, CountdownActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(CountdownActivity.EXTRA_SCORE, score)
            putExtra(CountdownActivity.EXTRA_REASON, reason)
        }
        context.startActivity(intent)
    }

    fun requestAlert(context: Context, score: Int, reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastEscalation < ESCALATION_COOLDOWN_MS) return
        lastEscalation = now
        EventLog.add("Sinal de perigo ($reason, pontuação $score) — gravador + SMS")
        launchNativeRecorder(context)
        MessageSender.sendEmergencySms(context, reason)
        TrackingService.start(context)
    }

    fun onPanic(context: Context, reason: String) {
        countdownRunning = false
        lastEscalation = 0L
        EventLog.add("BOTÃO DE PÂNICO acionado — proteção imediata")
        requestEscalation(context, ThreatAnalyzer.SCORE_PANIC, reason)
    }

    fun execute(context: Context, score: Int, reason: String) {
        countdownRunning = false
        dialEmergencyNumber(context)
        MessageSender.sendEmergencySms(context, reason)
        TrackingService.start(context)
    }

    fun cancel(context: Context) {
        countdownRunning = false
        EventLog.add("Acionamento cancelado pelo usuário")
    }

    private fun launchNativeRecorder(context: Context) {
        val intent = ListeningService.findRecorderIntent(context.packageManager) ?: run {
            EventLog.add("Nenhum gravador nativo encontrado no aparelho")
            return
        }
        try {
            context.startActivity(intent)
            EventLog.add("Gravador nativo iniciado")
        } catch (e: Exception) {
            EventLog.add("Falha ao abrir gravador nativo: ${e.message}")
        }
    }

    private fun dialEmergencyNumber(context: Context) {
        val number = loadEmergencyNumber(context)
        val call = Intent(Intent.ACTION_CALL, android.net.Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(call)
            EventLog.add("Discando $number automaticamente")
        } catch (e: Exception) {
            EventLog.add("Falha na discagem automática: ${e.message}")
        }
    }

    fun loadEmergencyNumber(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PREF_EMERGENCY_NUMBER, DEFAULT_EMERGENCY_NUMBER)
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_EMERGENCY_NUMBER

    fun saveEmergencyNumber(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(PREF_EMERGENCY_NUMBER, value.trim()).apply()
    }

    fun loadContacts(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PREF_CONTACTS, "") ?: ""

    fun saveContacts(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(PREF_CONTACTS, value.trim()).apply()
    }
}
