package app.omibolite.usb

/**
 * Placeholder for a USB-C transfer path.
 *
 * The official app has no USB logic (see docs/PROTOCOL.md §8), and the pin's
 * USB-C port seems to be for charging only. If testing shows the pin
 * enumerating as mass storage or MTP, implement it here. It would need no
 * extra permissions beyond a user-granted UsbManager permission.
 */
object UsbTransfer {
    const val SUPPORTED = false
}
