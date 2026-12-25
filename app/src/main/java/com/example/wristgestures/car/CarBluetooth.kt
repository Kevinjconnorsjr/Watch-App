package com.example.wristgestures.car

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A Bluetooth connection to the car. Calls block, so use it off the main thread. They throw
 * [CarException] when the connection fails and [SecurityException] when Bluetooth isn't allowed.
 */
class CarBluetooth private constructor() : BluetoothGattCallback(), CarTransport, Closeable {

    private val steps = LinkedBlockingQueue<Int>()
    private val inbox = LinkedBlockingQueue<ByteArray>()
    private val joiner = MessageJoiner()
    private lateinit var gatt: BluetoothGatt
    private lateinit var toCar: BluetoothGattCharacteristic

    @Volatile
    private var pieceSize = DEFAULT_MTU - WRITE_HEADER

    private fun open(context: Context, device: BluetoothDevice) {
        gatt = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE)
        awaitStep("connect", CONNECT_WAIT_MS)
        start("agree on a message size", gatt.requestMtu(MAX_MTU))
        start("look up the car's services", gatt.discoverServices())
        val service = gatt.getService(SERVICE)
        val fromCar = service?.getCharacteristic(FROM_CAR)
        val subscribe = fromCar?.getDescriptor(SUBSCRIBE)
        toCar = service?.getCharacteristic(TO_CAR) ?: throw unknownDevice()
        if (subscribe == null) throw unknownDevice()
        gatt.setCharacteristicNotification(fromCar, true)
        val written = gatt.writeDescriptor(subscribe, BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
        start("listen to the car", written == BluetoothStatusCodes.SUCCESS)
    }

    private fun unknownDevice() = CarException("The car's Bluetooth didn't look as expected. Tap Connect to car to try again.")

    override fun send(message: ByteArray) = split(message, pieceSize).forEach { piece ->
        val written = gatt.writeCharacteristic(toCar, piece, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        start("send", written == BluetoothStatusCodes.SUCCESS)
    }

    override fun receive(timeoutMs: Long): ByteArray? {
        val message = inbox.poll(timeoutMs, TimeUnit.MILLISECONDS)
        if (message === DISCONNECTED) throw CarException("The connection to the car dropped. Move closer and try again.")
        return message
    }

    override fun close() {
        if (!::gatt.isInitialized) return
        gatt.disconnect()
        gatt.close()
    }

    /** Bluetooth does one thing at a time, so each step has to finish before the next. */
    private fun start(step: String, accepted: Boolean) {
        if (!accepted) throw CarException("The watch's Bluetooth is busy. Try again in a moment.")
        awaitStep(step, STEP_WAIT_MS)
    }

    private fun awaitStep(step: String, timeoutMs: Long) {
        val status = steps.poll(timeoutMs, TimeUnit.MILLISECONDS)
        if (status == BluetoothGatt.GATT_SUCCESS) return
        Log.w(TAG, "Couldn't $step: ${status ?: "no answer"}")
        throw CarException("Couldn't reach the car over Bluetooth. Move closer and try again.")
    }

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            steps.put(status)
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            Log.i(TAG, "Disconnected from the car, status $status")
            steps.put(BluetoothGatt.GATT_FAILURE)
            inbox.put(DISCONNECTED)
        }
    }

    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) pieceSize = minOf(mtu - WRITE_HEADER, MAX_PIECE)
        steps.put(status)
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = steps.put(status)

    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = steps.put(status)

    override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
        steps.put(status)

    override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) =
        joiner.add(value, SystemClock.elapsedRealtime()).forEach(inbox::put)

    companion object {
        private const val TAG = "CarBluetooth"

        // From https://github.com/teslamotors/vehicle-command/blob/main/pkg/protocol/protocol.md
        private val SERVICE = UUID.fromString("00000211-b2d1-43f0-9b88-960cebf8b91e")
        private val TO_CAR = UUID.fromString("00000212-b2d1-43f0-9b88-960cebf8b91e")
        private val FROM_CAR = UUID.fromString("00000213-b2d1-43f0-9b88-960cebf8b91e")
        private val SUBSCRIBE = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private val DISCONNECTED = ByteArray(0)
        private const val DEFAULT_MTU = 23
        private const val MAX_MTU = 517
        private const val WRITE_HEADER = 3
        private const val MAX_PIECE = 512
        private const val CONNECT_WAIT_MS = 10_000L
        private const val STEP_WAIT_MS = 5000L
        private const val SCAN_WAIT_MS = 15_000L

        fun connect(context: Context, address: String): CarBluetooth {
            val device = adapter(context).getRemoteDevice(address)
            val connection = CarBluetooth()
            var opened = false
            try {
                connection.open(context, device)
                opened = true
            } finally {
                if (!opened) connection.close()
            }
            return connection
        }

        /** Looks for the car with [vin] and returns its Bluetooth address. The screen has to be on. */
        fun find(context: Context, vin: String): String {
            val scanner = adapter(context).bluetoothLeScanner
            val name = bluetoothName(vin)
            val found = LinkedBlockingQueue<String>()
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (result.scanRecord?.deviceName == name) found.put(result.device.address)
                }

                override fun onScanFailed(errorCode: Int) {
                    Log.w(TAG, "The Bluetooth search failed with error $errorCode")
                }
            }
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, callback)
            try {
                return found.poll(SCAN_WAIT_MS, TimeUnit.MILLISECONDS) ?: throw CarException(
                    "Couldn't find your car. Sit in it, check the VIN, and turn on Location on the watch."
                )
            } finally {
                scanner.stopScan(callback)
            }
        }

        private fun adapter(context: Context): BluetoothAdapter {
            val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java).adapter
            if (adapter == null || !adapter.isEnabled) throw CarException("Turn on Bluetooth on the watch first.")
            return adapter
        }
    }
}
