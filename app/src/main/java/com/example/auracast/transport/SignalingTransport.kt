package com.example.auracast.transport

import android.os.Build
import com.example.auracast.diagnostics.DiagnosticLogStore
import com.example.auracast.protocol.AuthChallenge
import com.example.auracast.protocol.AuthResponse
import com.example.auracast.protocol.AuthVerified
import com.example.auracast.protocol.SignalingEnvelope
import com.example.auracast.protocol.SignalingType
import com.example.auracast.security.PairingCrypto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * WebSocket signaling client with HMAC-SHA256 mutual challenge-response authentication.
 * Used for both Wi-Fi LAN connections (ws://<pc-ip>:48290/ws) and ADB USB reverse tunnel (ws://127.0.0.1:48291/ws).
 */
class SignalingClient(
    private val logs: DiagnosticLogStore
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(12, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    @Volatile
    var isAuthenticated: Boolean = false
        private set
    @Volatile
    var activeSessionToken: String? = null
        private set

    private var heartbeatJob: Job? = null

    fun connect(
        scope: CoroutineScope,
        url: String,
        localDeviceId: String,
        pairingSecretBase64: String,
        onAuthenticated: (sessionToken: String) -> Unit,
        onEnvelope: (SignalingEnvelope) -> Unit,
        onDisconnected: (reason: String) -> Unit
    ) {
        disconnect()
        logs.info("SignalingClient", "Connecting to $url")
        val request = Request.Builder().url(url).build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                logs.info("SignalingClient", "WebSocket transport opened; awaiting auth challenge")
                heartbeatJob = scope.launch(Dispatchers.IO) {
                    while (isActive) {
                        delay(10_000)
                        if (isAuthenticated) {
                            send(SignalingEnvelope(type = SignalingType.PING))
                        }
                    }
                }
            }

            override fun onMessage(ws: WebSocket, text: String) {
                val envelope = SignalingEnvelope.decode(text) ?: return
                when (envelope.type) {
                    SignalingType.AUTH_CHALLENGE -> {
                        val challenge = envelope.authChallenge ?: return
                        val clientNonce = PairingCrypto.generateNonceBase64()
                        val proof = PairingCrypto.computeHmacSha256(
                            secretBase64 = pairingSecretBase64,
                            serverNonce = challenge.nonce,
                            clientNonce = clientNonce,
                            deviceId = localDeviceId
                        )
                        val responseMsg = SignalingEnvelope(
                            type = SignalingType.AUTH_RESPONSE,
                            authResponse = AuthResponse(
                                deviceId = localDeviceId,
                                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                                clientNonce = clientNonce,
                                hmacProof = proof
                            )
                        )
                        send(responseMsg)
                    }

                    SignalingType.AUTH_VERIFIED -> {
                        val verified = envelope.authVerified ?: return
                        if (verified.accepted && !verified.sessionToken.isNullOrBlank()) {
                            isAuthenticated = true
                            activeSessionToken = verified.sessionToken
                            logs.info("SignalingClient", "Authenticated session verified with Windows desktop")
                            onAuthenticated(verified.sessionToken)
                        } else {
                            logs.error("SignalingClient", "Pairing authentication rejected: ${verified.reason}")
                            disconnect()
                            onDisconnected(verified.reason ?: "Authentication rejected by desktop")
                        }
                    }

                    SignalingType.PING -> send(SignalingEnvelope(type = SignalingType.PONG))
                    SignalingType.PONG -> Unit
                    else -> {
                        if (!isAuthenticated) {
                            logs.warn("SignalingClient", "Ignored unauthenticated signaling message: ${envelope.type}")
                            return
                        }
                        onEnvelope(envelope)
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                isAuthenticated = false
                activeSessionToken = null
                heartbeatJob?.cancel()
                val msg = t.message ?: "Connection failed"
                logs.error("SignalingClient", "WebSocket failure: $msg")
                onDisconnected(msg)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                isAuthenticated = false
                activeSessionToken = null
                heartbeatJob?.cancel()
                logs.info("SignalingClient", "WebSocket closed ($code): $reason")
                onDisconnected(reason.ifBlank { "Session closed" })
            }
        })
    }

    fun send(envelope: SignalingEnvelope): Boolean {
        return webSocket?.send(envelope.encode()) ?: false
    }

    fun disconnect() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        isAuthenticated = false
        activeSessionToken = null
        runCatching { webSocket?.close(1000, "Client closed") }
        webSocket = null
    }
}

/**
 * Lightweight embedded RFC-6455 WebSocket server hosted on Android for USB `adb forward`
 * or Android-hosted QR pairing fallback when Windows initiates the TCP connection.
 * Enforces HMAC-SHA256 challenge-response authentication before relaying signaling frames.
 */
