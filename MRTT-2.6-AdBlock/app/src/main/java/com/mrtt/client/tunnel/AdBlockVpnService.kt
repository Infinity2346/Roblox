package com.mrtt.client

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors

/**
 * Локальный AdBlock без VPN-туннеля: в TUN направляется только виртуальный DNS-адрес,
 * весь остальной трафик идёт напрямую. Запросы из списков блокируются ответом NXDOMAIN,
 * остальные пересылаются системному DNS через защищённый сокет.
 * Одновременно с основным туннелем не работает — Android допускает один VPN.
 */
class AdBlockVpnService : VpnService() {
    @Volatile private var tun: ParcelFileDescriptor? = null
    @Volatile private var stopping = false
    private var worker: Thread? = null
    private val pool = Executors.newFixedThreadPool(8)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        if (tun == null) startFilter()
        return START_STICKY
    }

    override fun onRevoke() {
        // Запущен основной туннель или другой VPN — локальный фильтр уступает.
        shutdown()
    }

    override fun onDestroy() {
        shutdown()
        pool.shutdownNow()
        super.onDestroy()
    }

    private fun startFilter() {
        val upstream = systemDns()
        val excluded = runCatching { runBlocking(Dispatchers.IO) { AppRouting.localExcluded(applicationContext) } }
            .getOrDefault(emptySet())
        val builder = Builder()
            .setSession("MRTT AdBlock")
            .setMtu(MTU)
            .addAddress(CLIENT_IP, 32)
            .addDnsServer(DNS_IP)
            .addRoute(DNS_IP, 32)
            .setBlocking(true)
        for (pkg in excluded + packageName) {
            runCatching { builder.addDisallowedApplication(pkg) }
        }
        val fd = runCatching { builder.establish() }.getOrNull()
        if (fd == null) {
            Log.w(TAG, "establish() вернул null — нет разрешения VPN")
            running.value = false
            stopSelf()
            return
        }
        tun = fd
        stopping = false
        blocked.value = 0
        running.value = true
        worker = Thread({ loop(fd, upstream) }, "mrtt-adblock-dns").also { it.isDaemon = true; it.start() }
    }

    private fun systemDns(): InetAddress {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val found = runCatching {
            cm.getLinkProperties(cm.activeNetwork)?.dnsServers?.firstOrNull { it.address.size == 4 }
        }.getOrNull()
        return found ?: InetAddress.getByName("1.1.1.1")
    }

    private fun loop(fd: ParcelFileDescriptor, upstream: InetAddress) {
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val activeFile = AdBlock(filesDir).active
        var rules = DnsRules.EMPTY
        var stamp = -1L
        val buf = ByteArray(32_767)
        try {
            while (!stopping) {
                val n = input.read(buf)
                if (n <= 0) continue
                val modified = if (activeFile.isFile) activeFile.lastModified() xor activeFile.length() else 0L
                if (modified != stamp) {
                    rules = DnsRules.load(activeFile)
                    stamp = modified
                }
                val query = parseQuery(buf, n) ?: continue
                val domain = questionDomain(query.dns)
                if (domain != null && rules.matches(domain)) {
                    blocked.value = blocked.value + 1
                    val reply = nxdomain(query.dns)
                    synchronized(output) { output.write(buildPacket(query, reply)) }
                } else {
                    val fixedRules = query
                    pool.execute { forward(fixedRules, upstream, output) }
                }
            }
        } catch (e: Exception) {
            if (!stopping) Log.w(TAG, "DNS loop stopped: $e")
        } finally {
            if (!stopping) shutdown()
        }
    }

    private fun forward(query: Query, upstream: InetAddress, output: FileOutputStream) {
        runCatching {
            DatagramSocket().use { socket ->
                protect(socket)
                socket.soTimeout = 4_000
                socket.connect(upstream, 53)
                socket.send(DatagramPacket(query.dns, query.dns.size))
                val response = ByteArray(4096)
                val packet = DatagramPacket(response, response.size)
                socket.receive(packet)
                var data = response.copyOf(packet.length)
                if (data.size > MTU - 28) {
                    data = data.copyOf(MTU - 28)
                    data[2] = (data[2].toInt() or 0x02).toByte() // TC: ответ усечён
                }
                synchronized(output) { output.write(buildPacket(query, data)) }
            }
        }
    }

    private class Query(val src: ByteArray, val srcPort: Int, val dns: ByteArray)

    private fun parseQuery(p: ByteArray, n: Int): Query? {
        if (n < 28 || (p[0].toInt() shr 4) != 4 || p[9].toInt() != 17) return null
        val ihl = (p[0].toInt() and 0x0f) * 4
        if (ihl < 20 || n < ihl + 8 + 12) return null
        val dst = p.copyOfRange(16, 20)
        if (!dst.contentEquals(DNS_BYTES)) return null
        val dstPort = ((p[ihl + 2].toInt() and 0xff) shl 8) or (p[ihl + 3].toInt() and 0xff)
        if (dstPort != 53) return null
        val srcPort = ((p[ihl].toInt() and 0xff) shl 8) or (p[ihl + 1].toInt() and 0xff)
        return Query(p.copyOfRange(12, 16), srcPort, p.copyOfRange(ihl + 8, n))
    }

    /** Имя из первого вопроса DNS; null — запрос нестандартный, его просто пересылаем. */
    private fun questionDomain(dns: ByteArray): String? {
        if (dns.size < 17 || ((dns[4].toInt() and 0xff) shl 8 or (dns[5].toInt() and 0xff)) < 1) return null
        var pos = 12
        val sb = StringBuilder()
        while (pos < dns.size) {
            val len = dns[pos].toInt() and 0xff
            pos++
            if (len == 0) return sb.toString().takeIf { it.isNotEmpty() }
            if (len > 63 || pos + len > dns.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(dns, pos, len, Charsets.US_ASCII))
            pos += len
        }
        return null
    }

    private fun nxdomain(dns: ByteArray): ByteArray {
        var pos = 12
        while (pos < dns.size && dns[pos].toInt() != 0) pos += (dns[pos].toInt() and 0xff) + 1
        val end = minOf(pos + 5, dns.size) // нулевая метка + QTYPE + QCLASS
        val reply = dns.copyOf(end)
        reply[2] = (0x80 or (dns[2].toInt() and 0x01)).toByte() // QR, RD из запроса
        reply[3] = 0x83.toByte() // RA + NXDOMAIN
        reply[4] = 0; reply[5] = 1 // QDCOUNT
        for (i in 6..11) reply[i] = 0
        return reply
    }

    private fun buildPacket(query: Query, dns: ByteArray): ByteArray {
        val total = 28 + dns.size
        val out = ByteArray(total)
        out[0] = 0x45
        out[2] = (total shr 8).toByte(); out[3] = total.toByte()
        out[6] = 0x40 // DF
        out[8] = 64
        out[9] = 17
        DNS_BYTES.copyInto(out, 12)
        query.src.copyInto(out, 16)
        var sum = 0
        for (i in 0 until 20 step 2) sum += ((out[i].toInt() and 0xff) shl 8) or (out[i + 1].toInt() and 0xff)
        while (sum > 0xffff) sum = (sum and 0xffff) + (sum shr 16)
        val checksum = sum.inv() and 0xffff
        out[10] = (checksum shr 8).toByte(); out[11] = checksum.toByte()
        out[20] = 0; out[21] = 53
        out[22] = (query.srcPort shr 8).toByte(); out[23] = query.srcPort.toByte()
        val udp = 8 + dns.size
        out[24] = (udp shr 8).toByte(); out[25] = udp.toByte()
        dns.copyInto(out, 28)
        return out
    }

    private fun shutdown() {
        stopping = true
        running.value = false
        runCatching { tun?.close() }
        tun = null
        runCatching { stopSelf() }
    }

    companion object {
        private const val TAG = "AdBlockVpn"
        const val ACTION_STOP = "com.mrtt.client.ADBLOCK_STOP"
        private const val CLIENT_IP = "10.111.222.1"
        private const val DNS_IP = "10.111.222.2"
        private val DNS_BYTES = byteArrayOf(10, 111, 222.toByte(), 2)
        private const val MTU = 1500

        val running = MutableStateFlow(false)
        val blocked = MutableStateFlow(0L)

        /** Intent разрешения VPN или null, если оно уже выдано. */
        fun permissionIntent(context: Context): Intent? = prepare(context)

        fun start(context: Context) {
            context.startService(Intent(context, AdBlockVpnService::class.java))
        }

        fun stop(context: Context) {
            if (running.value) {
                context.startService(Intent(context, AdBlockVpnService::class.java).setAction(ACTION_STOP))
            }
        }
    }
}
