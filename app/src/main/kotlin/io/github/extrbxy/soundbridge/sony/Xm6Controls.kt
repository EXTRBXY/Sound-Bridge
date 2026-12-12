package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.ButtonCycle
import io.github.extrbxy.soundbridge.device.ControlChange
import io.github.extrbxy.soundbridge.device.ConversationSensitivity
import io.github.extrbxy.soundbridge.device.ConversationTimeout
import io.github.extrbxy.soundbridge.device.HeadphoneControls
import io.github.extrbxy.soundbridge.device.HeadphoneToggle
import io.github.extrbxy.soundbridge.device.PowerMode
import io.github.extrbxy.soundbridge.device.StatusQuery
import io.github.extrbxy.soundbridge.device.isAvailable
import io.github.extrbxy.soundbridge.device.matches

/** Session-scoped setting routes. General setting numbers don't identify their meaning. */
internal class Xm6Controls(private val features: Set<Int>, private val supportsTable2: Boolean) {
    private val slots = mutableMapOf<Int, HeadphoneToggle>()
    private var voiceSupported = false

    data class Query(val bytes: ByteArray, val reply: Int, val table2: Boolean = false) {
        constructor(get: Int, reply: Int, inquiry: Int, table2: Boolean = false) :
            this(byteArrayOf(get.toByte(), inquiry.toByte()), reply, table2)

        val inquiry: Int get() = bytes[1].unsigned()
    }

    private val pause = Query(0xf6, 0xf7, 0x01)
    private val gestures = Query(0xf6, 0xf7, 0x0f)
    private val callMonitor = Query(0xf6, 0xf7, 0x08)
    private val talking = Query(0xf6, 0xf7, 0x0c)
    private val conversation = Query(0xfa, 0xfb, 0x0c)
    private val cycle = Query(NC_ASM_GET, NC_ASM_RET, 0x30)
    private val power = Query(0x26, 0x27, 0x05)

    fun query(key: StatusQuery): Query? = when (key) {
        StatusQuery.AUTO_PAUSE -> pause.takeIf { 0xf1 in features }
        StatusQuery.HEAD_GESTURES -> gestures.takeIf { 0xff in features }
        StatusQuery.SPEAK_TO_CHAT -> talking.takeIf { 0xfc in features }
        StatusQuery.CONVERSATION_OPTIONS -> conversation.takeIf { 0xfc in features }
        StatusQuery.BUTTON_CYCLE -> cycle.takeIf { 0x69 in features }
        StatusQuery.AUTO_POWER -> power.takeIf { 0x25 in features }
        StatusQuery.CALL_MONITOR -> callMonitor.takeIf { 0xf8 in features }
        StatusQuery.GENERAL_1_PROFILE -> slotProfile(0xd1)
        StatusQuery.GENERAL_2_PROFILE -> slotProfile(0xd2)
        StatusQuery.GENERAL_3_PROFILE -> slotProfile(0xd3)
        StatusQuery.GENERAL_4_PROFILE -> slotProfile(0xd4)
        StatusQuery.GENERAL_1_STATE -> slotState(0xd1)
        StatusQuery.GENERAL_2_STATE -> slotState(0xd2)
        StatusQuery.GENERAL_3_STATE -> slotState(0xd3)
        StatusQuery.GENERAL_4_STATE -> slotState(0xd4)
        StatusQuery.VOICE_PROFILE -> Query(0x06, 0x07, 0, table2 = true).takeIf { supportsTable2 }
        StatusQuery.VOICE_ENABLED -> Query(0x46, 0x47, 1, table2 = true).takeIf { voiceSupported }
        StatusQuery.VOICE_VOLUME -> Query(0x46, 0x47, 0x20, table2 = true).takeIf { voiceSupported }
        else -> null
    }

    fun query(change: ControlChange): Query? = when (change) {
        is ControlChange.Toggle -> when (change.setting) {
            HeadphoneToggle.TOUCH, HeadphoneToggle.SIDETONE -> {
                if (change.setting == HeadphoneToggle.SIDETONE && 0xf8 in features) {
                    callMonitor
                } else {
                    slots.entries.firstOrNull { it.value == change.setting }?.key?.let(::slotState)
                }
            }

            HeadphoneToggle.AUTO_PAUSE -> query(StatusQuery.AUTO_PAUSE)

            HeadphoneToggle.HEAD_GESTURES -> query(StatusQuery.HEAD_GESTURES)

            HeadphoneToggle.SPEAK_TO_CHAT -> query(StatusQuery.SPEAK_TO_CHAT)

            HeadphoneToggle.VOICE_GUIDANCE -> query(StatusQuery.VOICE_ENABLED)

            HeadphoneToggle.MULTIPOINT -> null // Changing this can disconnect the control link.
        }

        is ControlChange.Sensitivity, is ControlChange.Timeout ->
            query(StatusQuery.CONVERSATION_OPTIONS)

        is ControlChange.Cycle -> query(StatusQuery.BUTTON_CYCLE)

        is ControlChange.Power -> query(StatusQuery.AUTO_POWER)

        is ControlChange.VoiceVolume -> query(StatusQuery.VOICE_VOLUME)
    }

