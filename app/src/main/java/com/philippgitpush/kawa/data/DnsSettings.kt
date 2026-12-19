package com.philippgitpush.kawa.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf
import com.philippgitpush.kawa.KawaApp
import okhttp3.Dns
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom

@Immutable
data class DnsPreset(
    val id: String,
    val name: String,
    val servers: List<String>,
) {
    val detail: String
        get() = if (servers.isEmpty()) t("dns.from_device_network") else servers.joinToString(" · ")
}

/**
 * App-wide DNS resolver choice. All HTTP traffic (sources, hosters, playback, covers) goes
 * through [Net]'s OkHttp clients, which are wired to [dns]. The resolver reads the active preset
 * at lookup time, so switching providers applies to new connections without rebuilding clients.
 */
object DnsSettings {
    private const val PREFS = "kawa_dns"
    private const val KEY_PRESET = "preset"
    private const val LOOKUP_TIMEOUT_MS = 1_800L
    private const val DNS_CACHE_MIN_MS = 30_000L
    private const val DNS_CACHE_MAX_MS = 300_000L
    private const val DNS_CACHE_CAPACITY = 512
    private const val TYPE_A = 1
    private const val TYPE_AAAA = 28
    private const val CLASS_IN = 1
    private const val RCODE_NOERROR = 0
    private const val RCODE_NXDOMAIN = 3

    val presets: List<DnsPreset> = listOf(
        DnsPreset("system", "System", emptyList()),
        DnsPreset("cloudflare", "Cloudflare", listOf("1.1.1.1", "1.0.0.1")),
        DnsPreset("cloudflare_family", "Cloudflare Family", listOf("1.1.1.2", "1.0.0.2")),
        DnsPreset("google", "Google", listOf("8.8.8.8", "8.8.4.4")),
        DnsPreset("quad9", "Quad9", listOf("9.9.9.9", "149.112.112.112")),
        DnsPreset("adguard", "AdGuard", listOf("94.140.14.14", "94.140.15.15")),
        DnsPreset("adguard_family", "AdGuard Family", listOf("94.140.14.15", "94.140.15.16")),
        DnsPreset("opendns", "OpenDNS", listOf("208.67.222.222", "208.67.220.220")),
        DnsPreset("opendns_family", "OpenDNS FamilyShield", listOf("208.67.222.123", "208.67.220.123")),
        DnsPreset("mullvad", "Mullvad", listOf("194.242.2.2", "194.242.2.3")),
    )

