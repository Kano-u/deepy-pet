package com.deepy.pet.pet

/** Generation token for async loads: only the latest request may publish its result. */
internal class RequestGate {
    private var generation = 0

    fun next(): Int = ++generation

    fun isCurrent(token: Int): Boolean = token == generation

    fun cancel() {
        generation++
    }
}
