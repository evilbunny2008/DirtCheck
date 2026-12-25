package com.odiousapps.dirtcheck

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial

/** Edit your own target min/max for each reading in one profile, optionally per growth stage. */
class ProfileEditActivity : AppCompatActivity() {

    private lateinit var store: Store
    private var index = -1
    private lateinit var original: Profile

    private lateinit var nameField: EditText
    private lateinit var notesField: EditText
    private lateinit var stagesSwitch: SwitchMaterial
    private lateinit var stageRow: LinearLayout
    private lateinit var stageSpinner: Spinner
    private val rangeFields = mutableMapOf<String, Pair<EditText, EditText>>()

    /** Working copies; written back on Save. */
    private var baseTargets: MutableMap<String, Target> = mutableMapOf()
    private var stages: MutableList<Stage> = mutableListOf()
    private var editing = 0   // which stage the fields show (ignored without stages)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        index = intent.getIntExtra(EXTRA_INDEX, -1)
        original = store.profiles.getOrNull(index) ?: Profile("My plants")
        baseTargets = original.targets.toMutableMap()
        stages = original.stages.map { (name, targets) -> Stage(name, targets.toMutableMap()) }.toMutableList()
        editing = original.activeStage.coerceIn(0, maxOf(0, stages.lastIndex))
        title = if (index < 0) "New profile" else "Edit targets"

        val form = vertical { setPadding(dp(16), dp(8), dp(16), dp(16)) }
        nameField = form.field("Profile name", original.name)
        notesField = form.field("Notes (optional)", original.notes)

        form.heading("Your targets")
        form.note("Leave a box empty for no limit. Readings outside your range are flagged too low or too high.")

        stagesSwitch = SwitchMaterial(this).apply {
            setText(R.string.separate_stage_targets)
            isChecked = stages.isNotEmpty()
            setPadding(0, dp(8), 0, 0)
        }
        form.addView(stagesSwitch)

        stageRow = horizontal { gravity = android.view.Gravity.CENTER_VERTICAL }
        stageRow.note("Editing stage: ")
        stageSpinner = Spinner(this)
        stageRow.addView(stageSpinner, LinearLayout.LayoutParams(0, dp(48), 1f))
        form.addView(stageRow)

        for ((key, label, unit, _, _, _, _, _, enabled) in store.config.channels) {
            val unitText = if (unit.isEmpty()) "" else " ($unit)"
            form.heading(label + unitText + if (enabled) "" else ": turned off in probe settings", 15f)
            val row = horizontal()
            val min = row.field("Min", "", numeric = true, weight = 1f)
            val max = row.field("Max", "", numeric = true, weight = 1f)
            form.addView(row)
            rangeFields[key] = min to max
        }

        setContentWithToolbar(ScrollView(this).apply { addView(form) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        showFields(currentMap())
        refreshStageRow()
        stagesSwitch.setOnCheckedChangeListener { _, on -> if (on) enableStages() else disableStages() }
    }

    private fun currentMap(): Map<String, Target> = stages.getOrNull(editing)?.targets ?: baseTargets

    private fun showFields(t: Map<String, Target>) {
        for ((key, fields) in rangeFields) {
            val (minF, maxF) = fields
            minF.setText(fmt(t[key]?.min, 3))
            maxF.setText(fmt(t[key]?.max, 3))
            minF.error = null
            maxF.error = null
        }
    }

    /** Validates the fields; returns their targets, or null (with an error shown). */
    private fun readFields(): MutableMap<String, Target>? {
        val targets = mutableMapOf<String, Target>()
        for ((key, fields) in rangeFields) {
            val (minF, maxF) = fields
            val min = minF.text.toString().let { if (it.isBlank()) null else it.toNumberOrNull() }
            val max = maxF.text.toString().let { if (it.isBlank()) null else it.toNumberOrNull() }
            if (minF.text.isNotBlank() && min == null) { minF.error = "Not a number"; minF.requestFocus(); return null }
            if (maxF.text.isNotBlank() && max == null) { maxF.error = "Not a number"; maxF.requestFocus(); return null }
            if (min != null && max != null && min > max) { maxF.error = "Max is below min"; maxF.requestFocus(); return null }
            if (min != null || max != null) targets[key] = Target(min, max)
        }
        return targets
    }

    /** Stores the fields into whichever set they're showing. */
    private fun commitFields(): Boolean {
        val t = readFields() ?: return false
        if (stages.isNotEmpty()) stages[editing] = Stage(stages[editing].name, t) else baseTargets = t
        return true
    }

    private fun refreshStageRow() {
        stageSpinner.onItemSelectedListener = null
        if (stages.isEmpty()) {
            stageRow.visibility = View.GONE
            return
        }
        stageRow.visibility = View.VISIBLE
        stageSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, stages.map { it.name })
        stageSpinner.setSelection(editing, false)
        stageSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos == editing) return
                if (!commitFields()) {   // fix the error before moving on
                    stageSpinner.setSelection(editing, false)
                    return
                }
                editing = pos
                showFields(currentMap())
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    /** Starts every stage from the targets currently shown, ready to adjust. */
    private fun enableStages() {
        val t = readFields()
        if (t == null) {
            stagesSwitch.isChecked = false
            return
        }
        baseTargets = t
        stages = Profile.DEFAULT_STAGES.map { Stage(it, t.toMutableMap()) }.toMutableList()
        editing = 0
        refreshStageRow()
        Toast.makeText(this, "Each stage starts with the same targets. Pick a stage to change its values.", Toast.LENGTH_LONG).show()
    }

    private fun disableStages() {
        if (stages.isEmpty()) return
        if (!commitFields()) {
            stagesSwitch.isChecked = true
            return
        }
        val keep = stages[editing]
        MaterialAlertDialogBuilder(this)
            .setTitle("Use one set of targets?")
            .setMessage("The \"${keep.name}\" targets will be used all season, and the other stages' targets will be removed.")
            .setPositiveButton("Use \"${keep.name}\"") { _, _ ->
                baseTargets = keep.targets.toMutableMap()
                stages.clear()
                editing = 0
                refreshStageRow()
                showFields(baseTargets)
            }
            .setNegativeButton(R.string.cancel) { _, _ -> stagesSwitch.isChecked = true }
            .setOnCancelListener { stagesSwitch.isChecked = true }
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, SAVE, 0, R.string.save).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            SAVE -> save()
            android.R.id.home -> finish()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun save() {
        val name = nameField.text.toString().trim()
        if (name.isEmpty()) {
            nameField.error = "Give the profile a name"
            return
        }
        if (!commitFields()) return

        val profiles = store.profiles
        val activeStage = if (stages.isEmpty()) 0 else original.activeStage.coerceIn(0, stages.lastIndex)
        val profile = Profile(name, baseTargets, notesField.text.toString().trim(), stages, activeStage)
        if (index in profiles.indices) {
            profiles[index] = profile
        } else {
            profiles += profile
            store.activeProfile = profiles.lastIndex
        }
        store.profiles = profiles
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        const val EXTRA_INDEX = "index"
        private const val SAVE = 1
    }
}
