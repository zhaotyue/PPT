package com.example.slimapp

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

object WalkieTalkieProtocol {
    const val UDP_PORT = 38945
    private const val MAGIC = 0x57544B31 // "WTK1"
    private const val TYPE_PING: Byte = 1
    private const val TYPE_AUDIO: Byte = 2
    private const val MAX_AUDIO_BYTES = 1_500_000

    sealed class Packet {
        data class Ping(
            val senderId: String,
            val senderLabel: String
        ) : Packet()

        data class Audio(
            val senderId: String,
            val senderLabel: String,
            val targetId: String, // "" 表示广播给所有在线设备
            val audioBytes: ByteArray
        ) : Packet()
    }

    fun encodePing(senderId: String, senderLabel: String): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { dos ->
            dos.writeInt(MAGIC)
            dos.writeByte(TYPE_PING.toInt())
            writeUtf8(dos, senderId)
            writeUtf8(dos, senderLabel)
        }
        return out.toByteArray()
    }

    fun encodeAudio(
        senderId: String,
        senderLabel: String,
        targetId: String,
        audioBytes: ByteArray
    ): ByteArray {
        val out = ByteArrayOutputStream(64 + audioBytes.size)
        DataOutputStream(out).use { dos ->
            dos.writeInt(MAGIC)
            dos.writeByte(TYPE_AUDIO.toInt())
            writeUtf8(dos, senderId)
            writeUtf8(dos, senderLabel)
            writeUtf8(dos, targetId)
            dos.writeInt(audioBytes.size)
            dos.write(audioBytes)
        }
        return out.toByteArray()
    }

    fun decode(raw: ByteArray, length: Int): Packet? {
        if (length < 9 || length > raw.size) return null
        return try {
            DataInputStream(ByteArrayInputStream(raw, 0, length)).use { dis ->
                val magic = dis.readInt()
                if (magic != MAGIC) return null
                when (dis.readByte()) {
                    TYPE_PING -> {
                        val senderId = readUtf8(dis)
                        val senderLabel = readUtf8(dis)
                        if (senderId.isEmpty()) null else Packet.Ping(senderId, senderLabel)
                    }
                    TYPE_AUDIO -> {
                        val senderId = readUtf8(dis)
                        val senderLabel = readUtf8(dis)
                        val targetId = readUtf8(dis)
                        val size = dis.readInt()
                        if (senderId.isEmpty() || size <= 0 || size > MAX_AUDIO_BYTES) return null
                        if (dis.available() < size) return null
                        val bytes = ByteArray(size)
                        dis.readFully(bytes)
                        Packet.Audio(senderId, senderLabel, targetId, bytes)
                    }
                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeUtf8(dos: DataOutputStream, str: String) {
        val bytes = str.toByteArray(StandardCharsets.UTF_8)
        dos.writeInt(bytes.size)
        dos.write(bytes)
    }

    private fun readUtf8(dis: DataInputStream): String {
        val len = dis.readInt()
        if (len < 0 || len > 4096 || dis.available() < len) {
            throw IllegalArgumentException("Invalid UTF-8 frame length")
        }
        val bytes = ByteArray(len)
        dis.readFully(bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }
}
