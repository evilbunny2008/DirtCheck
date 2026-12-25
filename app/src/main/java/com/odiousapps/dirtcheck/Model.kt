package com.odiousapps.dirtcheck

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One value the probe can report, and how to decode it. */
data class Channel(
    val key: String,
    var label: String,
    var unit: String,
    var register: Int,
    var scale: Double,           // raw * scale = value (e.g. 0.1 for "tenths")
    var signed: Boolean = false,
    var offset: Double = 0.0,    // your calibration: shown = value * calMultiplier + offset
    var calMultiplier: Double = 1.0,
    var enabled: Boolean = true,
) {
    fun decode(raw: Int): Double {
        val r = if (signed && raw > 0x7FFF) raw - 0x10000 else raw
        return r * scale * calMultiplier + offset
    }

    fun toJson() = JSONObject()
        .put("key", key).put("label", label).put("unit", unit)
        .put("register", register).put("scale", scale).put("signed", signed)
        .put("offset", offset).put("calMultiplier", calMultiplier).put("enabled", enabled)

    companion object {
        fun fromJson(o: JSONObject) = Channel(
            o.getString("key"), o.getString("label"), o.getString("unit"),
            o.getInt("register"), o.getDouble("scale"), o.optBoolean("signed"),
            o.optDouble("offset", 0.0), o.optDouble("calMultiplier", 1.0), o.optBoolean("enabled", true)
        )
    }
}

data class ProbeConfig(
    var slaveAddress: Int = 1,
    var baudRate: Int = 4800,
    var function: Int = 3,       // 3 = holding registers, 4 = input registers
    var timeoutMs: Int = 1000,
    var channels: MutableList<Channel> = Presets.generic8in1(),
) {
    fun toJson() = JSONObject()
        .put("slaveAddress", slaveAddress).put("baudRate", baudRate)
        .put("function", function).put("timeoutMs", timeoutMs)
        .put("channels", JSONArray().apply { channels.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject) = ProbeConfig(
            o.optInt("slaveAddress", 1), o.optInt("baudRate", 4800),
            o.optInt("function", 3), o.optInt("timeoutMs", 1000),
            o.getJSONArray("channels").let { a -> MutableList(a.length()) { Channel.fromJson(a.getJSONObject(it)) } }
        )
    }
}

/** Your own target range for one reading. Null min or max means "no limit". */
data class Target(var min: Double?, var max: Double?) {
    fun toJson() = JSONObject().put("min", min ?: JSONObject.NULL).put("max", max ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = Target(
            if (o.isNull("min")) null else o.getDouble("min"),
            if (o.isNull("max")) null else o.getDouble("max")
        )
    }
}

private fun targetsToJson(t: Map<String, Target>) =
    JSONObject().apply { t.forEach { (k, v) -> put(k, v.toJson()) } }

private fun targetsFromJson(o: JSONObject): MutableMap<String, Target> {
    val map = mutableMapOf<String, Target>()
    o.keys().forEach { map[it] = Target.fromJson(o.getJSONObject(it)) }
    return map
}

/** One growth stage's targets, e.g. "Seedling" or "Flowering & fruiting". */
data class Stage(var name: String, val targets: MutableMap<String, Target> = mutableMapOf()) {
    fun toJson() = JSONObject().put("name", name).put("targets", targetsToJson(targets))

    companion object {
        fun fromJson(o: JSONObject) = Stage(o.getString("name"), targetsFromJson(o.getJSONObject("targets")))
    }
}

/**
 * A named set of targets, e.g. "Tomatoes", "Lawn", "Blueberries".
 * With no [stages] the profile uses [targets]; with stages it uses the [activeStage]'s.
 */
data class Profile(
    var name: String,
    val targets: MutableMap<String, Target> = mutableMapOf(),
    var notes: String = "",
    val stages: MutableList<Stage> = mutableListOf(),
    var activeStage: Int = 0,
) {
    val hasStages get() = stages.isNotEmpty()

    /** The targets that readings are checked against right now. */
    fun currentTargets(): Map<String, Target> =
        stages.getOrNull(activeStage.coerceIn(0, maxOf(0, stages.lastIndex)))?.targets ?: targets

    fun currentStageName(): String? = stages.getOrNull(activeStage)?.name

    fun toJson() = JSONObject().put("name", name).put("notes", notes)
        .put("targets", targetsToJson(targets))
        .put("stages", JSONArray().apply { stages.forEach { put(it.toJson()) } })
        .put("activeStage", activeStage)

    companion object {
        /** Standard stage names offered when you turn stages on for your own profile. */
        val DEFAULT_STAGES = listOf("Seedling", "Growing", "Flowering & fruiting", "Ripening")

        fun fromJson(o: JSONObject): Profile {
            val stages = o.optJSONArray("stages")?.let { a ->
                MutableList(a.length()) { Stage.fromJson(a.getJSONObject(it)) }
            } ?: mutableListOf()
            return Profile(
                o.getString("name"), targetsFromJson(o.getJSONObject("targets")),
                o.optString("notes"), stages, o.optInt("activeStage", 0)
            )
        }
    }
}

enum class Status { LOW, OK, HIGH, NO_TARGET }

fun Target?.check(value: Double): Status {
    if (this == null || (min == null && max == null)) return Status.NO_TARGET
    min?.let { if (value < it) return Status.LOW }
    max?.let { if (value > it) return Status.HIGH }
    return Status.OK
}

