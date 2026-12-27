package dev.sifi11.materialisland.service

import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dev.sifi11.materialisland.island.IslandEvent
import dev.sifi11.materialisland.island.RingerMode

/**
 * Turns what happens to the phone itself (charging, battery level, ringer mode, Bluetooth, unlocking) into
 * island events, between [start] and [stop]. Only real changes are posted: not the state Android reports on
 * registering, nor repeats.
 */
internal class PhoneEvents(private val context: Context, private val post: (IslandEvent) -> Unit) {
    private val lowBattery = LowBatteryWarning()
    private var lastRinger: RingerMode? = null
    /** address -> (connected, time) of the last event for each device. */
    private val lastBluetooth = HashMap<String, Pair<Boolean, Long>>()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> post(IslandEvent.Charging(true, batteryLevel()))
                Intent.ACTION_POWER_DISCONNECTED -> post(IslandEvent.Charging(false, batteryLevel()))
                Intent.ACTION_USER_PRESENT -> post(IslandEvent.Unlocked())
                BluetoothDevice.ACTION_ACL_CONNECTED -> onBluetooth(intent, connected = true)
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> onBluetooth(intent, connected = false)
                // Both are sticky: the first delivery is the current state, not a change.
                Intent.ACTION_BATTERY_CHANGED -> onBattery(intent, initial = isInitialStickyBroadcast)
                AudioManager.RINGER_MODE_CHANGED_ACTION ->
                    onRinger(intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1), initial = isInitialStickyBroadcast)
            }
        }
    }

    fun start() {
        val filter = IntentFilter().apply {
            listOf(
                Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED, Intent.ACTION_USER_PRESENT,
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED,
                Intent.ACTION_BATTERY_CHANGED, AudioManager.RINGER_MODE_CHANGED_ACTION,
            ).forEach(::addAction)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    fun stop() {
        runCatching { context.unregisterReceiver(receiver) }
    }

    private fun batteryLevel(): Int =
        context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)

    private fun onBattery(intent: Intent, initial: Boolean) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val percent = level * 100 / scale
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (lowBattery.isDue(percent, quiet = initial || plugged)) post(IslandEvent.LowBattery(percent))
    }

    private fun onRinger(value: Int, initial: Boolean) {
        val mode = when (value) {
            AudioManager.RINGER_MODE_NORMAL -> RingerMode.Ring
            AudioManager.RINGER_MODE_VIBRATE -> RingerMode.Vibrate
            AudioManager.RINGER_MODE_SILENT -> RingerMode.Silent
            else -> return
        }
        val previous = lastRinger
        lastRinger = mode
        if (!initial && previous != null && previous != mode) post(IslandEvent.Ringer(mode))
    }

    private fun onBluetooth(intent: Intent, connected: Boolean) {
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        val now = SystemClock.elapsedRealtime()
        val last = lastBluetooth[device.address]
        if (last != null && last.first == connected && now - last.second < 10_000) return

        val event = try {
            // Only paired devices: unpaired BLE gadgets connect and drop constantly.
            if (device.bondState != BluetoothDevice.BOND_BONDED) return
            val isAudio = device.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO
            IslandEvent.Bluetooth(connected, device.alias ?: device.name ?: "Bluetooth device", isAudio)
        } catch (e: SecurityException) {
            // BLUETOOTH_CONNECT not granted: still announce it, just without the name.
            IslandEvent.Bluetooth(connected, "Bluetooth device", isAudioDevice = false)
        }
        lastBluetooth[device.address] = connected to now
        post(event)
    }
}

/** Says when to warn: once each time the battery drops past one of [Levels]. */
internal class LowBatteryWarning {
    private var last: Int? = null

    /** Takes the battery's level now. When [quiet] (charging, or not a change) it is noted but never warned about. */
    fun isDue(percent: Int, quiet: Boolean): Boolean {
        val previous = last
        last = percent
        return !quiet && previous != null && Levels.any { percent <= it && previous > it }
    }

    private companion object {
        val Levels = listOf(20, 10, 5)
    }
}
