package app.velo.core

/** Форматирование скорости для UI и уведомления. */
object SpeedFormat {
    fun bitsPerSecond(bytesPerSecond: Long): String {
        val bits = bytesPerSecond.coerceAtLeast(0) * 8
        return when {
            bits < 1_000_000 -> "%.0f Кбит/с".format(bits / 1_000.0)
            bits < 1_000_000_000 -> "%.1f Мбит/с".format(bits / 1_000_000.0)
            else -> "%.2f Гбит/с".format(bits / 1_000_000_000.0)
        }
    }

    fun bytes(total: Long): String {
        val value = total.coerceAtLeast(0).toDouble()
        return when {
            value < 1 shl 20 -> "%.0f КБ".format(value / (1 shl 10))
            value < 1L shl 30 -> "%.1f МБ".format(value / (1 shl 20))
            else -> "%.2f ГБ".format(value / (1L shl 30))
        }
    }
}