    private val prefs by lazy {
        KawaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    @Volatile
    private var loaded = false

    @Volatile
    private var currentId: String = "system"
    val selectedId = mutableStateOf("system")

    private data class CachedLookup(val expiresAt: Long, val addresses: List<InetAddress>)
    private data class DnsRecord(val address: InetAddress, val ttlSeconds: Long)
    private data class ServerAnswer(val responded: Boolean, val records: List<DnsRecord>, val rcode: Int)
    private data class ParsedResponse(val rcode: Int, val records: List<DnsRecord>)

    private val cache = ConcurrentHashMap<String, CachedLookup>()

    fun load() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            val stored = runCatching { prefs.getString(KEY_PRESET, "system") }.getOrNull()
            if (stored != null && presets.any { it.id == stored }) {
                currentId = stored
                selectedId.value = stored
            }
        }
    }

    fun presetById(id: String): DnsPreset =
        presets.firstOrNull { it.id == id } ?: presets.first()

    fun selected(): DnsPreset {
        load()
        return presetById(currentId)
    }

    fun select(id: String) {
        if (presets.none { it.id == id }) return
        load()
        if (currentId == id) return
        currentId = id
        selectedId.value = id
        runCatching { prefs.edit().putString(KEY_PRESET, id).apply() }
        cache.clear()
        Net.evictConnections()
    }

    val dns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val preset = selected()
            if (preset.servers.isEmpty() || isIpLiteral(hostname) || isLocalName(hostname)) {
                return Dns.SYSTEM.lookup(hostname)
            }
            return try {
                lookupCustom(hostname, preset)
            } catch (e: UnknownHostException) {
                throw e
            } catch (e: Exception) {
                // Never break network access because of an unexpected resolver hiccup.
                Dns.SYSTEM.lookup(hostname)
            }
        }
    }

    private fun lookupCustom(hostname: String, preset: DnsPreset): List<InetAddress> {
        val key = preset.id + "|" + hostname.lowercase()
        val now = System.currentTimeMillis()
        cache[key]?.let { hit ->
            if (hit.expiresAt > now) return hit.addresses
            cache.remove(key, hit)
        }

        var respondedAny = false
        var records: List<DnsRecord> = emptyList()
        for (server in preset.servers) {
            val answer = queryServer(server, hostname)
            if (!answer.responded) continue
            respondedAny = true
            if (answer.records.isNotEmpty()) {
                records = answer.records
                break
            }
            if (answer.rcode == RCODE_NXDOMAIN) {
                throw UnknownHostException(t("dns.host_not_found", hostname))
            }
        }

        if (!respondedAny) {
            // Custom UDP DNS is unreachable (e.g. blocked on this network). Keep the app working
            // with the system resolver instead of failing every request.
            val fallback = Dns.SYSTEM.lookup(hostname)
            if (fallback.isNotEmpty()) putCache(key, now + 30_000L, fallback)
            return fallback
        }

        val addresses = records.map { it.address }.distinct()
        if (addresses.isEmpty()) {
            throw UnknownHostException(t("dns.no_response", hostname))
        }
        val minTtlSeconds = records.minOfOrNull { it.ttlSeconds } ?: 60L
        val ttlMs = (minTtlSeconds * 1000L).coerceIn(DNS_CACHE_MIN_MS, DNS_CACHE_MAX_MS)
        putCache(key, now + ttlMs, addresses)
        return addresses
    }

    private fun putCache(key: String, expiresAt: Long, addresses: List<InetAddress>) {
        if (cache.size >= DNS_CACHE_CAPACITY) cache.clear()
        cache[key] = CachedLookup(expiresAt, addresses)
    }

    private fun queryServer(server: String, hostname: String): ServerAnswer {
        val serverAddress = try {
            InetAddress.getByName(server)
        } catch (e: Exception) {
            return ServerAnswer(false, emptyList(), -1)
        }
        val socket = try {
            DatagramSocket()
        } catch (e: Exception) {
            return ServerAnswer(false, emptyList(), -1)
        }
        return try {
            socket.connect(serverAddress, 53)
            val idA = nextQueryId()
            var idAaaa = nextQueryId()
            while (idAaaa == idA) idAaaa = nextQueryId()
            val queryA = buildQuery(idA, hostname, TYPE_A)
            val queryAaaa = buildQuery(idAaaa, hostname, TYPE_AAAA)
            socket.send(DatagramPacket(queryA, queryA.size))
            socket.send(DatagramPacket(queryAaaa, queryAaaa.size))

            val pending = HashSet<Int>(2)
            pending.add(idA)
            pending.add(idAaaa)
            val records = ArrayList<DnsRecord>()
            var responded = false
            var rcode = -1
            val deadline = System.nanoTime() + LOOKUP_TIMEOUT_MS * 1_000_000L
            while (pending.isNotEmpty()) {
                val remainingMs = (deadline - System.nanoTime()) / 1_000_000L
                if (remainingMs <= 0L) break
                // Once the first answer arrives, don't wait long for the second record type.
                val waitMs = if (responded) remainingMs.coerceAtMost(300L) else remainingMs
                socket.soTimeout = waitMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                val buffer = ByteArray(1500)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (e: SocketTimeoutException) {
                    break
                } catch (e: IOException) {
                    break
                }
                val length = packet.length
                if (length < 12) continue
                val responseId = ((buffer[0].toInt() and 0xFF) shl 8) or (buffer[1].toInt() and 0xFF)
                if (!pending.remove(responseId)) continue
                val parsed = parseResponse(buffer, length, responseId, hostname) ?: continue
                responded = true
                if (rcode == -1 || parsed.rcode == RCODE_NOERROR) rcode = parsed.rcode
                records.addAll(parsed.records)
            }
            ServerAnswer(responded, records, rcode)
        } catch (e: Exception) {
            ServerAnswer(false, emptyList(), -1)
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun parseResponse(
        data: ByteArray,
        length: Int,
        expectedId: Int,
        hostname: String,
    ): ParsedResponse? {
        if (length < 12) return null
        fun u8(index: Int): Int = data[index].toInt() and 0xFF
        fun u16(index: Int): Int = (u8(index) shl 8) or u8(index + 1)

        if (u16(0) != expectedId) return null
        val flags = u16(2)
        if ((flags and 0x8000) == 0) return null
        if ((flags and 0x0200) != 0) return null
        val rcode = flags and 0x000F
        val questionCount = u16(4)
        val answerCount = u16(6)
        var pos = 12
        repeat(questionCount) {
            pos = skipName(data, length, pos)
            if (pos + 4 > length) return ParsedResponse(rcode, emptyList())
            pos += 4
        }
        val records = ArrayList<DnsRecord>()
        repeat(answerCount) {
            pos = skipName(data, length, pos)
            if (pos + 10 > length) return ParsedResponse(rcode, records)
            val type = u16(pos)
            val clazz = u16(pos + 2)
            val ttl = (u16(pos + 4).toLong() shl 16) or u16(pos + 6).toLong()
            val rdLength = u16(pos + 8)
            pos += 10
            if (pos + rdLength > length) return ParsedResponse(rcode, records)
            val isIPv4 = type == TYPE_A && rdLength == 4
            val isIPv6 = type == TYPE_AAAA && rdLength == 16
            if (clazz == CLASS_IN && (isIPv4 || isIPv6)) {
                val raw = data.copyOfRange(pos, pos + rdLength)
                val address = runCatching { InetAddress.getByAddress(hostname, raw) }.getOrNull()
                if (address != null) records.add(DnsRecord(address, ttl))
            }
            pos += rdLength
        }
        return ParsedResponse(rcode, records)
    }

    private fun skipName(data: ByteArray, length: Int, start: Int): Int {
        var pos = start
        var steps = 0
        while (pos < length && steps++ < 128) {
            val len = data[pos].toInt() and 0xFF
            when {
                len == 0 -> return pos + 1
                (len and 0xC0) == 0xC0 -> return pos + 2
                (len and 0xC0) != 0 -> return length
                else -> pos += len + 1
            }
        }
        return length
    }

    private fun buildQuery(id: Int, hostname: String, type: Int): ByteArray {
        val out = ByteArrayOutputStream(64)
        fun write16(value: Int) {
            out.write((value ushr 8) and 0xFF)
            out.write(value and 0xFF)
        }
        write16(id)
        write16(0x0100) // standard query, recursion desired
        write16(1) // questions
        write16(0) // answers
        write16(0) // authority
        write16(0) // additional
        val clean = hostname.trimEnd('.')
        for (label in clean.split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            require(bytes.isNotEmpty() && bytes.size <= 63) { "Invalid hostname" }
            out.write(bytes.size)
            out.write(bytes, 0, bytes.size)
        }
        out.write(0)
        write16(type)
        write16(CLASS_IN)
        return out.toByteArray()
    }

    private fun nextQueryId(): Int = ThreadLocalRandom.current().nextInt(0x10000)

    private fun isIpLiteral(hostname: String): Boolean {
        if (hostname.isEmpty()) return false
        if (hostname.contains(':')) return true
        val parts = hostname.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } &&
                    (part.toIntOrNull() ?: 999) <= 255
        }
    }

    private fun isLocalName(hostname: String): Boolean {
        val lower = hostname.trimEnd('.').lowercase()
        return lower == "localhost" ||
                lower.endsWith(".local") ||
                lower.endsWith(".lan") ||
                lower.endsWith(".home.arpa")
    }
}
