package com.odiousapps.dirtcheck

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Communication settings, the register map and your calibration.
 * Different probe makers put the values at different registers, so all of it is editable.
 */
class ProbeSettingsActivity : AppCompatActivity() {

    private lateinit var store: Store
    private lateinit var config: ProbeConfig
    private lateinit var form: LinearLayout

    private lateinit var address: EditText
    private lateinit var baud: EditText
    private lateinit var function: EditText
    private lateinit var timeout: EditText

    private class Row(
        val channel: Channel,
        val enabled: CheckBox,
        val label: EditText,
        val unit: EditText,
        val register: EditText,
        val scale: EditText,
        val signed: CheckBox,
        val multiplier: EditText,
        val offset: EditText,
    )
    private val rows = mutableListOf<Row>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        config = store.config
        title = getString(R.string.probe_settings)

        form = vertical { setPadding(dp(16), dp(8), dp(16), dp(16)) }
        setContentWithToolbar(ScrollView(this).apply { addView(form) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        build()
    }

    private fun build() {
        form.removeAllViews()
        rows.clear()

        form.heading("Connection")
        form.note("Most 8-in-1 probes use 4800 baud, address 1, function 3. Use Find probe on the main screen if unsure.")
        val r1 = form.context.horizontal()
        address = r1.field("Address", config.slaveAddress.toString(), numeric = true, weight = 1f)
        baud = r1.field("Baud rate", config.baudRate.toString(), numeric = true, weight = 1f)
        form.addView(r1)
        val r2 = form.context.horizontal()
        function = r2.field("Function (3 or 4)", config.function.toString(), numeric = true, weight = 1f)
        timeout = r2.field("Timeout (ms)", config.timeoutMs.toString(), numeric = true, weight = 1f)
        form.addView(r2)

        form.heading("Register map preset")
        val presets = form.context.horizontal()
        presets.addView(MaterialButton(this).apply {
            setText(R.string.preset_generic)
            setOnClickListener { applyPreset(Presets.generic8in1()) }
        })
        presets.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(R.string.preset_jxct)
            setOnClickListener { applyPreset(Presets.jxct()) }
        })
        form.addView(presets)

        form.heading("Readings and calibration")
        form.note(
            "Register: decimal or 0x hex. Scale turns the raw number into the real value (0.1 means the probe " +
                "sends tenths). To calibrate against a trusted meter or lab test, set Multiplier and Offset: " +
                "shown value = probe value × multiplier + offset."
        )

        for (ch in config.channels) {
            val card = vertical { setPadding(0, dp(12), 0, 0) }
            val top = horizontal()
            val enabled = CheckBox(this).apply { isChecked = ch.enabled; text = "" }
            top.addView(enabled)
            val label = top.field("Name", ch.label, weight = 2f)
            val unit = top.field("Unit", ch.unit, weight = 1f)
            card.addView(top)

            val mid = horizontal()
            val reg = mid.field("Register", "0x%04X".format(ch.register), weight = 1f)
            val scale = mid.field("Scale", fmt(ch.scale, 6), numeric = true, weight = 1f)
            val signed = CheckBox(this).apply { isChecked = ch.signed; setText(R.string.signed) }
            mid.addView(signed)
            card.addView(mid)

            val bottom = horizontal()
            val mult = bottom.field("Multiplier", fmt(ch.calMultiplier, 6), numeric = true, weight = 1f)
            val off = bottom.field("Offset", fmt(ch.offset, 6), numeric = true, weight = 1f)
            card.addView(bottom)

            form.addView(card)
            rows += Row(ch, enabled, label, unit, reg, scale, signed, mult, off)
        }
    }

    private fun applyPreset(channels: MutableList<Channel>) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Replace the register map?")
            .setMessage("Names, registers, scaling and calibration below will be reset. Your target profiles are kept.")
            .setPositiveButton("Replace") { _, _ ->
                readForm()?.let { config = it }
                config.channels = channels
                build()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Validates the form; returns the new config or null (with an error shown). */
    private fun readForm(): ProbeConfig? {
        fun int(e: EditText, range: IntRange): Int? =
            e.text.toString().trim().toIntOrNull()?.takeIf { it in range } ?: run { e.error = "Must be ${range.first}–${range.last}"; null }
        fun num(e: EditText): Double? =
            e.text.toString().toNumberOrNull() ?: run { e.error = "Not a number"; null }

        val addr = int(address, 0..255) ?: return null
        val b = int(baud, 300..115200) ?: return null
        val fn = int(function, 3..4) ?: return null
        val to = int(timeout, 100..10000) ?: return null

        val channels = mutableListOf<Channel>()
        for (r in rows) {
            val reg = r.register.text.toString().toRegisterOrNull() ?: run { r.register.error = "Bad register"; return null }
            val scale = num(r.scale) ?: return null
            val mult = num(r.multiplier) ?: return null
            val off = num(r.offset) ?: return null
            channels += r.channel.copy(
                label = r.label.text.toString().trim().ifEmpty { r.channel.key },
                unit = r.unit.text.toString().trim(),
                register = reg, scale = scale, signed = r.signed.isChecked,
                calMultiplier = mult, offset = off, enabled = r.enabled.isChecked,
            )
        }
        return ProbeConfig(addr, b, fn, to, channels)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, SAVE, 0, R.string.save).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            SAVE -> readForm()?.let {
                store.config = it
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
                finish()
            }
            android.R.id.home -> finish()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    companion object {
        private const val SAVE = 1
    }
}
