package com.aurel.home

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Enforce the limit while reading. A document provider may not know or report its size. */
internal object ImportCore {
    fun read(input: InputStream, limit: Int): ByteArray? {
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, limit - output.size() + 1))
            if (count == -1) return output.toByteArray()
            if (count > limit - output.size()) return null
            output.write(buffer, 0, count)
        }
    }
}
