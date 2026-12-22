package com.redento.domain

internal fun counted(count: Int, one: String, many: String) = if (count == 1) "1 $one" else "$count $many"

internal fun songCount(count: Int) = counted(count, "música", "músicas")

/** 1.0 -> "1×", 1.25 -> "1,25×". */
internal fun speedLabel(speed: Float): String =
    java.math.BigDecimal(speed.toString()).stripTrailingZeros().toPlainString().replace('.', ',') + "×"
