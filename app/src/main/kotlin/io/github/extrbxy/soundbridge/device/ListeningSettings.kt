package io.github.extrbxy.soundbridge.device

enum class ListeningMode { STANDARD, BGM, CINEMA }

enum class BgmRoom { MY_ROOM, LIVING_ROOM, CAFE }

data class ListeningSettings(
    val available: Set<ListeningMode> = emptySet(),
    val bgmEnabled: Boolean? = null,
    val room: BgmRoom? = null,
    val cinemaEnabled: Boolean? = null,
    val bgmRestrictedOnLe: Boolean = false
) {
    val mode: ListeningMode?
        get() = when {
            bgmEnabled == true -> ListeningMode.BGM
            ListeningMode.BGM in available && bgmEnabled == null -> null
            cinemaEnabled == true -> ListeningMode.CINEMA
            ListeningMode.CINEMA in available && cinemaEnabled == null -> null
            ListeningMode.STANDARD in available -> ListeningMode.STANDARD
            else -> null
        }
}

sealed interface ListeningChange {
    data class Mode(val value: ListeningMode) : ListeningChange

    data class Room(val value: BgmRoom) : ListeningChange
}

internal fun ListeningChange.matches(settings: ListeningSettings): Boolean = when (this) {
    is ListeningChange.Mode -> settings.mode == value
    is ListeningChange.Room -> settings.mode == ListeningMode.BGM && settings.room == value
}
