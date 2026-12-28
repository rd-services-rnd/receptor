package app.receptor.module.sms

import android.telephony.SmsManager
import android.telephony.SubscriptionManager

internal fun findDefaultTextsSubscription(): Int? =
    SmsManager.getDefaultSmsSubscriptionId().takeIf(SubscriptionManager::isValidSubscriptionId)