    fun update(
        before: HeadphoneControls,
        payload: ByteArray,
        table2: Boolean = false
    ): HeadphoneControls {
        if (payload.size < 2) return before
        if (table2) return updateVoice(before, payload)
        val inquiry = payload[1].unsigned()
        return when (payload[0].unsigned()) {
            0xd1 -> {
                bind(inquiry, payload)
                before
            }

            0xd7, 0xd9 -> {
                val slot = slots[inquiry] ?: return before
                if (payload.size != 4 || payload[2].unsigned() != 0) return before
                toggle(before, slot, payload[3])
            }

            0xf7, 0xf9 -> when {
                inquiry == callMonitor.inquiry && payload.size == 5 && 0xf8 in features ->
                    toggle(before, HeadphoneToggle.SIDETONE, payload[2])

                inquiry == pause.inquiry && payload.size == 3 && 0xf1 in features ->
                    toggle(before, HeadphoneToggle.AUTO_PAUSE, payload[2])

                inquiry == gestures.inquiry && payload.size == 3 && 0xff in features ->
                    toggle(before, HeadphoneToggle.HEAD_GESTURES, payload[2])

                inquiry == talking.inquiry && payload.size == 4 && 0xfc in features &&
                    payload[3].unsigned() in 0..1 ->
                    toggle(before, HeadphoneToggle.SPEAK_TO_CHAT, payload[2])

                else -> before
            }

            0xfb, 0xfd -> {
                if (inquiry != conversation.inquiry || payload.size != 4 || 0xfc !in features) {
                    return before
                }
                val sensitivity = ConversationSensitivity.entries.getOrNull(payload[2].unsigned())
                val timeout = ConversationTimeout.entries.getOrNull(payload[3].unsigned())
                if (sensitivity == null || timeout == null) return before
                before.copy(sensitivity = sensitivity, timeout = timeout)
            }

            NC_ASM_RET, NC_ASM_NOTIFY -> {
                if (inquiry != cycle.inquiry || payload.size != 3 ||
                    0x69 !in features
                ) {
                    return before
                }
                val mode = ButtonCycle.entries.getOrNull(payload[2].unsigned() - 1) ?: return before
                before.copy(buttonCycle = mode)
            }

            0x27, 0x29 -> {
                if (inquiry != power.inquiry || payload.size != 4 || 0x25 !in features ||
                    payload[3].unsigned() !in supportedPowerFields
                ) {
                    return before
                }
                val mode = when (payload[2].unsigned()) {
                    0x10 -> PowerMode.WHEN_REMOVED

                    0x11 -> PowerMode.OFF

                    in 0..4 -> null

                    // Not a time-based mode offered on the XM6 settings page.
                    else -> return before
                }
                before.copy(powerMode = mode)
            }

            else -> before
        }
    }

    fun write(change: ControlChange, read: ByteArray): ByteArray? {
        val route = query(change) ?: return null
        if (read.size < 2 || read[0].unsigned() != route.reply ||
            read[1].unsigned() != route.inquiry
        ) {
            return null
        }
        // Only write a confirmed layout. Copy fields unrelated to the requested change.
        val current = update(HeadphoneControls(), read, route.table2)
        if (!change.isAvailable(current) || change.matches(current)) return null
        if (route.table2) {
            return when (change) {
                is ControlChange.Toggle ->
                    byteArrayOf(0x48, 1, if (change.enabled) 0 else 1)

                is ControlChange.VoiceVolume ->
                    // The fourth byte controls the sample prompt; do not play an unexpected sound.
                    byteArrayOf(0x48, 0x20, change.value.toByte(), 1)

                else -> null
            }
        }
        return read.copyOf().apply {
            when (change) {
                is ControlChange.Toggle -> {
                    val general = route.reply == 0xd7
                    this[0] = if (general) 0xd8.toByte() else 0xf8.toByte()
                    this[if (general) 3 else 2] = if (change.enabled) 0 else 1
                }

                is ControlChange.Sensitivity -> {
                    this[0] = 0xfc.toByte()
                    this[2] = change.value.ordinal.toByte()
                }

                is ControlChange.Timeout -> {
                    this[0] = 0xfc.toByte()
                    this[3] = change.value.ordinal.toByte()
                }

                is ControlChange.Cycle -> {
                    this[0] = NC_ASM_SET.toByte()
                    this[2] = (change.value.ordinal + 1).toByte()
                }

                is ControlChange.Power -> {
                    this[0] = 0x28
                    this[2] = if (change.value == PowerMode.WHEN_REMOVED) 0x10 else 0x11
                }

                is ControlChange.VoiceVolume -> error("Voice volume is a table 2 setting")
            }
        }
    }

