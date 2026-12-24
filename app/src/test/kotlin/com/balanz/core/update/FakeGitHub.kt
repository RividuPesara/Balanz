package com.balanz.core.update

import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

// answers on this machine only, so the tests never touch the internet
class FakeGitHub(var tag: String = "v9.0.0", val apk: ByteArray = ByteArray(100_000) { it.toByte() }) : AutoCloseable {
    private val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
    private val base = "http://127.0.0.1:${server.localPort}"
    val endpoints = UpdateEndpoints("$base/latest", "$base/download/")
    val requests = mutableListOf<String>()
    var status = 200
    var url = "$base/download/balanz.apk"
    var digest: String? = "sha256:" + MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    var sent: ByteArray = apk
    var slow = false

    private val worker = thread(isDaemon = true, start = false) {
        while (!server.isClosed) runCatching {
            server.accept().use { socket ->
                val head = generateSequence(socket.getInputStream().bufferedReader()::readLine).takeWhile { it.isNotEmpty() }.toList()
                synchronized(requests) { requests += head.joinToString("\n") }
                val body = if ("/latest" in head.first()) latest().toByteArray() else sent
                socket.getOutputStream().run {
                    write("HTTP/1.1 $status X\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    if (slow && body === sent) {
                        write(body, 0, body.size / 2)
                        flush()
                        Thread.sleep(700)
                        write(body, body.size / 2, body.size - body.size / 2)
                    } else write(body)
                    flush()
                }
            }
        }
    }

    init {
        worker.start()
    }

    private fun latest() = """{"tag_name":"$tag","body":"- Faster import\n- New logo","draft":false,"assets":[{"name":"balanz.apk","browser_download_url":"$url","size":${apk.size},"digest":${digest?.let { "\"$it\"" }}}]}"""

    // a connection already on its way in would still be answered after close
    override fun close() {
        server.close()
        worker.join(2_000)
    }
}