class LocalWebSocketSignalingServer(
    private val logs: DiagnosticLogStore
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var clientSocket: Socket? = null
    private val writeLock = Any()

    @Volatile
    var listeningPort: Int = 0
        private set

    fun start(
        scope: CoroutineScope,
        port: Int,
        serverId: String,
        serverName: String,
        expectedSecretBase64: String,
        onClientAuthenticated: (sessionToken: String) -> Unit,
        onEnvelope: (SignalingEnvelope) -> Unit,
        onClientDisconnected: (String) -> Unit
    ): Boolean {
        stop()
        return try {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(port))
            }
            serverSocket = server
            listeningPort = server.localPort
            logs.info("SignalingServer", "Listening on local port $listeningPort")

            acceptJob = scope.launch(Dispatchers.IO) {
                while (isActive && !server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    handleClient(
                        socket = socket,
                        serverId = serverId,
                        serverName = serverName,
                        expectedSecretBase64 = expectedSecretBase64,
                        onAuthenticated = onClientAuthenticated,
                        onEnvelope = onEnvelope,
                        onDisconnected = onClientDisconnected
                    )
                }
            }
            true
        } catch (t: Throwable) {
            logs.error("SignalingServer", "Failed to bind port $port: ${t.message}")
            false
        }
    }

    private fun handleClient(
        socket: Socket,
        serverId: String,
        serverName: String,
        expectedSecretBase64: String,
        onAuthenticated: (String) -> Unit,
        onEnvelope: (SignalingEnvelope) -> Unit,
        onDisconnected: (String) -> Unit
    ) {
        clientSocket = socket
        var authenticated = false
        try {
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            if (!performHandshake(input, output)) {
                socket.close()
                return
            }

            val nonce = PairingCrypto.generateNonceBase64()
            val challenge = SignalingEnvelope(
                type = SignalingType.AUTH_CHALLENGE,
                authChallenge = AuthChallenge(
                    serverId = serverId,
                    serverName = serverName,
                    nonce = nonce
                )
            )
            writeTextFrame(output, challenge.encode())

            while (!socket.isClosed) {
                val frame = readTextFrame(input) ?: break
                val envelope = SignalingEnvelope.decode(frame) ?: continue
                if (!authenticated) {
                    if (envelope.type == SignalingType.AUTH_RESPONSE) {
                        val resp = envelope.authResponse
                        val valid = resp != null && PairingCrypto.verifyHmacProof(
                            secretBase64 = expectedSecretBase64,
                            serverNonce = nonce,
                            clientNonce = resp.clientNonce,
                            deviceId = resp.deviceId,
                            providedProofBase64 = resp.hmacProof
                        )
                        if (valid) {
                            authenticated = true
                            val sessionToken = PairingCrypto.generateNonceBase64(24)
                            writeTextFrame(
                                output,
                                SignalingEnvelope(
                                    type = SignalingType.AUTH_VERIFIED,
                                    authVerified = AuthVerified(accepted = true, sessionToken = sessionToken)
                                ).encode()
                            )
                            onAuthenticated(sessionToken)
                        } else {
                            writeTextFrame(
                                output,
                                SignalingEnvelope(
                                    type = SignalingType.AUTH_VERIFIED,
                                    authVerified = AuthVerified(
                                        accepted = false,
                                        reason = "Invalid pairing signature"
                                    )
                                ).encode()
                            )
                            break
                        }
                    }
                    continue
                }
                onEnvelope(envelope)
            }
        } catch (t: Throwable) {
            if (t !is EOFException) {
                logs.warn("SignalingServer", "Client connection ended: ${t.message}")
            }
        } finally {
            runCatching { socket.close() }
            if (clientSocket === socket) clientSocket = null
            onDisconnected("Peer disconnected")
        }
    }

    fun send(envelope: SignalingEnvelope): Boolean {
        val sock = clientSocket ?: return false
        return runCatching {
            writeTextFrame(BufferedOutputStream(sock.getOutputStream()), envelope.encode())
            true
        }.getOrDefault(false)
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { clientSocket?.close() }
        clientSocket = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        listeningPort = 0
    }

    private fun performHandshake(input: BufferedInputStream, output: BufferedOutputStream): Boolean {
        val headerBuilder = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return false
            headerBuilder.append(b.toChar())
            if (headerBuilder.endsWith("\r\n\r\n")) break
            if (headerBuilder.length > 8192) return false
        }
        val keyLine = headerBuilder.toString().lines()
            .firstOrNull { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }
            ?: return false
        val clientKey = keyLine.substringAfter(":").trim()
        val acceptSeed = clientKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val sha1 = MessageDigest.getInstance("SHA-1").digest(acceptSeed.toByteArray(StandardCharsets.UTF_8))
        val acceptValue = Base64.getEncoder().encodeToString(sha1)
        val response = "HTTP/1.1 101 Switching Protocols\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: $acceptValue\r\n\r\n"
        synchronized(writeLock) {
            output.write(response.toByteArray(StandardCharsets.UTF_8))
            output.flush()
        }
        return true
    }

    private fun writeTextFrame(output: BufferedOutputStream, text: String) {
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        synchronized(writeLock) {
            output.write(0x81) // FIN + text frame
            when {
                payload.size < 126 -> output.write(payload.size)
                payload.size <= 65535 -> {
                    output.write(126)
                    output.write((payload.size shr 8) and 0xFF)
                    output.write(payload.size and 0xFF)
                }
                else -> {
                    output.write(127)
                    val len = payload.size.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        output.write(((len shr shift) and 0xFF).toInt())
                    }
                }
            }
            output.write(payload)
            output.flush()
        }
    }

    private fun readTextFrame(input: BufferedInputStream): String? {
        val b1 = input.read()
        if (b1 == -1) return null
        val opcode = b1 and 0x0F
        if (opcode == 0x8) return null // Close frame
        val b2 = input.read()
        if (b2 == -1) return null
        val masked = (b2 and 0x80) != 0
        var length = (b2 and 0x7F).toLong()
        if (length == 126L) {
            length = ((input.read() shl 8) or input.read()).toLong()
        } else if (length == 127L) {
            length = 0L
            repeat(8) { length = (length shl 8) or (input.read().toLong() and 0xFF) }
        }
        if (length < 0 || length > 2_000_000L) return null
        val maskKey = if (masked) ByteArray(4).also { readExact(input, it) } else null
        val payload = ByteArray(length.toInt())
        readExact(input, payload)
        if (maskKey != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
        }
        if (opcode == 0x9) {
            // Ping -> ignore or handle; keep stream open
            return ""
        }
        return String(payload, StandardCharsets.UTF_8)
    }

    private fun readExact(input: BufferedInputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read == -1) throw EOFException("Unexpected end of WebSocket stream")
            offset += read
        }
    }
}