    private fun updateVoice(before: HeadphoneControls, payload: ByteArray): HeadphoneControls {
        val inquiry = payload[1].unsigned()
        val command = payload[0].unsigned()
        if (command == 0x07 && inquiry == 0 && supportsTable2 && payload.size >= 3 &&
            payload.size == 3 + 2 * payload[2].unsigned()
        ) {
            voiceSupported = (3 until payload.size step 2).any { payload[it].unsigned() == 0x42 }
            return before
        }
        if (!voiceSupported || (command != 0x47 && command != 0x49)) return before
        return when {
            inquiry == 1 && (payload.size == 4 || (command == 0x49 && payload.size == 3)) -> {
                if (payload[2].unsigned() > 1) return before
                val updated = toggle(before, HeadphoneToggle.VOICE_GUIDANCE, payload[2])
                if (payload.size == 4) {
                    updated.copy(voiceLanguageTag = voiceLanguages[payload[3].unsigned()])
                } else {
                    updated
                }
            }

            inquiry == 0x20 && payload.size == 3 ->
                payload[2].toInt().takeIf { it in -2..2 }?.let { before.copy(voiceVolume = it) }
                    ?: before

            else -> before
        }
    }

    fun multipointQuery(): Query? =
        slots.entries.firstOrNull { it.value == HeadphoneToggle.MULTIPOINT }?.key?.let(::slotState)

    private fun slotProfile(inquiry: Int): Query? = if (inquiry in features) {
        Query(byteArrayOf(0xd0.toByte(), inquiry.toByte(), 1), 0xd1)
    } else {
        null
    }

    private fun slotState(inquiry: Int): Query? =
        if (inquiry in slots) Query(0xd6, 0xd7, inquiry) else null

    private fun bind(inquiry: Int, payload: ByteArray) {
        if (inquiry !in 0xd1..0xd4 || inquiry !in features || payload.size < 6 ||
            payload[2].unsigned() != 0 || payload[3].unsigned() != 1
        ) {
            return
        }
        val subjectEnd = 5 + payload[4].unsigned()
        if (subjectEnd >= payload.size ||
            subjectEnd + 1 + payload[subjectEnd].unsigned() != payload.size
        ) {
            return
        }
        val setting = when (payload.decodeToString(5, subjectEnd)) {
            "TOUCH_PANEL_SETTING" -> HeadphoneToggle.TOUCH

            "SIDETONE_SETTING" -> HeadphoneToggle.SIDETONE.takeUnless { 0xf8 in features }
                ?: return

            "MULTIPOINT_SETTING" -> HeadphoneToggle.MULTIPOINT

            else -> return
        }
        if (setting !in slots.values) slots[inquiry] = setting
    }

    private fun toggle(
        before: HeadphoneControls,
        setting: HeadphoneToggle,
        value: Byte
    ): HeadphoneControls = when (value.unsigned()) {
        0 -> before.copy(toggles = before.toggles + (setting to true))
        1 -> before.copy(toggles = before.toggles + (setting to false))
        else -> before
    }

    companion object {
        val notifications = setOf(0xd9, 0xf9, 0xfd, 0x29, NC_ASM_NOTIFY)
        private val voiceLanguages = mapOf(
            0x01 to "en", 0x02 to "fr", 0x03 to "de", 0x04 to "es", 0x05 to "it",
            0x06 to "pt", 0x07 to "nl", 0x08 to "sv", 0x09 to "fi", 0x0a to "ru",
            0x0b to "ja", 0x0d to "pt-BR", 0x0f to "ko", 0x10 to "tr", 0xf0 to "zh"
        )
        private val supportedPowerFields = setOf(0, 1, 2, 3, 4, 0x10, 0x11)
    }
}
