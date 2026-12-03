package com.sistemrh.sentinel

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow

object EventLog {

    private val logLines = ArrayDeque<String>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    val flow = MutableStateFlow<List<String>>(emptyList())

    fun add(message: String) {
        synchronized(logLines) {
            logLines.addFirst("${timeFmt.format(Date())}  $message")
            while (logLines.size > 20) logLines.removeLast()
            flow.value = logLines.toList()
        }
    }
}
