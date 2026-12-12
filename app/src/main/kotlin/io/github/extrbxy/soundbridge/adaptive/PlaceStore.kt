package io.github.extrbxy.soundbridge.adaptive

import android.content.Context
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSensitivity
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.validAsPreset
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class SavedPlace(val label: String, val rule: PlaceRule)

internal data class PlacePreferences(
    val enabled: Boolean = false,
    val places: List<SavedPlace> = emptyList(),
    val outsideMode: AmbientMode? = null
) {
    fun editRule(
        id: String,
        label: String,
        radiusMeters: Int,
        mode: AmbientMode,
        transparency: AmbientSettings?
    ): PlacePreferences {
        val name = label.trim()
        if (name.isBlank() || name.length > 60 || name.any(Char::isISOControl) ||
            radiusMeters !in 100..1_000 ||
            (
                transparency != null &&
                    (mode != AmbientMode.AMBIENT_SOUND || !transparency.validAsPreset())
                )
        ) {
            return this
        }
        return copy(
            places = places.map { saved ->
                if (saved.rule.id != id) {
                    saved
                } else {
                    SavedPlace(
                        name,
                        saved.rule.copy(
                            radiusMeters = radiusMeters,
                            mode = mode,
                            transparency = transparency
                        )
                    )
                }
            }
        )
    }
}

/** Stores explicit place anchors, never the location fixes used to evaluate a rule. */
internal class PlaceStore(context: Context) {
    private val preferences = context.getSharedPreferences("adaptive_places", Context.MODE_PRIVATE)

    fun read(): PlacePreferences {
        val raw = preferences.getString(KEY, null) ?: return PlacePreferences()
        return try {
            val root = JSONObject(raw)
            val rows = root.getJSONArray("places")
            if (rows.length() > MAX_PLACES) return PlacePreferences()
            val places = List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                val label = row.getString("label")
                require(label.isNotBlank() && label.length <= 60 && label.none(Char::isISOControl))
                SavedPlace(
                    label,
                    PlaceRule(
                        id = row.getString("id"),
                        center = PlacePoint(row.getDouble("lat"), row.getDouble("lon")),
                        radiusMeters = row.getInt("radius"),
                        mode = AmbientMode.valueOf(row.getString("mode")),
                        transparency = row.optJSONObject("transparency")?.let {
                            AmbientSettings(
                                it.getInt("level"),
                                it.getBoolean("focus"),
                                it.getBoolean("auto"),
                                AmbientSensitivity.valueOf(it.getString("sensitivity"))
                            )
                        }
                    )
                )
            }
            if (places.map { it.rule.id }.distinct().size != places.size) {
                return PlacePreferences()
            }
            val outside = root.optString("outside")
                .takeIf(String::isNotEmpty)?.let(AmbientMode::valueOf)
            PlacePreferences(places.isNotEmpty() && root.optBoolean("enabled"), places, outside)
        } catch (_: JSONException) {
            PlacePreferences()
        } catch (_: IllegalArgumentException) {
            PlacePreferences()
        }
    }

    fun write(config: PlacePreferences) {
        if (config.places.isEmpty()) {
            preferences.edit().remove(KEY).apply()
            return
        }
        require(config.places.size <= MAX_PLACES)
        val rows = JSONArray()
        for ((label, rule) in config.places) {
            rows.put(
                JSONObject()
                    .put("label", label)
                    .put("id", rule.id)
                    .put("lat", rule.center.latitude)
                    .put("lon", rule.center.longitude)
                    .put("radius", rule.radiusMeters)
                    .put("mode", rule.mode.name)
                    .apply {
                        rule.transparency?.let { preset ->
                            put(
                                "transparency",
                                JSONObject()
                                    .put("level", preset.level)
                                    .put("focus", preset.voiceFocus)
                                    .put("auto", preset.automatic)
                                    .put("sensitivity", preset.sensitivity.name)
                            )
                        }
                    }
            )
        }
        val root = JSONObject()
            .put("enabled", config.enabled)
            .put("outside", config.outsideMode?.name.orEmpty())
            .put("places", rows)
        preferences.edit().putString(KEY, root.toString()).apply()
    }

    companion object {
        const val MAX_PLACES = 12
        private const val KEY = "places_v1"
    }
}
