package com.privatefix.app.data.models

/**
 * Health classification used across every diagnostic surface.
 *
 * NOT_AVAILABLE is deliberate: Android does not expose every measurement, and the
 * app must never substitute an invented value for a missing one.
 */
enum class DiagnosticStatus {
    NORMAL,
    WARNING,
    CRITICAL,
    NOT_AVAILABLE,
}
