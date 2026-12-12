package io.github.extrbxy.soundbridge.device

sealed interface SoundPressure {
    data class Level(val decibels: Int) : SoundPressure

    enum class Unavailable : SoundPressure {
        UNSUPPORTED,
        NO_READING,
        NOT_PLAYING,
        IN_CALL,
        NOT_WORN
    }
}
