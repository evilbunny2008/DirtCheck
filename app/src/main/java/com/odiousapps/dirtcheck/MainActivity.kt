package com.odiousapps.dirtcheck

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.hoho.android.usbserial.driver.UsbSerialDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds
import java.text.DateFormat
import java.util.Date

class MainActivity : AppCompatActivity() {

    private lateinit var store: Store
    private lateinit var usbManager: UsbManager
    private lateinit var probe: Probe
    private val probeLock = Mutex()

    private lateinit var status: TextView
    private lateinit var connect: Button
    private lateinit var readNow: Button
    private lateinit var auto: SwitchMaterial
    private lateinit var profileSpinner: Spinner
    private lateinit var stageRow: View
    private lateinit var stageSpinner: Spinner
    private lateinit var readingsBox: LinearLayout
    private lateinit var lastRead: TextView

    private var lastValues: Map<String, Double> = emptyMap()
    private var autoJob: Job? = null
    private var pendingDriver: UsbSerialDriver? = null

    // Auto-connect state.
    private var opening = false                          // an open is in progress
    private var userDisconnected = false                 // don't reconnect after Disconnect is pressed
    private val refusedDevices = mutableSetOf<String>()  // USB permission refused (until replugged)

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val driver = pendingDriver ?: return
                    pendingDriver = null
                    if (usbManager.hasPermission(driver.device)) open(driver)
                    else {
                        refusedDevices += driver.device.deviceName
                        setStatus("USB permission was refused. Press Connect to ask again.")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    // Plugged in while the app is open: a fresh plug-in gets a fresh chance.
                    IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                        ?.let { refusedDevices -= it.deviceName }
                    userDisconnected = false
                    autoConnect()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    if (device != null) refusedDevices -= device.deviceName
                    if (device != null && pendingDriver?.device?.deviceName == device.deviceName) pendingDriver = null
                    if (probe.isOpen && device != null) {
                        disconnect()
                        setStatus("Probe unplugged. DirtCheck will reconnect when it's plugged back in.")
                    }
                }
            }
        }
    }

    // No parent on purpose: setContentWithToolbar gives the root its own layout params.
    @SuppressLint("InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentWithToolbar(layoutInflater.inflate(R.layout.activity_main, null))

        store = Store(this)
        CustomPlants.load(this)?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        PlantLibrary.addStagesToExisting(store)
        AutoBackup.catchUp(this)
        usbManager = getSystemService(UsbManager::class.java)
        probe = Probe(usbManager)

        status = findViewById(R.id.status)
        connect = findViewById(R.id.connect)
        readNow = findViewById(R.id.readNow)
        auto = findViewById(R.id.auto)
        profileSpinner = findViewById(R.id.profile)
        stageRow = findViewById(R.id.stageRow)
        stageSpinner = findViewById(R.id.stage)
        readingsBox = findViewById(R.id.readings)
        lastRead = findViewById(R.id.lastRead)

        connect.setOnClickListener {
            if (probe.isOpen) {
                disconnect()
                userDisconnected = true
            } else {
                userDisconnected = false
                refusedDevices.clear()
                connectToProbe()
            }
        }
        readNow.setOnClickListener { lifecycleScope.launch { readOnce() } }
        findViewById<Button>(R.id.editProfile).setOnClickListener {
            startActivity(Intent(this, ProfileEditActivity::class.java).putExtra(ProfileEditActivity.EXTRA_INDEX, store.activeProfile))
        }
        auto.isChecked = store.autoRefreshSeconds > 0
        auto.setOnCheckedChangeListener { _, on ->
            store.autoRefreshSeconds = if (on) 5 else 0
            restartAutoRefresh()
        }

        ContextCompat.registerReceiver(
            this, usbReceiver,
            IntentFilter(ACTION_USB_PERMISSION).apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        // Re-run the auto-refresh loop only while the screen is visible.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { restartAutoRefresh() }
        }

        handleUsbIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleUsbIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshProfiles()
        renderReadings()
        autoConnect()
        if (probe.isOpen) {
            // Pick up any changes made in Probe settings.
            val config = store.config
            lifecycleScope.launch(Dispatchers.IO) { probeLock.withLock { runCatching { probe.reconfigure(config) } } }
        }
    }

    override fun onStop() {
        super.onStop()
        autoJob?.cancel()
    }

    override fun onDestroy() {
        unregisterReceiver(usbReceiver)
        probe.close()
        super.onDestroy()
    }

    /** The probe was plugged in and the user chose to open DirtCheck. */
    private fun handleUsbIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED || probe.isOpen) return
        val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java) ?: return
        probe.driverFor(device)?.let { requestAndOpen(it) }
    }

    // ---- Connecting -------------------------------------------------------

    /**
     * Connects without being asked when an adapter is plugged in. Prefers the adapter
     * used last time. Quiet when there's nothing to connect to.
     */
    private fun autoConnect() {
        if (probe.isOpen || opening || pendingDriver != null || userDisconnected) return
        val drivers = probe.findDrivers().filter { it.device.deviceName !in refusedDevices }
        if (drivers.isEmpty()) {
            if (probe.findDrivers().isEmpty()) setStatus("Plug in the probe and DirtCheck will connect by itself")
            return
        }
        val last = store.lastDevice
        val driver = drivers.firstOrNull { deviceId(it) == last } ?: drivers.first()
        requestAndOpen(driver)
    }

    private fun deviceId(d: UsbSerialDriver) = "%04X:%04X".format(d.device.vendorId, d.device.productId)

    private fun connectToProbe() {
        val drivers = probe.findDrivers()
        when {
            drivers.isEmpty() -> MaterialAlertDialogBuilder(this)
                .setTitle("No USB adapter found")
                .setMessage(
                    "Plug the probe's USB-RS485 adapter into the phone with an OTG cable or adapter.\n\n" +
                        "Most 8-in-1 probes also need their own 5–24 V power on the red/brown wires: " +
                        "the USB adapter only carries the data on the A/B wires."
                )
                .setPositiveButton(android.R.string.ok, null)
                .show()
            drivers.size == 1 -> requestAndOpen(drivers[0])
            else -> MaterialAlertDialogBuilder(this)
                .setTitle("Choose adapter")
                .setItems(drivers.map { describe(it) }.toTypedArray()) { _, i -> requestAndOpen(drivers[i]) }
                .show()
        }
    }

    private fun describe(d: UsbSerialDriver) =
        "${d.device.productName ?: d.javaClass.simpleName.removeSuffix("Driver")} " +
            "(${deviceId(d)})"

    private fun requestAndOpen(driver: UsbSerialDriver) {
        if (usbManager.hasPermission(driver.device)) {
            open(driver)
            return
        }
        pendingDriver = driver
        setStatus("Waiting for USB permission…")
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName)
        // Must be mutable so the system can add the permission result to it.
        val pi = PendingIntent.getBroadcast(this, 0, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        usbManager.requestPermission(driver.device, pi)
    }

    private fun open(driver: UsbSerialDriver) {
        if (opening) return
        opening = true
        lifecycleScope.launch {
            val config = store.config
            val error = withContext(Dispatchers.IO) {
                probeLock.withLock { runCatching { probe.open(driver, config) }.exceptionOrNull() }
            }
            opening = false
            if (error != null) {
                setStatus("Could not open adapter: ${error.message}")
                return@launch
            }
            store.lastDevice = deviceId(driver)
            setStatus("Connected: ${describe(driver)}\n${config.baudRate} baud, address ${config.slaveAddress}")
            updateButtons()
            // No answer at the saved settings: go looking at the other common ones.
            if (!readOnce()) findProbeSettings() else restartAutoRefresh()
        }
    }

    private fun disconnect() {
        autoJob?.cancel()
        probe.close()
        setStatus(getString(R.string.not_connected))
        updateButtons()
    }

    private fun updateButtons() {
        connect.setText(if (probe.isOpen) R.string.disconnect else R.string.connect)
        readNow.isEnabled = probe.isOpen
    }

    private fun setStatus(s: String) {
        status.text = s
    }

    // ---- Reading ----------------------------------------------------------

    /** Returns true if the probe answered. */
    private suspend fun readOnce(): Boolean {
        if (!probe.isOpen) return false
        val config = store.config
        val result = withContext(Dispatchers.IO) {
            probeLock.withLock { runCatching { probe.read(config) } }
        }
        result.onSuccess {
            lastValues = it
            lastRead.visibility = View.VISIBLE
            lastRead.text = getString(R.string.last_read, DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date()))
            renderReadings()
        }.onFailure {
            lastRead.visibility = View.VISIBLE
            lastRead.text = getString(R.string.read_failed, it.message)
        }
        return result.isSuccess
    }

    private fun restartAutoRefresh() {
        autoJob?.cancel()
        val seconds = store.autoRefreshSeconds
        if (seconds <= 0 || !probe.isOpen) return
        autoJob = lifecycleScope.launch {
            while (isActive) {
                delay(seconds.seconds)
                readOnce()
            }
        }
    }

    private fun findProbeSettings() {
        if (!probe.isOpen) {
            setStatus("Connect the adapter first, then use Find probe")
            return
        }
        autoJob?.cancel()
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Looking for the probe…")
            .setMessage("Starting…")
            .setCancelable(false)
            .show()
        lifecycleScope.launch {
            val config = store.config
            val found = withContext(Dispatchers.IO) {
                probeLock.withLock {
                    runCatching {
                        probe.detect(config) { baud, addr ->
                            runOnUiThread { dialog.setMessage("Trying $baud baud, address $addr") }
                        }
                    }.getOrNull()
                }
            }
            dialog.dismiss()
            if (found == null) {
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle("No answer")
                    .setMessage(
                        "The probe didn't reply at any common setting. Check that it has power, " +
                            "and try swapping the A and B wires (yellow/blue on most probes)."
                    )
                    .setPositiveButton(android.R.string.ok, null).show()
            } else {
                store.config = config.apply { baudRate = found.first; slaveAddress = found.second }
                setStatus("Connected. Found the probe at ${found.first} baud, address ${found.second} (saved).")
                readOnce()
            }
            restartAutoRefresh()
        }
    }

    // ---- Profiles & display -----------------------------------------------

    private fun refreshProfiles() {
        val profiles = store.profiles
        if (store.activeProfile !in profiles.indices) store.activeProfile = 0
        // Shown in natural order; order[pos] is the profile's index in storage.
        val order = profiles.indices.sortedWith { a, b -> naturalCompare(profiles[a].name, profiles[b].name) }
        profileSpinner.onItemSelectedListener = null
        profileSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, order.map { profiles[it].name })
        profileSpinner.setSelection(order.indexOf(store.activeProfile), false)
        profileSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (order[pos] != store.activeProfile) {
                    store.activeProfile = order[pos]
                    refreshStages()
                    renderReadings()
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        refreshStages()
    }

    /** Shows the growth stage picker when the selected profile has stages. */
    private fun refreshStages() {
        val profiles = store.profiles
        val profile = profiles.getOrNull(store.activeProfile)
        stageSpinner.onItemSelectedListener = null
        if (profile == null || !profile.hasStages) {
            // Same targets all season: show that, greyed out.
            stageSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf(getString(R.string.all_season)))
            stageSpinner.isEnabled = false
            stageRow.alpha = 0.6f
            return
        }
        stageSpinner.isEnabled = true
        stageRow.alpha = 1f
        stageSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, profile.stages.map { it.name })
        stageSpinner.setSelection(profile.activeStage.coerceIn(0, profile.stages.lastIndex), false)
        stageSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val all = store.profiles
                val current = all.getOrNull(store.activeProfile) ?: return
                if (pos != current.activeStage) {
                    current.activeStage = pos
                    store.profiles = all
                    renderReadings()
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    private fun renderReadings() {
        val profile = store.profiles.getOrNull(store.activeProfile)
        val inflater = LayoutInflater.from(this)
        readingsBox.removeAllViews()
        var row: LinearLayout? = null
        for ((i, ch) in store.config.channels.filter { it.enabled }.withIndex()) {
            // Two tiles per row; the rows stretch so both tiles in a row match heights.
            if (i % 2 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                readingsBox.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            val card = inflater.inflate(R.layout.item_reading, row, false)
            val target = profile?.currentTargets()?.get(ch.key)
            val value = lastValues[ch.key]
            val unit = if (ch.unit.isEmpty()) "" else "\u00A0${ch.unit}"  // non-breaking space

            card.findViewById<TextView>(R.id.label).text = ch.label
            card.findViewById<TextView>(R.id.target).text = targetText(target, unit)
            card.findViewById<TextView>(R.id.value).text = value?.let { fmt(it, 1) + unit } ?: "--"

            val st = value?.let { target.check(it) }
            val (text, colour) = when (st) {
                Status.LOW -> "Too low" to R.color.status_low
                Status.HIGH -> "Too high" to R.color.status_high
                Status.OK -> "In range" to R.color.status_ok
                Status.NO_TARGET, null -> "" to R.color.status_none
            }
            val c = ContextCompat.getColor(this, colour)
            card.findViewById<TextView>(R.id.state).apply { this.text = text; setTextColor(c) }
            card.findViewById<View>(R.id.bar).setBackgroundColor(c)
            card.setOnClickListener {
                startActivity(Intent(this, ProfileEditActivity::class.java).putExtra(ProfileEditActivity.EXTRA_INDEX, store.activeProfile))
            }
            row!!.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                val m = dp(4); setMargins(m, m, m, m)
            })
        }
        // An odd count leaves a gap so the last tile stays half width. The spacer must also be
        // MATCH_PARENT high: a fixed-height child makes LinearLayout collapse the whole row.
        if (row != null && row.childCount == 1) {
            row.addView(View(this), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
    }

    private fun targetText(t: Target?, unit: String) = when {
        t == null || (t.min == null && t.max == null) -> "No target: tap to set"
        t.min != null && t.max != null -> "Target ${fmt(t.min)}–${fmt(t.max)}$unit"
        t.min != null -> "Target ≥ ${fmt(t.min)}$unit"
        else -> "Target ≤ ${fmt(t.max)}$unit"
    }

    // ---- Menu -------------------------------------------------------------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.plant_library -> startActivity(Intent(this, PlantLibraryActivity::class.java))
            R.id.new_profile -> startActivity(Intent(this, ProfileEditActivity::class.java).putExtra(ProfileEditActivity.EXTRA_INDEX, -1))
            R.id.delete_profile -> confirmDeleteProfile()
            R.id.probe_settings -> startActivity(Intent(this, ProbeSettingsActivity::class.java))
            R.id.find_probe -> findProbeSettings()
            R.id.backups -> startActivity(Intent(this, BackupActivity::class.java))
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun confirmDeleteProfile() {
        val profiles = store.profiles
        if (profiles.size <= 1) {
            setStatus("You need to keep at least one profile")
            return
        }
        val idx = store.activeProfile
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete \"${profiles[idx].name}\"?")
            .setPositiveButton("Delete") { _, _ ->
                profiles.removeAt(idx)
                store.profiles = profiles
                store.activeProfile = 0
                refreshProfiles()
                renderReadings()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    companion object {
        private const val ACTION_USB_PERMISSION = "com.odiousapps.dirtcheck.USB_PERMISSION"
    }
}
