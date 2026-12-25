package com.odiousapps.dirtcheck

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Browse the built-in plants and turn one into an editable target profile. */
class PlantLibraryActivity : AppCompatActivity() {

    private lateinit var store: Store

    /** Rows are either a category heading (String) or a plant. */
    private var rows: List<Any> = emptyList()

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (rows[i] is String) 0 else 1
        override fun isEnabled(i: Int) = rows[i] is PlantLibrary.Plant

        override fun getView(i: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[i]
            if (row is String) {
                val tv = convertView as? TextView ?: TextView(this@PlantLibraryActivity).apply {
                    textSize = 14f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(dp(16), dp(20), dp(16), dp(6))
                    setTextColor(getColor(R.color.leaf_green))
                }
                tv.text = row.uppercase()
                return tv
            }
            val plant = row as PlantLibrary.Plant
            val v = convertView ?: layoutInflater.inflate(android.R.layout.simple_list_item_2, parent, false)
            v.findViewById<TextView>(android.R.id.text1).text = if (plant.custom) "${plant.name}  ★" else plant.name
            v.findViewById<TextView>(android.R.id.text2).text =
                getString(R.string.plant_summary, fmt(plant.ph.first), fmt(plant.ph.second), plant.water.label, plant.feed.label)
            return v
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        title = "Plant library"

        val content = vertical()
        val searchBox = vertical { setPadding(dp(12), dp(8), dp(12), 0) }
        content.addView(searchBox)
        val search = searchBox.field("Search plants", "")
        val list = ListView(this).apply {
            adapter = this@PlantLibraryActivity.adapter
            setOnItemClickListener { _, _, pos, _ -> (rows[pos] as? PlantLibrary.Plant)?.let { preview(it) } }
        }
        content.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentWithToolbar(content)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = filter(s.toString())
        })
        filter("")
    }

    private var searchText = ""

    override fun onResume() {
        super.onResume()
        // Pick up plants added over adb since the screen was opened.
        CustomPlants.load(this)?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        filter(searchText)
    }

    private fun filter(query: String) {
        searchText = query
        val matches = PlantLibrary.plants.filter { PlantLibrary.matches(it, query) }
        rows = matches.groupBy { it.category }.flatMap { (cat, plants) -> listOf<Any>(cat) + plants }
        adapter.notifyDataSetChanged()
    }

    private fun preview(plant: PlantLibrary.Plant) {
        val channels = store.config.channels.associateBy { it.key }
        val text = buildString {
            if (plant.custom) append("★ Added by you.\n")
            append(plant.summary())
            if (plant.note.isNotBlank()) append("\n${plant.note}.")
            val stages = plant.stageTargets()
            if (stages.isNotEmpty()) {
                append("\n\nHas separate targets for each growth stage: ${stages.joinToString(", ") { it.name }}. ")
                append("Typical values over the season:")
            }
            append("\n")
            for ((key, t) in plant.targets()) {
                val ch = channels[key] ?: continue
                val unit = if (ch.unit.isEmpty()) "" else " ${ch.unit}"
                val range = when {
                    t.min != null && t.max != null -> "${fmt(t.min)}–${fmt(t.max)}"
                    t.max != null -> "up to ${fmt(t.max)}"
                    else -> "at least ${fmt(t.min)}"
                }
                append("\n${ch.label}: $range$unit")
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(plant.name)
            .setMessage(text)
            .setPositiveButton("Add as profile") { _, _ -> add(plant) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun add(plant: PlantLibrary.Plant) {
        val profiles = store.profiles
        val existing = profiles.indexOfFirst { it.name == plant.name }
        if (existing >= 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle("You already have \"${plant.name}\"")
                .setMessage("Replace it with the library values, or keep yours and add another copy?")
                .setPositiveButton("Replace") { _, _ ->
                    profiles[existing] = plant.toProfile()
                    save(profiles, existing, plant.name)
                }
                .setNeutralButton("Add copy") { _, _ ->
                    var n = 2
                    while (profiles.any { it.name == "${plant.name} ($n)" }) n++
                    profiles += plant.toProfile().apply { name = "${plant.name} ($n)" }
                    save(profiles, profiles.lastIndex, name = profiles.last().name)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        profiles += plant.toProfile()
        save(profiles, profiles.lastIndex, plant.name)
    }

    private fun save(profiles: MutableList<Profile>, active: Int, name: String) {
        store.profiles = profiles
        store.activeProfile = active
        Toast.makeText(this, "Added \"$name\". Tap Edit targets to fine-tune it.", Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
