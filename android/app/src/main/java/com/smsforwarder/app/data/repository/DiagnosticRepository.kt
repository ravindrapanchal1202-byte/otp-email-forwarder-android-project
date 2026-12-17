package com.smsforwarder.app.data.repository

import com.smsforwarder.app.data.model.DiagnosticEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * In-memory operational event buffer.
 * Bounded to 50 items.
 * Strictly avoids logging SMS message bodies or sensitive personal data.
 */
class DiagnosticRepository private constructor() {

    private val eventQueue = ConcurrentLinkedDeque<DiagnosticEvent>()
    private val _eventsFlow = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val eventsFlow: StateFlow<List<DiagnosticEvent>> = _eventsFlow.asStateFlow()

    fun log(
        type: DiagnosticEvent.EventType,
        summary: String,
        rawSender: String? = null,
        isError: Boolean = false
    ) {
        val event = DiagnosticEvent(
            eventType = type,
            summary = summary,
            maskedSender = DiagnosticEvent.maskPhoneNumber(rawSender),
            isError = isError
        )
        eventQueue.addFirst(event)
        while (eventQueue.size > MAX_EVENTS) {
            eventQueue.pollLast()
        }
        _eventsFlow.value = eventQueue.toList()
    }

    fun getRecentEvents(): List<DiagnosticEvent> {
        return eventQueue.toList()
    }

    fun clear() {
        eventQueue.clear()
        _eventsFlow.value = emptyList()
    }

    companion object {
        private const val MAX_EVENTS = 50

        @Volatile
        private var instance: DiagnosticRepository? = null

        fun getInstance(): DiagnosticRepository {
            return instance ?: synchronized(this) {
                instance ?: DiagnosticRepository().also { instance = it }
            }
        }
    }
}
