package com.example.slimapp

import android.Manifest
import android.app.Activity
import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity(), WalkieTalkieService.Listener {

    private lateinit var prefs: WalkieTalkiePrefs
    private lateinit var tvOnlineBadge: TextView
    private lateinit var tvStatus: TextView
    private lateinit var etDeviceLabel: EditText
    private lateinit var spTargetDevice: Spinner
    private lateinit var tvPeersHint: TextView
    private lateinit var tvVolumeLabel: TextView
    private lateinit var sbMinVolume: SeekBar
    private lateinit var cbQuietMode: CheckBox
    private lateinit var btnQuietStart: Button
    private lateinit var btnQuietEnd: Button
    private lateinit var btnPtt: LinearLayout
    private lateinit var tvPttLabel: TextView

    private var service: WalkieTalkieService? = null
    private var bound = false
    private var peers: List<PeerDevice> = emptyList()
    private var pendingStartAfterPermission = false
    private var pendingServiceStartAfterPermission = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val localBinder = binder as? WalkieTalkieService.LocalBinder ?: return
            service = localBinder.getService()
            bound = true
            service?.setListener(this@MainActivity)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service?.setListener(null)
            service = null
            bound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = WalkieTalkiePrefs(this)

        findViewById<TextView>(R.id.tvTitle).text = getString(R.string.app_name)
        tvOnlineBadge = findViewById(R.id.tvOnlineBadge)
        tvStatus = findViewById(R.id.tvStatus)
        etDeviceLabel = findViewById(R.id.etDeviceLabel)
        spTargetDevice = findViewById(R.id.spTargetDevice)
        tvPeersHint = findViewById(R.id.tvPeersHint)
        tvVolumeLabel = findViewById(R.id.tvVolumeLabel)
        sbMinVolume = findViewById(R.id.sbMinVolume)
        cbQuietMode = findViewById(R.id.cbQuietMode)
        btnQuietStart = findViewById(R.id.btnQuietStart)
        btnQuietEnd = findViewById(R.id.btnQuietEnd)
        btnPtt = findViewById(R.id.btnPtt)
        tvPttLabel = findViewById(R.id.tvPttLabel)

        etDeviceLabel.setText(prefs.deviceLabel)
        findViewById<Button>(R.id.btnSaveLabel).setOnClickListener {
            prefs.deviceLabel = etDeviceLabel.text.toString()
            etDeviceLabel.setText(prefs.deviceLabel)
            service?.notifyLocalConfigChanged()
        }

        findViewById<View>(R.id.btnRefreshPeers).setOnClickListener {
            service?.notifyLocalConfigChanged()
            onPeersUpdated(service?.getActivePeers() ?: emptyList())
        }

        sbMinVolume.progress = (prefs.minVolumePercent - 10).coerceIn(0, 90)
        updateVolumeText(prefs.minVolumePercent)
        sbMinVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = (progress + 10).coerceIn(10, 100)
                prefs.minVolumePercent = pct
                updateVolumeText(pct)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        cbQuietMode.isChecked = prefs.quietEnabled
        cbQuietMode.setOnCheckedChangeListener { _, isChecked ->
            prefs.quietEnabled = isChecked
        }

        refreshQuietTimeButtons()
        btnQuietStart.setOnClickListener {
            showTimePicker(prefs.quietStartMinutes) { minutes ->
                prefs.quietStartMinutes = minutes
                refreshQuietTimeButtons()
            }
        }
        btnQuietEnd.setOnClickListener {
            showTimePicker(prefs.quietEndMinutes) { minutes ->
                prefs.quietEndMinutes = minutes
                refreshQuietTimeButtons()
            }
        }

        spTargetDevice.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                prefs.selectedTargetId = if (position == 0) {
                    ""
                } else {
                    peers.getOrNull(position - 1)?.deviceId ?: ""
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        setupPttTouch()
        ensurePermissionsThenStartService()
    }

    private fun setupPttTouch() {
        btnPtt.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    animatePttPressed(v, true)
                    if (!hasAudioPermission()) {
                        pendingStartAfterPermission = true
                        requestNeededPermissions()
                    } else {
                        vibrateFeedback(v, 45L, 255, isPressDown = true)
                        tvPttLabel.text = "正在录音…松开发送"
                        tvStatus.text = "正在录音，松开即可发送"
                        service?.startRecording()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    animatePttPressed(v, false)
                    if (pendingStartAfterPermission) {
                        pendingStartAfterPermission = false
                    } else {
                        vibrateFeedback(v, 25L, 180, isPressDown = false)
                        tvPttLabel.text = "按住说话"
                        val pos = spTargetDevice.selectedItemPosition
                        val sendAll = pos <= 0
                        val targetId = if (sendAll) "" else (peers.getOrNull(pos - 1)?.deviceId ?: "")
                        service?.stopAndSendRecording(targetId, sendAll)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    animatePttPressed(v, false)
                    pendingStartAfterPermission = false
                    tvPttLabel.text = "按住说话"
                    tvStatus.text = "已取消录音"
                    service?.cancelRecording()
                    true
                }
                else -> false
            }
        }
    }

    private fun animatePttPressed(view: View, pressed: Boolean) {
        view.isPressed = pressed
        val targetScale = if (pressed) 0.95f else 1.0f
        view.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(90L)
            .start()
    }

    private fun vibrateFeedback(view: View, durationMs: Long, amplitude: Int, isPressDown: Boolean) {
        try {
            val feedbackConstant = if (isPressDown) {
                HapticFeedbackConstants.LONG_PRESS
            } else {
                HapticFeedbackConstants.VIRTUAL_KEY
            }
            view.performHapticFeedback(feedbackConstant)
        } catch (_: Exception) {
        }

        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                mgr?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amp = amplitude.coerceIn(1, 255)
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amp))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (_: Exception) {
        }
    }

    private fun hasAudioPermission(): Boolean {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasAllInitialPermissions(): Boolean {
        if (!hasAudioPermission()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return true
    }

    private fun requestNeededPermissions() {
        val list = mutableListOf<String>()
        if (!hasAudioPermission()) {
            list.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (list.isNotEmpty()) {
            requestPermissions(list.toTypedArray(), REQ_PERMISSIONS)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS) {
            if (pendingServiceStartAfterPermission) {
                pendingServiceStartAfterPermission = false
                startAndBindWalkieService()
            }
            if (hasAudioPermission() && pendingStartAfterPermission) {
                pendingStartAfterPermission = false
                service?.startRecording()
            } else {
                pendingStartAfterPermission = false
                if (!hasAudioPermission()) {
                    tvStatus.text = "需要麦克风权限才能按住说话"
                }
            }
        }
    }

    private fun ensurePermissionsThenStartService() {
        if (!hasAllInitialPermissions()) {
            pendingServiceStartAfterPermission = true
            requestNeededPermissions()
        } else {
            startAndBindWalkieService()
        }
    }

    private fun startAndBindWalkieService() {
        try {
            val intent = Intent(this, WalkieTalkieService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            if (!bound) {
                bindService(intent, connection, Context.BIND_AUTO_CREATE)
            }
        } catch (e: Exception) {
            tvStatus.text = "对讲服务启动异常：${e.message ?: "请重试"}"
        }
    }

    private fun updateVolumeText(pct: Int) {
        tvVolumeLabel.text = "来电音量自动兜底：$pct%"
    }

    private fun refreshQuietTimeButtons() {
        btnQuietStart.text = "开始 ${formatMinutes(prefs.quietStartMinutes)}"
        btnQuietEnd.text = "结束 ${formatMinutes(prefs.quietEndMinutes)}"
    }

    private fun formatMinutes(minutes: Int): String {
        val h = (minutes / 60) % 24
        val m = minutes % 60
        return String.format(Locale.getDefault(), "%02d:%02d", h, m)
    }

    private fun showTimePicker(initialMinutes: Int, onPicked: (Int) -> Unit) {
        val initH = (initialMinutes / 60) % 24
        val initM = initialMinutes % 60
        TimePickerDialog(
            this,
            { _, hourOfDay, minute ->
                onPicked(hourOfDay * 60 + minute)
            },
            initH,
            initM,
            true
        ).show()
    }

    override fun onPeersUpdated(peers: List<PeerDevice>) {
        this.peers = peers
        tvOnlineBadge.text = "● 在线 ${peers.size} 台"
        tvPeersHint.text = "已发现在线设备：${peers.size} 台（同局域网开启本 App 即可自动发现）"

        val items = mutableListOf("全部在线设备（广播）")
        items.addAll(peers.map { "${it.label} (${it.hostAddress})" })
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, items).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spTargetDevice.adapter = adapter

        val savedId = prefs.selectedTargetId
        val idx = peers.indexOfFirst { it.deviceId == savedId }
        spTargetDevice.setSelection(if (idx >= 0) idx + 1 else 0)
    }

    override fun onStatusChanged(statusText: String) {
        tvStatus.text = statusText
    }

    override fun onRecordingStateChanged(isRecording: Boolean) {
        tvPttLabel.text = if (isRecording) "正在录音…松开发送" else "按住说话"
    }

    override fun onDestroy() {
        btnPtt.animate().cancel()
        if (bound) {
            service?.setListener(null)
            try {
                unbindService(connection)
            } catch (_: Exception) {
            }
            bound = false
        }
        super.onDestroy()
    }

    companion object {
        private const val REQ_PERMISSIONS = 2001
    }
}
