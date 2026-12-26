package com.example.services

import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.data.local.PolicyPreferences
import com.example.data.local.SafeNestDatabase
import com.example.data.local.SafetyAlertEntity
import com.example.data.local.WebBlockLogEntity
import com.example.data.remote.FirebaseSyncRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight local on-device DNS sinkhole VPN that captures only DNS queries (routed to
 * 10.88.0.1/32), inspects queried domains against Adult/Gambling/Custom blacklists,
 * sinkholes blocked domains with NXDOMAIN, and forwards allowed queries to 1.1.1.1:53.
 */
class DnsVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var packetLoopJob: Job? = null
    private val recentDomainAlerts = ConcurrentHashMap<String, Long>()

    companion object {
        private const val TAG = "DnsVpnService"
        const val ACTION_START = "com.example.services.DNS_VPN_START"
        const val ACTION_STOP = "com.example.services.DNS_VPN_STOP"
        private const val VPN_ADDRESS = "10.88.0.2"
        private const val VPN_DNS = "10.88.0.1"
        private const val UPSTREAM_DNS = "1.1.1.1"
        private const val DNS_PORT = 53

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
        }
        startForegroundSafe()
        startVpnTunnel()
        return START_STICKY
    }

    private fun startForegroundSafe() {
        val notification = NotificationHelper.buildProtectionNotification(
            applicationContext,
            "Family Protection Active · Local DNS Web Filter running"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NotificationHelper.ID_DNS_VPN,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NotificationHelper.ID_DNS_VPN, notification)
        }
    }

    private fun startVpnTunnel() {
        if (tunInterface != null) return
        try {
            val builder = Builder()
                .setSession("SafeNest DNS Guard")
                .addAddress(VPN_ADDRESS, 32)
                .addDnsServer(VPN_DNS)
                .addRoute(VPN_DNS, 32)
                .setMtu(1500)

            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: Exception) {
            }

            tunInterface = builder.establish()
            if (tunInterface == null) {
                Log.w(TAG, "VPN interface establish returned null — user consent missing")
                stopSelf()
                return
            }
            isRunning = true
            startPacketInspectionLoop(tunInterface!!)
            Log.i(TAG, "SafeNest DNS sinkhole VPN started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start DNS VPN: ${e.message}", e)
            stopVpn()
        }
    }

    private fun startPacketInspectionLoop(pfd: ParcelFileDescriptor) {
        packetLoopJob?.cancel()
        packetLoopJob = serviceScope.launch {
            val input = FileInputStream(pfd.fileDescriptor)
            val output = FileOutputStream(pfd.fileDescriptor)
            val db = SafeNestDatabase.getInstance(applicationContext)
            val policyPrefs = PolicyPreferences(applicationContext)
            val syncRepo = try { FirebaseSyncRepository(applicationContext) } catch (_: Exception) { null }
            val buffer = ByteArray(32767)

            while (isActive && tunInterface != null) {
                val length = try {
                    input.read(buffer)
                } catch (_: Exception) {
                    break
                }
                if (length <= 28) continue

                val packet = buffer.copyOf(length)
                // Only process IPv4 UDP packets destined to port 53
                val version = (packet[0].toInt() ushr 4) and 0x0F
                if (version != 4) continue
                val ihl = (packet[0].toInt() and 0x0F) * 4
                val protocol = packet[9].toInt() and 0xFF
                if (protocol != 17 || length < ihl + 8) continue

                val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
                if (dstPort != DNS_PORT) continue

                val dnsOffset = ihl + 8
                val dnsPayload = packet.copyOfRange(dnsOffset, length)
                val domain = parseDnsQueryDomain(dnsPayload) ?: continue
                val policy = policyPrefs.getSnapshot()
                val verdict = SafeNestDomainRules.evaluateDomain(domain, policy)

                val dnsResponse: ByteArray? = if (verdict.blocked) {
                    logBlockedDnsDomain(db, syncRepo, domain, verdict.reason)
                    buildNxDomainResponse(dnsPayload)
                } else {
                    forwardDnsUpstream(dnsPayload)
                }

                if (dnsResponse != null) {
                    val replyIpPacket = buildIpv4UdpReply(packet, ihl, dnsResponse)
                    try {
                        output.write(replyIpPacket)
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }
    }

    private suspend fun logBlockedDnsDomain(
        db: SafeNestDatabase,
        syncRepo: FirebaseSyncRepository?,
        domain: String,
        reason: String
    ) {
        val now = System.currentTimeMillis()
        db.webBlockLogDao().insert(
            WebBlockLogEntity(
                domain = domain,
                source = "DNS_VPN",
                reason = reason,
                blocked = true,
                timestamp = now
            )
        )
        val lastAlert = recentDomainAlerts[domain] ?: 0L
        if (now - lastAlert > 60_000L) {
            recentDomainAlerts[domain] = now
            val alertId = "dns_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            db.safetyAlertDao().upsert(
                SafetyAlertEntity(
                    id = alertId,
                    category = "WEB_BLOCKED",
                    severity = "WARNING",
                    title = "DNS blocked: $domain",
                    detail = "Blocked device-wide DNS lookup for $domain ($reason).",
                    sourceApp = "DNS VPN Filter",
                    acknowledged = false,
                    timestamp = now,
                    synced = false
                )
            )
            if (syncRepo != null && syncRepo.isSignedIn()) {
                val res = syncRepo.pushAlert(
                    alertId = alertId,
                    category = "WEB_BLOCKED",
                    severity = "WARNING",
                    title = "DNS blocked: $domain",
                    detail = "Blocked device-wide DNS lookup for $domain ($reason).",
                    sourceApp = "DNS VPN Filter",
                    eventEpochMs = now
                )
                if (res.isSuccess) db.safetyAlertDao().markSynced(alertId)
            }
        }
    }

    private fun forwardDnsUpstream(query: ByteArray): ByteArray? {
        return try {
            DatagramSocket().use { socket ->
                protect(socket)
                socket.soTimeout = 2500
                val upstreamAddr = InetAddress.getByName(UPSTREAM_DNS)
                socket.send(DatagramPacket(query, query.size, upstreamAddr, DNS_PORT))
                val respBuf = ByteArray(1024)
                val respPacket = DatagramPacket(respBuf, respBuf.size)
                socket.receive(respPacket)
                respBuf.copyOf(respPacket.length)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseDnsQueryDomain(dns: ByteArray): String? {
        if (dns.size < 13) return null
        val labels = mutableListOf<String>()
        var idx = 12
        while (idx < dns.size) {
            val len = dns[idx].toInt() and 0xFF
            if (len == 0) break
            if ((len and 0xC0) != 0 || idx + 1 + len > dns.size) return null
            labels.add(String(dns, idx + 1, len, Charsets.US_ASCII))
            idx += 1 + len
        }
        return if (labels.isEmpty()) null else labels.joinToString(".").lowercase()
    }

    private fun buildNxDomainResponse(query: ByteArray): ByteArray {
        val resp = query.copyOf()
        if (resp.size >= 12) {
            // QR=1 (response), RD copied, RA=1, RCODE=3 (NXDOMAIN)
            resp[2] = ((resp[2].toInt() or 0x80) and 0xFF).toByte()
            resp[3] = 0x83.toByte()
            resp[6] = 0
            resp[7] = 0
            resp[8] = 0
            resp[9] = 0
            resp[10] = 0
            resp[11] = 0
        }
        return resp
    }

    private fun buildIpv4UdpReply(requestPacket: ByteArray, ihl: Int, dnsResponse: ByteArray): ByteArray {
        val udpLen = 8 + dnsResponse.size
        val totalLen = 20 + udpLen
        val out = ByteArray(totalLen)

        // IPv4 header (20 bytes)
        out[0] = 0x45.toByte()
        out[1] = 0x00
        out[2] = ((totalLen ushr 8) and 0xFF).toByte()
        out[3] = (totalLen and 0xFF).toByte()
        out[4] = requestPacket[4]
        out[5] = requestPacket[5]
        out[6] = 0x40
        out[7] = 0x00
        out[8] = 64
        out[9] = 17 // UDP
        // Swap source and destination IPs
        System.arraycopy(requestPacket, 16, out, 12, 4)
        System.arraycopy(requestPacket, 12, out, 16, 4)

        val ipChecksum = computeChecksum(out, 0, 20)
        out[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        out[11] = (ipChecksum and 0xFF).toByte()

        // UDP header (swap src/dst ports)
        out[20] = requestPacket[ihl + 2]
        out[21] = requestPacket[ihl + 3]
        out[22] = requestPacket[ihl]
        out[23] = requestPacket[ihl + 1]
        out[24] = ((udpLen ushr 8) and 0xFF).toByte()
        out[25] = (udpLen and 0xFF).toByte()
        out[26] = 0
        out[27] = 0 // UDP checksum optional in IPv4

        System.arraycopy(dnsResponse, 0, out, 28, dnsResponse.size)
        return out
    }

    private fun computeChecksum(buf: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        while (i < offset + length) {
            val word = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun stopVpn() {
        isRunning = false
        packetLoopJob?.cancel()
        try {
            tunInterface?.close()
        } catch (_: Exception) {
        }
        tunInterface = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        packetLoopJob?.cancel()
        try {
            tunInterface?.close()
        } catch (_: Exception) {
        }
        tunInterface = null
        serviceScope.cancel()
    }
}
