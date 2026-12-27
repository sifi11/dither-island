package dev.sifi11.materialisland.service

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.os.bundleOf
import dev.sifi11.materialisland.island.*

/**
 * Does what the island asks for on the phone itself. Between [start] and [stop] it also reports, through
 * [onControls], when the quick controls change outside the island.
 */
internal class PhoneEffects(private val context: Context, private val onControls: (QuickControls) -> Unit) : IslandEffects {
    private val controls: QuickControlsController = QuickControlsController(context) { onControls(readControls()) }

    fun start() = controls.start()
    fun stop() = controls.stop()

    override fun openNotification(event: IslandEvent.Notification) = send(event.contentIntent, "open notification")

    override fun runNotificationAction(action: NotificationAction) = send(action.intent, "run notification action")

    override fun openProgress(progress: LiveProgress) = send(progress.contentIntent, "open the download's app")

    private fun send(intent: PendingIntent?, what: String) {
        if (intent == null) return
        runCatching { PendingIntents.sendAllowingBackgroundStart(intent) }.onFailure { Log.w(TAG, "Couldn't $what", it) }
    }

    override fun sendReply(event: IslandEvent.Notification, text: String) {
        val reply = event.reply ?: return
        val fillIn = Intent()
        RemoteInput.addResultsToIntent(arrayOf(reply.remoteInput), fillIn, bundleOf(reply.remoteInput.resultKey to text))
        runCatching { reply.intent.send(context, 0, fillIn) }.onFailure { Log.w(TAG, "Couldn't send the reply", it) }
    }

    override fun media(command: MediaCommand) = IslandBus.sendMediaCommand(command)

    override fun launchShortcut(shortcut: Shortcut) {
        context.packageManager.getLaunchIntentForPackage(shortcut.packageName)?.let { start(it, "launch ${shortcut.packageName}") }
    }

    override fun readControls(): QuickControls = controls.read()
    override fun setVolume(fraction: Float) = controls.setVolume(fraction)
    override fun setBrightness(fraction: Float) = controls.setBrightness(fraction)
    override fun setTorch(on: Boolean, level: Float) = controls.setTorch(on, level)

    override fun requestBrightnessAccess() = start(
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")), "open the brightness permission page",
    )

    private fun start(intent: Intent, what: String) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Log.w(TAG, "Couldn't $what", it) }
    }

    private companion object { const val TAG = "PhoneEffects" }
}
