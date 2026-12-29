package io.github.vipemee.lilypad.core

import java.io.IOException

/**
 * Tells a server or network that cannot be had from a file that cannot: [LIMIT] of the former in a row end a
 * round, while the latter never keep the other files waiting.
 */
class Failures {
    private var row = 0

    fun succeeded() {
        row = 0
    }

    /** Whether to give up for now. */
    fun failed(e: IOException): Boolean {
        if (general(e)) row++
        return row >= LIMIT
    }

    companion object {
        const val LIMIT = 3
        private val STATUS = Regex("HTTP (\\d{3})")
        private val OF_ONE_FILE = listOf("not found", "no such folder", "damaged")

        fun general(e: IOException): Boolean {
            val message = e.message.orEmpty()
            val status = STATUS.find(message)?.groupValues?.get(1)?.toInt()
                ?: return e !is TooLarge && e !is NameTooLong && e !is LockedAway && OF_ONE_FILE.none { it in message }
            return status == 401 || status == 429 || status >= 500
        }
    }
}