object Presets {
    /** The common Chinese 8-in-1 RS485 probe (moisture, temp, EC, pH, N, P, K, salinity). */
    fun generic8in1() = mutableListOf(
        Channel("moisture", "Moisture", "%", 0x0000, 0.1),
        Channel("temperature", "Temperature", "°C", 0x0001, 0.1, signed = true),
        Channel("ec", "Conductivity (EC)", "µS/cm", 0x0002, 1.0),
        Channel("ph", "pH", "", 0x0003, 0.1),
        Channel("n", "Nitrogen (N)", "mg/kg", 0x0004, 1.0),
        Channel("p", "Phosphorus (P)", "mg/kg", 0x0005, 1.0),
        Channel("k", "Potassium (K)", "mg/kg", 0x0006, 1.0),
        Channel("salinity", "Salinity", "mg/L", 0x0007, 1.0),
        Channel("tds", "TDS", "mg/L", 0x0008, 1.0, enabled = false),
    )

    /** JXCT-style register layout used by some 7-in-1 / 8-in-1 probes. */
    fun jxct() = mutableListOf(
        Channel("moisture", "Moisture", "%", 0x0012, 0.1),
        Channel("temperature", "Temperature", "°C", 0x0013, 0.1, signed = true),
        Channel("ec", "Conductivity (EC)", "µS/cm", 0x0015, 1.0),
        Channel("ph", "pH", "", 0x0006, 0.01),
        Channel("n", "Nitrogen (N)", "mg/kg", 0x001E, 1.0),
        Channel("p", "Phosphorus (P)", "mg/kg", 0x001F, 1.0),
        Channel("k", "Potassium (K)", "mg/kg", 0x0020, 1.0),
        Channel("salinity", "Salinity", "mg/L", 0x0021, 1.0, enabled = false),
        Channel("tds", "TDS", "mg/L", 0x0022, 1.0, enabled = false),
    )

    /** Rough starting points only; edit them to suit your own soil and plants. */
    fun defaultProfiles() = mutableListOf(
        Profile(
            "General garden", mutableMapOf(
                "moisture" to Target(30.0, 60.0),
                "temperature" to Target(10.0, 30.0),
                "ec" to Target(200.0, 1200.0),
                "ph" to Target(6.0, 7.0),
                "n" to Target(40.0, 200.0),
                "p" to Target(20.0, 100.0),
                "k" to Target(100.0, 300.0),
            ), "Starter values. Edit to match your own soil test advice."
        ),
        Profile(
            "Acid lovers (blueberry, azalea)", mutableMapOf(
                "moisture" to Target(40.0, 65.0),
                "ph" to Target(4.5, 5.5),
                "ec" to Target(100.0, 800.0),
            )
        ),
    )
}

/** Persists everything as JSON in SharedPreferences. */
class Store(context: Context) {
    private val app = context.applicationContext
    private val prefs = context.getSharedPreferences("dirtcheck", Context.MODE_PRIVATE)

    var config: ProbeConfig
        get() = prefs.getString("config", null)?.let {
            runCatching { ProbeConfig.fromJson(JSONObject(it)) }.getOrNull()
        } ?: ProbeConfig()
        set(v) {
            prefs.edit().putString("config", v.toJson().toString()).apply()
            AutoBackup.changed(app)
        }

    var profiles: MutableList<Profile>
        get() = prefs.getString("profiles", null)?.let { s ->
            runCatching {
                val a = JSONArray(s)
                MutableList(a.length()) { Profile.fromJson(a.getJSONObject(it)) }
            }.getOrNull()
        } ?: Presets.defaultProfiles()
        set(v) {
            prefs.edit().putString("profiles", JSONArray().apply { v.forEach { put(it.toJson()) } }.toString()).apply()
            AutoBackup.changed(app)
        }

    /** Which plant and stage are showing. Saved in backups, but changing it doesn't start one. */
    var activeProfile: Int
        get() = prefs.getInt("activeProfile", 0)
        set(v) = prefs.edit().putInt("activeProfile", v).apply()

    /** VID:PID of the adapter last connected, so auto-connect picks it first. Not backed up. */
    var lastDevice: String?
        get() = prefs.getString("lastDevice", null)
        set(v) = prefs.edit().putString("lastDevice", v).apply()

    var autoRefreshSeconds: Int
        get() = prefs.getInt("autoRefresh", 0)
        set(v) = prefs.edit().putInt("autoRefresh", v).apply()

    // Backups. None of these go into a backup themselves.

    /** The folder the user picked for backups (a document tree URI). */
    var backupFolder: String?
        get() = prefs.getString("backupFolder", null)
        set(v) = prefs.edit().putString("backupFolder", v).apply()

    var autoBackup: Boolean
        get() = prefs.getBoolean("autoBackup", false)
        set(v) = prefs.edit().putBoolean("autoBackup", v).apply()

    /** Something changed since the last backup. Kept on disk so a change is still backed up
     *  if the app is closed before the backup runs. */
    var backupDirty: Boolean
        get() = prefs.getBoolean("backupDirty", false)
        set(v) = prefs.edit().putBoolean("backupDirty", v).apply()

    var lastBackupTime: Long
        get() = prefs.getLong("lastBackupTime", 0)
        set(v) = prefs.edit().putLong("lastBackupTime", v).apply()

    var lastBackupError: String?
        get() = prefs.getString("lastBackupError", null)
        set(v) = prefs.edit().putString("lastBackupError", v).apply()
}
