package com.sistemrh.sentinel

import android.telephony.SmsManager
import android.content.Context

object MessageSender {

    fun sendEmergencySms(context: Context, reason: String) {
        val raw = EmergencyManager.loadContacts(context)
        if (raw.isBlank()) {
            EventLog.add("Nenhum contato de confiança configurado — SMS não enviado")
            return
        }
        val position = LocationProvider.lastKnown(context)
        val locationLink = position?.let {
            " http://maps.google.com/?q=${it.first},${it.second}"
        } ?: " (localização indisponível)"
        val message = "SENTINEL: sinal de perigo ($reason). Minha localização:$locationLink"
        val manager = if (android.os.Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        } ?: run {
            EventLog.add("SMS indisponível neste aparelho")
            return
        }
        for (number in raw.split(";", ",").map { it.trim() }.filter { it.isNotEmpty() }) {
            try {
                manager.sendTextMessage(number, null, message, null, null)
                EventLog.add("SMS de emergência enviado para $number")
            } catch (e: Exception) {
                EventLog.add("Falha ao enviar SMS para $number: ${e.message}")
            }
        }
    }

    fun sendLocationUpdate(context: Context) {
        val raw = EmergencyManager.loadContacts(context)
        if (raw.isBlank()) return
        val position = LocationProvider.lastKnown(context) ?: return
        val message = "SENTINEL: rastreamento ativo. Localização: " +
            "http://maps.google.com/?q=${position.first},${position.second}"
        val manager = if (android.os.Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        } ?: return
        for (number in raw.split(";", ",").map { it.trim() }.filter { it.isNotEmpty() }) {
            try {
                manager.sendTextMessage(number, null, message, null, null)
            } catch (_: Exception) {
            }
        }
    }
}
