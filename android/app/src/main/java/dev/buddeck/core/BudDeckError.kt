package dev.buddeck.core

// SHARED CONTRACT. Must match src/native/errors.ts.

enum class BudDeckErrorCode {
    NOT_IMPLEMENTED,
    NOT_CONNECTED,
    BLUETOOTH_OFF,
    PERMISSION_DENIED,
    DEVICE_NOT_BONDED,
    SOCKET_BUSY,
    TIMEOUT,
    WRITE_REJECTED,
    INVALID_ARGUMENT,
    NOT_FOUND,
    UNSUPPORTED,
    PROTOCOL_ERROR,
    IO_ERROR,
    UNKNOWN,
}

/** The only exception type that should reach the bridge. Its [code] becomes the JS error code. */
class BudDeckException(
    val code: BudDeckErrorCode,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** Throw from any method whose milestone is not built yet. */
fun notImplemented(milestone: String, what: String): Nothing =
    throw BudDeckException(BudDeckErrorCode.NOT_IMPLEMENTED, "$what is not built yet ($milestone)")

fun notFound(kind: String, id: String): Nothing =
    throw BudDeckException(BudDeckErrorCode.NOT_FOUND, "No $kind with id $id")
