package com.example.slimapp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class WalkieTalkieService : Service() {

    interface Listener {
        fun onPeersUpdated(peers: List<PeerDevice>)
        fun onStatusChanged(statusText: String)
        fun onRecordingStateChanged(isRecording: Boolean)
    }

    inner class LocalBinder : Binder() {
        fun getService(): WalkieTalkieService = this@WalkieTalkieService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newCachedThreadPool()

    private lateinit var prefs: WalkieTalkiePrefs
    private val peersMap = ConcurrentHashMap<String, PeerDevice>()

    @Volatile
    private var running = false
    private var listenSocket: DatagramSocket? = null
    private var recorder: MediaRecorder? = null
    private var currentRecordFile: File? = null
    private var mediaPlayer: MediaPlayer? = null

    private var wifiLock: WifiManager.WifiLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var playWakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var isRecording = false

    private var listener: Listener? = null
    private var lastStatus = "局域网对讲就绪"

    private val pingRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            cleanupExpiredPeers()
            sendPingBroadcast()
            mainHandler.postDelayed(this, 4000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = WalkieTalkiePrefs(this)
        running = true
        acquireLocks()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification(lastStatus))
        startUdpListener()
        mainHandler.post(pingRunnable)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            acquireLocks()
            startForeground(NOTIFICATION_ID, buildNotification(lastStatus))
            startUdpListener()
            mainHandler.post(pingRunnable)
        } else {
            acquireLocks()
        }
        return START_STICKY
    }

    private fun acquireLocks() {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                if (wifiLock == null) {
                    @Suppress("DEPRECATION")
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    } else {
                        WifiManager.WIFI_MODE_FULL
                    }
                    wifiLock = wm.createWifiLock(mode, "SlimApp:WalkieWifiLock").apply {
                        setReferenceCounted(false)
                    }
                }
                if (wifiLock?.isHeld != true) {
                    wifiLock?.acquire()
                }

                if (multicastLock == null) {
                    multicastLock = wm.createMulticastLock("SlimApp:WalkieMulticastLock").apply {
                        setReferenceCounted(false)
                    }
                }
                if (multicastLock?.isHeld != true) {
                    multicastLock?.acquire()
                }
            }
        } catch (_: Exception) {
        }

        try {
            if (playWakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                playWakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "SlimApp:WalkiePlayWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun holdPlayWakeLock(timeoutMs: Long = 25_000L) {
        try {
            if (playWakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                playWakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "SlimApp:WalkiePlayWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            playWakeLock?.acquire(timeoutMs)
        } catch (_: Exception) {
        }
    }

    private fun releasePlayWakeLock() {
        try {
            if (playWakeLock?.isHeld == true) {
                playWakeLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseAllLocks() {
        releasePlayWakeLock()
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Exception) {
        }
        multicastLock = null
        wifiLock = null
        playWakeLock = null
    }

    private fun requestPlaybackAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(true)
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonPlaybackAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
    }

    fun setListener(l: Listener?) {
        listener = l
        l?.onPeersUpdated(getActivePeers())
        l?.onStatusChanged(lastStatus)
        l?.onRecordingStateChanged(isRecording)
    }

    fun getActivePeers(): List<PeerDevice> {
        cleanupExpiredPeers()
        return peersMap.values.sortedBy { it.label.lowercase() }
    }

    fun notifyLocalConfigChanged() {
        sendPingBroadcast()
        publishStatus("已更新对讲设置")
    }

    fun startRecording(): Boolean {
        if (isRecording) return true
        releaseRecorder()
        val outFile = File(cacheDir, "ptt_out_${System.currentTimeMillis()}.m4a")
        return try {
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioEncodingBitRate(32000)
            rec.setAudioSamplingRate(16000)
            rec.setOutputFile(outFile.absolutePath)
            rec.prepare()
            rec.start()

            recorder = rec
            currentRecordFile = outFile
            isRecording = true
            mainHandler.post { listener?.onRecordingStateChanged(true) }
            publishStatus("正在按住说话…")
            true
        } catch (e: Exception) {
            releaseRecorder()
            outFile.delete()
            publishStatus("录音启动失败：${e.message ?: "请检查麦克风权限"}")
            false
        }
    }

    fun stopAndSendRecording(targetId: String, sendToAll: Boolean) {
        if (!isRecording) return
        val fileToSend = currentRecordFile
        releaseRecorder()
        isRecording = false
        mainHandler.post { listener?.onRecordingStateChanged(false) }

        if (fileToSend == null || !fileToSend.exists()) {
            publishStatus("录音文件为空，未发送")
            return
        }

        ioExecutor.execute {
            try {
                val bytes = fileToSend.readBytes()
                fileToSend.delete()
                if (bytes.size < 64) {
                    publishStatus("说话太短，未发送")
                    return@execute
                }
                val effectiveTarget = if (sendToAll) "" else targetId
                val payload = WalkieTalkieProtocol.encodeAudio(
                    senderId = prefs.selfDeviceId,
                    senderLabel = prefs.deviceLabel,
                    targetId = effectiveTarget,
                    audioBytes = bytes
                )
                val targetHost = if (sendToAll) null else peersMap[targetId]?.hostAddress
                sendAudioPacket(payload, targetHost)
                val targetDesc = if (sendToAll) {
                    "全部在线设备"
                } else {
                    peersMap[targetId]?.label ?: "目标设备"
                }
                publishStatus("已发送语音给：$targetDesc")
            } catch (e: Exception) {
                publishStatus("发送失败：${e.message ?: "网络异常"}")
            }
        }
    }

    fun cancelRecording() {
        if (!isRecording) return
        val fileToDelete = currentRecordFile
        releaseRecorder()
        fileToDelete?.delete()
        isRecording = false
        mainHandler.post { listener?.onRecordingStateChanged(false) }
        publishStatus("已取消本次录音")
    }

    private fun releaseRecorder() {
        try {
            recorder?.stop()
        } catch (_: Exception) {
        }
        try {
            recorder?.release()
        } catch (_: Exception) {
        }
        recorder = null
        currentRecordFile = null
    }

    private fun startUdpListener() {
        if (listenSocket != null) return
        ioExecutor.execute {
            try {
                val socket = DatagramSocket(WalkieTalkieProtocol.UDP_PORT).apply {
                    broadcast = true
                    soTimeout = 1500
                }
                listenSocket = socket
                val buf = ByteArray(1_600_000)
                while (running) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(packet)
                    } catch (_: java.net.SocketTimeoutException) {
                        continue
                    } catch (_: Exception) {
                        if (!running) break
                        continue
                    }

                    val decoded = WalkieTalkieProtocol.decode(packet.data, packet.length) ?: continue
                    val remoteIp = packet.address?.hostAddress ?: continue
                    when (decoded) {
                        is WalkieTalkieProtocol.Packet.Ping -> {
                            if (decoded.senderId == prefs.selfDeviceId) continue
                            val now = System.currentTimeMillis()
                            peersMap[decoded.senderId] = PeerDevice(
                                deviceId = decoded.senderId,
                                label = decoded.senderLabel.ifBlank { remoteIp },
                                hostAddress = remoteIp,
                                lastSeenMs = now
                            )
                            notifyPeersChanged()
                        }
                        is WalkieTalkieProtocol.Packet.Audio -> {
                            if (decoded.senderId == prefs.selfDeviceId) continue
                            val now = System.currentTimeMillis()
                            peersMap[decoded.senderId] = PeerDevice(
                                deviceId = decoded.senderId,
                                label = decoded.senderLabel.ifBlank { remoteIp },
                                hostAddress = remoteIp,
                                lastSeenMs = now
                            )
                            notifyPeersChanged()

                            val isForMe = decoded.targetId.isEmpty() || decoded.targetId == prefs.selfDeviceId
                            if (isForMe) {
                                holdPlayWakeLock()
                                handleIncomingAudio(decoded.senderLabel, decoded.audioBytes)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (running) {
                    publishStatus("局域网监听异常：${e.message ?: "端口占用"}")
                }
            } finally {
                try {
                    listenSocket?.close()
                } catch (_: Exception) {
                }
                listenSocket = null
            }
        }
    }

    private fun handleIncomingAudio(senderLabel: String, audioBytes: ByteArray) {
        val cal = Calendar.getInstance()
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        if (prefs.isInQuietHours(nowMinutes)) {
            releasePlayWakeLock()
            publishStatus("安静时段中，已静默忽略来自「$senderLabel」的呼叫")
            return
        }

        requestPlaybackAudioFocus()
        ensureMinimumMediaVolume()

        val tempFile = File(cacheDir, "ptt_in_${System.currentTimeMillis()}.m4a")
        mainHandler.post {
            try {
                tempFile.writeBytes(audioBytes)
                mediaPlayer?.release()
                mediaPlayer = MediaPlayer().apply {
                    setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(tempFile.absolutePath)
                    setOnCompletionListener { mp ->
                        mp.release()
                        if (mediaPlayer === mp) mediaPlayer = null
                        tempFile.delete()
                        abandonPlaybackAudioFocus()
                        releasePlayWakeLock()
                        publishStatus("局域网对讲就绪")
                    }
                    setOnErrorListener { mp, _, _ ->
                        mp.release()
                        if (mediaPlayer === mp) mediaPlayer = null
                        tempFile.delete()
                        abandonPlaybackAudioFocus()
                        releasePlayWakeLock()
                        publishStatus("语音播放失败")
                        true
                    }
                    prepare()
                    start()
                }
                publishStatus("正在播放来自「$senderLabel」的呼叫")
            } catch (_: Exception) {
                tempFile.delete()
                abandonPlaybackAudioFocus()
                releasePlayWakeLock()
                publishStatus("收到「$senderLabel」语音但播放失败")
            }
        }
    }

    private fun ensureMinimumMediaVolume() {
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (maxVol <= 0) return
            val targetVol = ((prefs.minVolumePercent / 100f) * maxVol).roundToInt().coerceIn(1, maxVol)
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (currentVol < targetVol) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun sendPingBroadcast() {
        val payload = WalkieTalkieProtocol.encodePing(prefs.selfDeviceId, prefs.deviceLabel)
        ioExecutor.execute {
            sendAudioPacket(payload, null)
        }
    }

    private fun sendAudioPacket(payload: ByteArray, explicitHost: String?) {
        var sock: DatagramSocket? = null
        try {
            sock = DatagramSocket().apply { broadcast = true }
            if (!explicitHost.isNullOrBlank()) {
                val addr = InetAddress.getByName(explicitHost)
                sock.send(DatagramPacket(payload, payload.size, addr, WalkieTalkieProtocol.UDP_PORT))
                return
            }

            val targets = collectBroadcastAddresses()
            for (addr in targets) {
                try {
                    sock.send(DatagramPacket(payload, payload.size, addr, WalkieTalkieProtocol.UDP_PORT))
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        } finally {
            try {
                sock?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun collectBroadcastAddresses(): Set<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        try {
            result.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {
        }
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return result
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (ifAddr: InterfaceAddress in intf.interfaceAddresses) {
                    val bcast = ifAddr.broadcast
                    if (bcast != null) {
                        result.add(bcast)
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun cleanupExpiredPeers() {
        val now = System.currentTimeMillis()
        val expiredKeys = peersMap.filterValues { now - it.lastSeenMs > 25_000L }.keys
        if (expiredKeys.isNotEmpty()) {
            expiredKeys.forEach { peersMap.remove(it) }
            notifyPeersChanged()
        }
    }

    private fun notifyPeersChanged() {
        val list = getActivePeers()
        mainHandler.post { listener?.onPeersUpdated(list) }
    }

    private fun publishStatus(text: String) {
        lastStatus = text
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(text))
        mainHandler.post { listener?.onStatusChanged(text) }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "家庭局域网对讲机",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "保持局域网语音对讲连接与自动播报"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(content: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle(getString(R.string.app_name))
            .setContentText(content)
            .setSmallIcon(R.mipmap.ic_app_icon)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        running = false
        mainHandler.removeCallbacks(pingRunnable)
        releaseRecorder()
        abandonPlaybackAudioFocus()
        releaseAllLocks()
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        try {
            listenSocket?.close()
        } catch (_: Exception) {
        }
        listenSocket = null
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "walkie_talkie_channel"
        private const val NOTIFICATION_ID = 1001
    }
}
