package com.privatefix.app.data.models

data class ActiveChargingSession(
    val startedAtMillis: Long,
    val startPercentage: Int?,
    val source: ChargingSource,
    val observedOnly: Boolean,
    val sampleCount: Int,
    val averagePowerWatts: Float?,
    val maximumTemperatureCelsius: Float?,
)
