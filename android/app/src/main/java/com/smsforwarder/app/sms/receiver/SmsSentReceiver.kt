package com.smsforwarder.app.sms.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import com.smsforwarder.app.data.model.DiagnosticEvent
import com.smsforwarder.app.data.repository.DiagnosticRepository
import com.smsforwarder.app.data.repository.PreferencesRepository

class SmsSentReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val destination = intent.getStringExtra(EXTRA_DESTINATION) ?: "Unknown"
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val totalParts = intent.getIntExtra(EXTRA_TOTAL_PARTS, 1)

        val prefsRepo = PreferencesRepository.getInstance(context)
        val diagRepo = DiagnosticRepository.getInstance()

        val resultCode = resultCode
        when (resultCode) {
            Activity.RESULT_OK -> {
                val statusMsg = "Sent part ${partIndex + 1}/$totalParts successfully"
                diagRepo.log(
                    type = DiagnosticEvent.EventType.SENT_SUCCESS,
                    summary = statusMsg,
                    rawSender = destination
                )
                if (partIndex + 1 == totalParts) {
                    prefsRepo.updateForwardingOutcome(
                        status = "Message transmitted to cellular carrier",
                        errorMessage = null
                    )
                }
            }
            SmsManager.RESULT_ERROR_GENERIC_FAILURE -> {
                recordFailure(prefsRepo, diagRepo, destination, "Generic failure (insufficient balance or carrier block)")
            }
            SmsManager.RESULT_ERROR_NO_SERVICE -> {
                recordFailure(prefsRepo, diagRepo, destination, "No cellular service available")
            }
            SmsManager.RESULT_ERROR_NULL_PDU -> {
                recordFailure(prefsRepo, diagRepo, destination, "Null PDU error")
            }
            SmsManager.RESULT_ERROR_RADIO_OFF -> {
                recordFailure(prefsRepo, diagRepo, destination, "Cellular radio turned off (Airplane mode)")
            }
            else -> {
                recordFailure(prefsRepo, diagRepo, destination, "Unknown transmission error code: $resultCode")
            }
        }
    }

    private fun recordFailure(
        prefsRepo: PreferencesRepository,
        diagRepo: DiagnosticRepository,
        destination: String,
        reason: String
    ) {
        val errorMsg = "Carrier transmission failed: $reason"
        diagRepo.log(
            type = DiagnosticEvent.EventType.SENT_FAILURE,
            summary = errorMsg,
            rawSender = destination,
            isError = true
        )
        prefsRepo.updateForwardingOutcome(
            status = "Transmission Failed",
            errorMessage = errorMsg
        )
    }

    companion object {
        const val EXTRA_DESTINATION = "extra_destination"
        const val EXTRA_PART_INDEX = "extra_part_index"
        const val EXTRA_TOTAL_PARTS = "extra_total_parts"
        const val EXTRA_TIMESTAMP = "extra_timestamp"
    }
}
