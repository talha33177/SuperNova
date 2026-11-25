package com.supernova.assistant.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SmsManager
import android.telephony.SubscriptionManager

/** Sends SMS texts: "text Karim I'm late" and "send my location to Ammu". */
object Sms {
    fun canSend(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    /**
     * Sends [text] to [number] from the SIM Nova remembers for [contact] (the one you call them
     * on), else the phone's default SMS SIM, else SIM 1. True if Android accepted it.
     */
    @SuppressLint("MissingPermission") // canSend() is checked first; READ_PHONE_STATE is granted in Setup
    fun send(context: Context, contact: String, number: String, text: String): Boolean {
        if (!canSend(context)) return false
        val subscriptions = context.getSystemService(SubscriptionManager::class.java)
        val remembered = PhoneSimMemory(context).simFor(contact)?.let { sim ->
            runCatching { subscriptions.getActiveSubscriptionInfoForSimSlotIndex(sim - 1)?.subscriptionId }.getOrNull()
        }
        val subscription = remembered
            ?: SubscriptionManager.getDefaultSmsSubscriptionId().takeIf { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
            ?: runCatching { subscriptions.getActiveSubscriptionInfoForSimSlotIndex(0)?.subscriptionId }.getOrNull()
        return runCatching {
            val manager = context.getSystemService(SmsManager::class.java).let { base ->
                subscription?.let { base.createForSubscriptionId(it) } ?: base
            }
            manager.sendMultipartTextMessage(number, null, manager.divideMessage(text), null, null)
        }.onFailure { EventLog.add("SMS", "Couldn't send: ${it.message}") }.isSuccess
    }
}
