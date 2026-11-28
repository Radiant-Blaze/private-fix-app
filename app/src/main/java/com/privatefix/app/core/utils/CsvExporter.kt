package com.privatefix.app.core.utils

import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CsvExporter {
    /** CSV for exactly the points currently visible in a chart window. */
    fun chartView(points: List<Pair<Long, Double>>, title: String): String = buildString {
        appendLine("timestamp,value")
        points.sortedBy { it.first }.forEach { (timestamp, value) ->
            appendLine("${timeFormat.format(Date(timestamp))},$value")
        }
    }


    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun batteryHistory(
        sessions: List<ChargingSessionEntity>,
        capacitySamples: List<BatteryCapacitySampleEntity>,
    ): String = buildString {
        appendLine(
            "type,start,end,start_percent,end_percent,duration_seconds,source," +
                "avg_current_ma,min_voltage_v,max_voltage_v,avg_voltage_v," +
                "min_temp_c,max_temp_c,avg_power_w,peak_power_w,observed_only," +
                "capacity_mah,capacity_percent",
        )

        sessions.sortedBy { it.startedAtMillis }.forEach { session ->
            appendLine(
                listOf(
                    "session",
                    timeFormat.format(Date(session.startedAtMillis)),
                    timeFormat.format(Date(session.endedAtMillis)),
                    session.startPercentage ?: "",
                    session.endPercentage ?: "",
                    session.durationMillis / 1000,
                    session.source.let(::sanitizeText),
                    session.averageCurrentMicroAmps?.let { it / 1000.0 } ?: "",
                    session.minVoltageMillivolts?.let { it / 1000.0 } ?: "",
                    session.maxVoltageMillivolts?.let { it / 1000.0 } ?: "",
                    session.averageVoltageMillivolts?.let { it / 1000.0 } ?: "",
                    session.minTemperatureCelsius ?: "",
                    session.maxTemperatureCelsius ?: "",
                    session.averagePowerWatts ?: "",
                    session.peakPowerWatts ?: "",
                    session.observedOnly,
                    "",
                    "",
                ).joinToString(",") { csvField(it) },
            )
        }

        capacitySamples.sortedBy { it.timestampMillis }.forEach { sample ->
            appendLine(
                listOf(
                    "capacity",
                    timeFormat.format(Date(sample.timestampMillis)),
                    "",
                    "",
                    "",
                    "",
                    sample.method.let(::sanitizeText),
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    sample.estimatedFullCapacityMah,
                    sample.percentage,
                ).joinToString(",") { csvField(it) },
            )
        }
    }

    private fun csvField(value: Any?): String {
        val text = value?.toString().orEmpty()
        return if (text.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            text
        } else {
            "\"" + text.replace("\"", "\"\"") + "\""
        }
    }

    private fun sanitizeText(value: String): String =
        if (value.isNotEmpty() && value[0] in "=+-@\t\r") "'$value" else value
}
