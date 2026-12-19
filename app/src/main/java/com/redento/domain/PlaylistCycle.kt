package com.redento.domain

import kotlin.random.Random

/** Keep the playing entry first. Indices, not IDs, preserve deliberate duplicates. */
internal fun shuffledCycle(size: Int, current: Int, random: Random = Random.Default): IntArray {
    require(current in 0 until size)
    val order = IntArray(size) { it }
    order[0] = current
    order[current] = 0
    for (i in size - 1 downTo 2) {
        val j = random.nextInt(1, i + 1)
        val tmp = order[i]
        order[i] = order[j]
        order[j] = tmp
    }
    return order
}

/**
 * Media3 wraps to the first window. Choose a different opener while the final
 * entry is playing, keeping the current and (when possible) preceding entry fixed.
 */
internal fun nextShuffleOpener(
    order: IntArray, random: Random = Random.Default, idAt: (Int) -> String
): IntArray {
    if (order.size < 3) return order
    val last = idAt(order.last())
    val first = idAt(order.first())
    var eligible = 0
    var candidate = -1
    for (i in 1 until order.lastIndex) {
        if (candidate >= 0 && i == order.lastIndex - 1) break
        val id = idAt(order[i])
        if (id != last && id != first && random.nextInt(++eligible) == 0) candidate = i
    }
    if (candidate == -1) return order
    return order.copyOf().apply {
        this[0] = order[candidate]
        this[candidate] = order[0]
    }
}
