package com.asedwa.kawaiideezer.jam

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Lightweight, zero-dependency MQTT v3.1.1 over TLS (port 8883) client for cross-network Jam relay.
 *
 * Public brokers do not bridge messages to each other, so two devices that end up on different
 * brokers (e.g. one network blocks the first broker) would never see each other. To avoid that
 * split, the client keeps a connection to every reachable broker at the same time: subscriptions
 * and publishes go to all live connections and duplicate deliveries are dropped before
 * [onMessage] is invoked.
 *
 * Each broker is supervised independently: when its connection drops (network switch, NAT
 * timeout, broker restart) it is re-opened with a bounded backoff until [disconnect] is called.
 * The connect callback fires every time the client goes from zero to at least one live broker,
 * so callers can re-announce themselves after an outage.
 */
class MqttRelayClient(
    private val onMessage: (topic: String, payload: String) -> Unit,
    private val onDisconnected: (String?) -> Unit = {}
) {
    companion object {
        private const val TAG = "MqttRelayClient"
        internal const val MAX_PACKET_BYTES = 512 * 1024
        private const val DEDUP_WINDOW = 128
        private val RECONNECT_BACKOFF_MS = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L)
        private const val STABLE_CONNECTION_MS = 30_000L
        private val BROKERS = listOf(
            "broker.emqx.io" to 8883,
            "broker.hivemq.com" to 8883
        )

        internal fun readRemainingLengthBounded(
            inp: DataInputStream,
            maxBytes: Int = MAX_PACKET_BYTES
        ): Int {
            var multiplier = 1
            var value = 0
            var bytesRead = 0
            var digit: Int
            do {
                if (bytesRead >= 4) {
                    throw IOException("Malformed MQTT remaining length")
                }
                digit = inp.readUnsignedByte()
                bytesRead++
                value += (digit and 127) * multiplier
                if (value < 0 || value > maxBytes) {
                    throw IOException("MQTT packet exceeds maximum allowed size ($value bytes)")
                }
                multiplier *= 128
            } while ((digit and 128) != 0)
            return value
        }
    }

    private sealed interface WriteOp {
        data class Subscribe(val topicFilter: String) : WriteOp
        data class Publish(val topic: String, val payload: String, val retain: Boolean) : WriteOp
    }

    /** One live broker connection with its own write queue and reader/ping/writer loops. */
    private inner class BrokerConnection(
        val host: String,
        val socket: Socket,
        val output: OutputStream
    ) {
        val writeQueue = Channel<WriteOp>(Channel.UNLIMITED)
        val writeLock = Any()
        @Volatile var alive: Boolean = true
        var jobs: List<Job> = emptyList()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connections = CopyOnWriteArrayList<BrokerConnection>()
    private val subscriptions = CopyOnWriteArrayList<String>()
    private val closed = AtomicBoolean(false)
    private val everConnected = AtomicBoolean(false)
    // Guards connection-set transitions so online/offline callbacks fire exactly once per edge.
    private val connectionStateLock = Any()
    @Volatile private var onConnectedCallback: (() -> Unit)? = null
    // Recently delivered (topic, payload) hashes; the same publish arrives once per broker.
    private val recentDeliveries = object : LinkedHashMap<Long, Unit>(DEDUP_WINDOW, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Unit>?): Boolean =
            size > DEDUP_WINDOW
    }

    val isConnected: Boolean
        get() = !closed.get() && connections.any { it.alive }

    /**
     * Starts one supervised connection per broker.
     *
     * [onConnected] runs whenever the client goes from no live broker to at least one (the first
     * connection and every recovery after an outage). [onError] runs once, only if no broker could
     * be reached in the first round of attempts; retries continue until [disconnect].
     */
    fun connect(
        clientId: String,
        onConnected: () -> Unit,
        onError: (String) -> Unit
    ) {
        onConnectedCallback = onConnected
        val firstRoundPending = AtomicInteger(BROKERS.size)
        val lastErr = AtomicReference<String?>(null)
        for ((host, port) in BROKERS) {
            scope.launch {
                var failures = 0
                var firstRound = true
                while (isActive && !closed.get()) {
                    val opened = runCatching { openBroker(host, port, clientId) }
                        .onFailure {
                            lastErr.set(it.message)
                            Log.w(TAG, "Broker $host:$port failed: ${it.message}")
                        }
                        .getOrNull()
                    var readerJob: Job? = null
                    if (opened != null) {
                        val (conn, inp) = opened
                        if (closed.get()) {
                            runCatching { conn.socket.close() }
                            break
                        }
                        readerJob = attachConnection(conn, inp)
                    }
                    val connectedAtMs = System.currentTimeMillis()
                    if (firstRound) {
                        firstRound = false
                        if (firstRoundPending.decrementAndGet() == 0 && !everConnected.get() && !closed.get()) {
                            runCatching { onError(lastErr.get() ?: "Jam sunucusuna bağlanılamadı") }
                                .onFailure { Log.e(TAG, "onError callback failed", it) }
                        }
                    }
                    // Stay here while this broker is live; fall through to reconnect once it drops.
                    readerJob?.join()
                    if (closed.get()) break
                    // Only a link that stayed up for a while resets the backoff, so a broker that
                    // accepts and immediately drops us cannot cause a tight reconnect loop.
                    if (readerJob != null && System.currentTimeMillis() - connectedAtMs >= STABLE_CONNECTION_MS) {
                        failures = 0
                    }
                    val waitMs = RECONNECT_BACKOFF_MS[failures.coerceAtMost(RECONNECT_BACKOFF_MS.lastIndex)]
                    failures++
                    delay(waitMs)
                }
            }
        }
    }

    /** Registers a freshly opened broker connection and returns its reader job. */
    private fun attachConnection(conn: BrokerConnection, inp: DataInputStream): Job {
        val cameOnline: Boolean
        synchronized(connectionStateLock) {
            cameOnline = connections.none { it.alive }
            connections.add(conn)
        }
        // Topics subscribed before this broker came up are replayed to it.
        for (topic in subscriptions) {
            conn.writeQueue.trySend(WriteOp.Subscribe(topic))
        }
        val readerJob = startLoops(conn, inp)
        Log.i(TAG, "Relay connected via ${conn.host}")
        if (cameOnline && !closed.get()) {
            everConnected.set(true)
            onConnectedCallback?.let { callback ->
                runCatching { callback() }
                    .onFailure { Log.e(TAG, "onConnected callback failed", it) }
            }
        }
        return readerJob
    }

    private fun openBroker(host: String, port: Int, clientId: String): Pair<BrokerConnection, DataInputStream> {
        var rawSocket: Socket? = null
        var tlsSocket: SSLSocket? = null
        try {
            val tcp = Socket()
            rawSocket = tcp
            tcp.connect(InetSocketAddress(host, port), 5000)
            tcp.soTimeout = 45_000

            val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val ssl = (sslFactory.createSocket(tcp, host, port, true) as SSLSocket).apply {
                soTimeout = 45_000
                enabledProtocols = supportedProtocols
                    .filter { it == "TLSv1.3" || it == "TLSv1.2" }
                    .toTypedArray()
                    .takeIf { it.isNotEmpty() } ?: enabledProtocols
                sslParameters = sslParameters.apply {
                    endpointIdentificationAlgorithm = "HTTPS"
                    serverNames = listOf(SNIHostName(host))
                }
            }
            tlsSocket = ssl
            ssl.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) {
                throw IOException("TLS sertifika alan adı doğrulaması başarısız: $host")
            }

            val out = ssl.getOutputStream()
            val inp = DataInputStream(BufferedInputStream(ssl.getInputStream()))
            sendConnectPacket(out, clientId)
            // Read CONNACK (4 bytes: 0x20, 0x02, flags, returnCode)
            val b0 = inp.readUnsignedByte()
            val remLen = readRemainingLengthBounded(inp, 64)
            val ackPayload = ByteArray(remLen)
            inp.readFully(ackPayload)
            if ((b0 and 0xF0) != 0x20 || remLen < 2 || ackPayload[1].toInt() != 0) {
                throw IOException("Broker bağlantıyı reddetti")
            }
            return BrokerConnection(host, ssl, out) to inp
        } catch (e: Exception) {
            runCatching { tlsSocket?.close() }
            runCatching { rawSocket?.close() }
            throw e
        }
    }

    fun subscribe(topicFilter: String) {
        if (closed.get()) return
        if (!subscriptions.contains(topicFilter)) subscriptions.add(topicFilter)
        for (conn in connections) {
            conn.writeQueue.trySend(WriteOp.Subscribe(topicFilter))
        }
    }

    fun publish(topic: String, payload: String, retain: Boolean = false) {
        if (closed.get()) return
        for (conn in connections) {
            conn.writeQueue.trySend(WriteOp.Publish(topic, payload, retain))
        }
    }

    private fun writeSubscribePacket(conn: BrokerConnection, topicFilter: String) {
        val topicBytes = topicFilter.toByteArray(Charsets.UTF_8)
        val body = ByteArrayOutputStream().apply {
            // Packet Identifier = 1
            write(0x00)
            write(0x01)
            // Topic filter
            write((topicBytes.size shr 8) and 0xFF)
            write(topicBytes.size and 0xFF)
            write(topicBytes)
            // QoS 0
            write(0x00)
        }.toByteArray()

        synchronized(conn.writeLock) {
            conn.output.write(0x82)
            writeRemainingLength(conn.output, body.size)
            conn.output.write(body)
            conn.output.flush()
        }
    }

    private fun writePublishPacket(conn: BrokerConnection, topic: String, payload: String, retain: Boolean) {
        val topicBytes = topic.toByteArray(Charsets.UTF_8)
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        val body = ByteArrayOutputStream().apply {
            write((topicBytes.size shr 8) and 0xFF)
            write(topicBytes.size and 0xFF)
            write(topicBytes)
            write(payloadBytes)
        }.toByteArray()

        val headerByte = if (retain) 0x31 else 0x30
        synchronized(conn.writeLock) {
            conn.output.write(headerByte)
            writeRemainingLength(conn.output, body.size)
            conn.output.write(body)
            conn.output.flush()
        }
    }

    fun disconnect(
        finalTopic: String? = null,
        finalPayload: String? = null,
        finalRetain: Boolean = false
    ) {
        if (!closed.compareAndSet(false, true)) return
        onConnectedCallback = null
        val oldConnections: List<BrokerConnection>
        synchronized(connectionStateLock) {
            oldConnections = connections.toList()
            connections.clear()
        }
        for (conn in oldConnections) {
            conn.alive = false
            conn.jobs.forEach { it.cancel() }
            conn.writeQueue.close()
        }
        scope.cancel()
        if (oldConnections.isNotEmpty()) {
            CoroutineScope(Dispatchers.IO).launch {
                for (conn in oldConnections) {
                    runCatching {
                        if (finalTopic != null && finalPayload != null) {
                            writePublishPacket(conn, finalTopic, finalPayload, finalRetain)
                        }
                        synchronized(conn.writeLock) {
                            conn.output.write(0xE0)
                            conn.output.write(0x00)
                            conn.output.flush()
                        }
                    }
                    runCatching { conn.socket.close() }
                }
            }
        }
    }

    /** Returns false when the same publish was already delivered through another broker. */
    private fun markDelivered(topic: String, payload: String): Boolean {
        val key = (topic.hashCode().toLong() shl 32) xor (payload.hashCode().toLong() and 0xFFFFFFFFL)
        synchronized(recentDeliveries) {
            if (recentDeliveries.containsKey(key)) return false
            recentDeliveries[key] = Unit
            return true
        }
    }

    private fun handleConnectionLost(conn: BrokerConnection, err: String?) {
        val wentOffline: Boolean
        synchronized(connectionStateLock) {
            if (!conn.alive) return
            conn.alive = false
            connections.remove(conn)
            wentOffline = connections.none { it.alive }
        }
        conn.jobs.forEach { it.cancel() }
        conn.writeQueue.close()
        runCatching { conn.socket.close() }
        Log.w(TAG, "Relay connection to ${conn.host} lost: $err")
        if (wentOffline && !closed.get()) {
            runCatching { onDisconnected(err) }
                .onFailure { Log.e(TAG, "onDisconnected callback failed", it) }
        }
    }

    /** Starts writer, keep-alive and reader loops; returns the reader job, which ends when the link drops. */
    private fun startLoops(conn: BrokerConnection, inp: DataInputStream): Job {
        val writerJob = scope.launch {
            for (op in conn.writeQueue) {
                try {
                    when (op) {
                        is WriteOp.Subscribe -> writeSubscribePacket(conn, op.topicFilter)
                        is WriteOp.Publish -> writePublishPacket(conn, op.topic, op.payload, op.retain)
                    }
                } catch (e: Exception) {
                    // A failed write means the socket is unusable; drop it so the supervisor reconnects.
                    handleConnectionLost(conn, e.message)
                    break
                }
            }
        }

        val pingJob = scope.launch {
            while (isActive && conn.alive) {
                delay(20_000)
                try {
                    synchronized(conn.writeLock) {
                        conn.output.write(0xC0)
                        conn.output.write(0x00)
                        conn.output.flush()
                    }
                } catch (e: Exception) {
                    handleConnectionLost(conn, e.message)
                    break
                }
            }
        }

        val readerJob = scope.launch {
            try {
                while (isActive && conn.alive) {
                    val header = inp.readUnsignedByte()
                    val remLen = readRemainingLength(inp)
                    val payload = ByteArray(remLen)
                    if (remLen > 0) inp.readFully(payload)

                    val packetType = header and 0xF0
                    if (packetType == 0x30 && payload.size >= 2) {
                        val topicLen = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
                        if (2 + topicLen <= payload.size) {
                            val topic = String(payload, 2, topicLen, Charsets.UTF_8)
                            val qos = (header shr 1) and 0x03
                            val msgOffset = 2 + topicLen + (if (qos > 0) 2 else 0)
                            if (msgOffset <= payload.size) {
                                val msg = String(payload, msgOffset, payload.size - msgOffset, Charsets.UTF_8)
                                if (markDelivered(topic, msg)) {
                                    onMessage(topic, msg)
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                handleConnectionLost(conn, e.message)
            }
        }
        conn.jobs = listOf(writerJob, pingJob, readerJob)
        return readerJob
    }

    private fun sendConnectPacket(out: OutputStream, clientId: String) {
        val clientBytes = clientId.toByteArray(Charsets.UTF_8)
        val body = ByteArrayOutputStream().apply {
            // Protocol Name "MQTT"
            write(0x00); write(0x04)
            write("MQTT".toByteArray(Charsets.UTF_8))
            // Protocol Level 4 (v3.1.1)
            write(0x04)
            // Connect Flags: Clean Session (0x02)
            write(0x02)
            // Keep Alive = 30s
            write(0x00); write(0x1E)
            // Client ID
            write((clientBytes.size shr 8) and 0xFF)
            write(clientBytes.size and 0xFF)
            write(clientBytes)
        }.toByteArray()

        out.write(0x10)
        writeRemainingLength(out, body.size)
        out.write(body)
        out.flush()
    }

    private fun writeRemainingLength(out: OutputStream, length: Int) {
        var x = length
        do {
            var encoded = x % 128
            x /= 128
            if (x > 0) encoded = encoded or 0x80
            out.write(encoded)
        } while (x > 0)
    }

    private fun readRemainingLength(inp: DataInputStream): Int =
        readRemainingLengthBounded(inp, MAX_PACKET_BYTES)
}
