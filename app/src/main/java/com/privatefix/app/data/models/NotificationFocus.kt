package com.privatefix.app.data.models

enum class NotificationFocus(val label: String, val description: String) {
    BATTERY("Battery %", "Lead with charge percentage"),
    TEMPERATURE("Temperature", "Lead with battery temperature"),
    POWER("Wattage", "Lead with derived charging power"),
}
