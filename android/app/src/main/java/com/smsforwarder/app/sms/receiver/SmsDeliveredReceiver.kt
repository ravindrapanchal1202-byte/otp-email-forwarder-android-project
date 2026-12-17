package com.smsforwarder.app.sms.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.smsforwarder.app.data.model.DiagnosticEvent
import com.smsforwarder.app.data.repository.DiagnosticRepository
import com.smsforwarder.app.data.repository.PreferencesRepository

class SmsDeliveredReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val destination = intent.getStringExtra(EXTRA_DESTINATION) ?: "Unknown"
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val totalParts = intent.getIntExtra(EXTRA_TOTAL_PARTS, 1)

        val prefsRepo = PreferencesRepository.getInstance(context)
        val diagRepo = DiagnosticRepository.getInstance()

        if (resultCode == Activity.RESULT_OK) {
            val statusMsg = "Delivery confirmed for part ${partIndex + 1}/$totalParts"
            diagRepo.log(
                type = DiagnosticEvent.EventType.DELIVERY_CONFIRMED,
                summary = statusMsg,
                rawSender = destination
            )
            if (partIndex + 1 == totalParts) {
                prefsRepo.updateForwardingOutcome(
                    status = "Delivered to recipient handset",
                    errorMessage = null
                )
            }
        } else {
            val statusMsg = "Delivery report: Not delivered or unsupported by recipient carrier"
            diagRepo.log(
                type = DiagnosticEvent.EventType.DELIVERY_FAILED,
                summary = statusMsg,
                rawSender = destination,
                isError = false // Note: Carrier delivery report absence is often normal, not fatal
            )
        }
    }

    companion object {
        const val EXTRA_DESTINATION = "extra_destination"
        const val EXTRA_PART_INDEX = "extra_part_index"
        const val EXTRA_TOTAL_PARTS = "extra_total_parts"
    }
}
