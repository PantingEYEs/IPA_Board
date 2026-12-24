package com.example.ipa_board.bluetooth

/** Report protocol only. BluetoothHidDevice takes the ID separately from the payload. */
internal object HidMouseReport {
    const val REPORT_ID = 2
    const val LEFT = 1
    const val RIGHT = 2
    const val INPUT_BYTES = 4
    const val LIMIT = 127

    fun input(buttons: Int = 0, x: Int = 0, y: Int = 0, wheel: Int = 0): ByteArray {
        require(buttons in 0..3 && x in -LIMIT..LIMIT && y in -LIMIT..LIMIT && wheel in -LIMIT..LIMIT)
        return byteArrayOf(buttons.toByte(), x.toByte(), y.toByte(), wheel.toByte())
    }

    // GET_REPORT must never repeat a relative displacement.
    fun stateAfter(report: ByteArray) = input(buttons = report[0].toInt())
}
