package com.ironlog.app.services.location

import androidx.core.net.toUri
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.ironlog.app.MainActivity
import com.ironlog.app.domain.cardio.CardioCommandType

object CardioNotificationActions {
    const val SESSION_UID = "cardio_session_uid"
    const val CONFIRM_DISCARD = "cardio_confirm_discard"
    const val COMMAND = "cardio_command"
    fun open(context: Context, uid: String, confirmDiscard: Boolean = false): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java)
            .setData("ironlog://cardio/${Uri.encode(uid)}/${if (confirmDiscard) "discard" else "open"}".toUri())
            .putExtra(SESSION_UID, uid).putExtra(CONFIRM_DISCARD, confirmDiscard)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun command(context: Context, uid: String, type: CardioCommandType): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, CardioNotificationActionReceiver::class.java)
            .setData("ironlog://cardio/${Uri.encode(uid)}/${type.name}".toUri())
            .putExtra(SESSION_UID, uid).putExtra(COMMAND, type.name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

/** Never starts a service: stale notification intents have no authority to recreate ownership. */
class CardioNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val uid = intent.getStringExtra(CardioNotificationActions.SESSION_UID) ?: return
        val type = runCatching { CardioCommandType.valueOf(intent.getStringExtra(CardioNotificationActions.COMMAND).orEmpty()) }.getOrNull() ?: return
        if (type in setOf(CardioCommandType.PAUSE, CardioCommandType.RESUME, CardioCommandType.FINISH)) {
            CardioRecordingService.sendAction(context, uid, type)
        }
    }
}
