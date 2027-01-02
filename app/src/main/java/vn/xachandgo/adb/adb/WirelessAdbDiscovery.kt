package vn.xachandgo.adb.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

enum class AdbServiceType(val nsdType: String) {
    TLS_PAIRING("_adb-tls-pairing._tcp."),
    TLS_CONNECT("_adb-tls-connect._tcp.")
}

data class DiscoveredAdbEndpoint(
    val serviceType: AdbServiceType,
    val host: String,
    val port: Int,
    val serviceName: String = "",
    val discoveredAtMs: Long = System.currentTimeMillis()
)

data class DiscoveredAdbState(
    val pairingEndpoint: DiscoveredAdbEndpoint? = null,
    val connectEndpoint: DiscoveredAdbEndpoint? = null,
    val isScanningPairing: Boolean = false,
    val isScanningConnect: Boolean = false
)

/**
 * Pure helper validating and selecting reachable loopback/local host candidates from mDNS results.
 * Fixes libadb-android's AdbMdns bug where `ServerSocket.bind(127.0.0.1)` falsely rejected daemons
 * bound on the device's Wi-Fi interface IP.
 */
object LocalEndpointSelector {

    fun stripIpv6Zone(address: String): String =
        address.substringBefore('%').trim()

    fun isLocalHostAddress(
        candidateAddress: String?,
        localAddresses: Set<String>
    ): Boolean {
        if (candidateAddress.isNullOrBlank()) return false
        val normalized = stripIpv6Zone(candidateAddress)
        if (normalized == "127.0.0.1" || normalized == "::1" || normalized.equals("localhost", ignoreCase = true)) {
            return true
        }
        return localAddresses.any { stripIpv6Zone(it).equals(normalized, ignoreCase = true) }
    }

    fun collectLocalInterfaceAddresses(): Set<String> {
        val result = linkedSetOf("127.0.0.1", "::1")
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    addr.hostAddress?.let { result += stripIpv6Zone(it) }
                }
            }
        }
        return result
    }

    fun buildConnectCandidates(resolvedHost: String?, preferLoopback: Boolean = true): List<String> {
        val clean = resolvedHost?.let { stripIpv6Zone(it) }?.takeIf { it.isNotBlank() }
        return if (preferLoopback) {
            listOfNotNull("127.0.0.1", clean).distinct()
        } else {
            listOfNotNull(clean, "127.0.0.1").distinct()
        }
    }

    fun probeReachableHost(
        candidates: List<String>,
        port: Int,
        timeoutMs: Int = 450
    ): String? {
        if (port !in 1..65535) return null
        for (host in candidates) {
            val reachable = runCatching {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(host, port), timeoutMs)
                    true
                }
            }.getOrDefault(false)
            if (reachable) return host
        }
        return null
    }
}

interface WirelessDiscoveryGateway {
    val state: StateFlow<DiscoveredAdbState>
    fun startDiscovery(includePairing: Boolean = true, includeConnect: Boolean = true)
    fun acquire(owner: String, includePairing: Boolean = true, includeConnect: Boolean = true) {
        startDiscovery(includePairing = includePairing, includeConnect = includeConnect)
    }
    fun release(owner: String) {
        stopDiscovery()
    }
    fun refreshConnectDiscovery() {}
    fun stopDiscovery()
}

/**
 * Resilient mDNS (NsdManager) service discovery for Android 11+ Wireless Debugging.
 * Serializes `resolveService` callbacks (preventing older Android NsdManager busy errors),
 * reference-counts owners and `WifiManager.MulticastLock`, offloads TCP probes onto IO,
 * and validates local interface + TCP reachability for both `_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp`.
 */
class WirelessAdbDiscovery(
    context: Context,
    private val localAddressesProvider: () -> Set<String> = { LocalEndpointSelector.collectLocalInterfaceAddresses() },
    private val reachabilityProbe: (List<String>, Int) -> String? = { hosts, port ->
        LocalEndpointSelector.probeReachableHost(hosts, port)
    },
    probeDispatcher: CoroutineDispatcher = Dispatchers.IO
) : WirelessDiscoveryGateway {

    private data class QueuedResolve(
        val type: AdbServiceType,
        val info: NsdServiceInfo,
        val generation: Long,
        val serviceKey: String
    )

    internal interface NsdOps {
        fun discoverServices(
            serviceType: String,
            protocolType: Int,
            listener: NsdManager.DiscoveryListener
        )

        fun stopServiceDiscovery(listener: NsdManager.DiscoveryListener)

        fun resolveService(
            serviceInfo: NsdServiceInfo,
            listener: NsdManager.ResolveListener
        )
    }

    private val appContext = context.applicationContext
    private val nsdManager: NsdManager? by lazy {
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }
    private val realNsdOps: NsdOps? by lazy {
        nsdManager?.let { manager ->
            object : NsdOps {
                override fun discoverServices(
                    serviceType: String,
                    protocolType: Int,
                    listener: NsdManager.DiscoveryListener
                ) = manager.discoverServices(serviceType, protocolType, listener)

                override fun stopServiceDiscovery(listener: NsdManager.DiscoveryListener) =
                    manager.stopServiceDiscovery(listener)

                @Suppress("DEPRECATION")
                override fun resolveService(
                    serviceInfo: NsdServiceInfo,
                    listener: NsdManager.ResolveListener
                ) = manager.resolveService(serviceInfo, listener)
            }
        }
    }
    internal var nsdOpsOverride: NsdOps? = null

    private fun currentNsdOps(): NsdOps? = nsdOpsOverride ?: realNsdOps
    private val multicastLock: WifiManager.MulticastLock? by lazy {
        runCatching {
            val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.createMulticastLock("xach_and_go_adb_mdns")?.apply {
                setReferenceCounted(true)
            }
        }.getOrNull()
    }

    private val probeScope = CoroutineScope(SupervisorJob() + probeDispatcher)

    private val _state = MutableStateFlow(DiscoveredAdbState())
    override val state: StateFlow<DiscoveredAdbState> = _state.asStateFlow()

    private val resolveQueue = ConcurrentLinkedQueue<QueuedResolve>()
    private val queuedServiceKeys = ConcurrentHashMap.newKeySet<String>()
    private val lostServiceKeys = ConcurrentHashMap.newKeySet<String>()
    private val resolveTokenSeq = AtomicLong(0L)
    private val activeResolveToken = AtomicLong(0L)

    private val pairingGeneration = AtomicLong(0L)
    private val connectGeneration = AtomicLong(0L)

    private val activeOwners = linkedMapOf<String, Pair<Boolean, Boolean>>()
    private var multicastLockHeld = false

    private var pairingListener: NsdManager.DiscoveryListener? = null
    private var connectListener: NsdManager.DiscoveryListener? = null

    internal val activeOwnerCount: Int
        @Synchronized get() = activeOwners.size

    internal fun isOwnerActive(owner: String): Boolean =
        synchronized(this) { activeOwners.containsKey(owner) }

    @Synchronized
    override fun acquire(owner: String, includePairing: Boolean, includeConnect: Boolean) {
        val existing = activeOwners[owner]
        val mergedPairing = (existing?.first == true) || includePairing
        val mergedConnect = (existing?.second == true) || includeConnect
        activeOwners[owner] = mergedPairing to mergedConnect
        reconcileDiscoveryLocked()
    }

    @Synchronized
    override fun release(owner: String) {
        activeOwners.remove(owner)
        reconcileDiscoveryLocked()
    }

    @Synchronized
    override fun startDiscovery(includePairing: Boolean, includeConnect: Boolean) {
        acquire(DEFAULT_OWNER, includePairing = includePairing, includeConnect = includeConnect)
    }

    @Synchronized
    override fun refreshConnectDiscovery() {
        stopTypeLocked(AdbServiceType.TLS_CONNECT, clearEndpoint = true)
        val wantConnect = activeOwners.values.any { it.second }
        if (!wantConnect) {
            activeOwners[DEFAULT_OWNER] = (activeOwners[DEFAULT_OWNER]?.first == true) to true
        }
        reconcileDiscoveryLocked()
    }

    @Synchronized
    override fun stopDiscovery() {
        release(DEFAULT_OWNER)
    }

    @Synchronized
    private fun reconcileDiscoveryLocked() {
        val wantPairing = activeOwners.values.any { it.first }
        val wantConnect = activeOwners.values.any { it.second }

        if (!wantPairing && !wantConnect) {
            stopTypeLocked(AdbServiceType.TLS_PAIRING, clearEndpoint = false)
            stopTypeLocked(AdbServiceType.TLS_CONNECT, clearEndpoint = false)
            resolveQueue.clear()
            queuedServiceKeys.clear()
            lostServiceKeys.clear()
            activeResolveToken.set(0L)
            releaseMulticastLockLocked()
            return
        }

        acquireMulticastLockLocked()

        if (wantPairing) {
            startTypeLocked(AdbServiceType.TLS_PAIRING)
        } else {
            stopTypeLocked(AdbServiceType.TLS_PAIRING, clearEndpoint = false)
        }

        if (wantConnect) {
            startTypeLocked(AdbServiceType.TLS_CONNECT)
        } else {
            stopTypeLocked(AdbServiceType.TLS_CONNECT, clearEndpoint = false)
        }
    }

    private fun startTypeLocked(type: AdbServiceType) {
        val ops = currentNsdOps() ?: return
        val existing = if (type == AdbServiceType.TLS_PAIRING) pairingListener else connectListener
        if (existing != null) return

        val gen = generationCounter(type).incrementAndGet()
        val listener = createDiscoveryListener(type, gen)
        if (type == AdbServiceType.TLS_PAIRING) {
            pairingListener = listener
            _state.update { it.copy(isScanningPairing = true) }
        } else {
            connectListener = listener
            _state.update { it.copy(isScanningConnect = true) }
        }
        runCatching {
            ops.discoverServices(type.nsdType, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            if (generationCounter(type).get() == gen) {
                if (type == AdbServiceType.TLS_PAIRING) {
                    pairingListener = null
                    _state.update { it.copy(isScanningPairing = false) }
                } else {
                    connectListener = null
                    _state.update { it.copy(isScanningConnect = false) }
                }
            }
        }
    }

    private fun stopTypeLocked(type: AdbServiceType, clearEndpoint: Boolean) {
        val ops = currentNsdOps()
        generationCounter(type).incrementAndGet()
        val listener = if (type == AdbServiceType.TLS_PAIRING) {
            pairingListener.also { pairingListener = null }
        } else {
            connectListener.also { connectListener = null }
        }
        listener?.let {
            runCatching { ops?.stopServiceDiscovery(it) }
        }
        val prefix = "${type.name}:"
        lostServiceKeys.removeIf { it.startsWith(prefix) }
        queuedServiceKeys.removeIf { it.startsWith(prefix) }
        resolveQueue.removeIf { it.type == type }
        _state.update { cur ->
            when (type) {
                AdbServiceType.TLS_PAIRING -> cur.copy(
                    isScanningPairing = false,
                    pairingEndpoint = if (clearEndpoint) null else cur.pairingEndpoint
                )
                AdbServiceType.TLS_CONNECT -> cur.copy(
                    isScanningConnect = false,
                    connectEndpoint = if (clearEndpoint) null else cur.connectEndpoint
                )
            }
        }
    }

    private fun acquireMulticastLockLocked() {
        if (!multicastLockHeld) {
            runCatching {
                multicastLock?.acquire()
                multicastLockHeld = true
            }
        }
    }

    private fun releaseMulticastLockLocked() {
        if (multicastLockHeld) {
            runCatching {
                if (multicastLock?.isHeld == true) {
                    multicastLock?.release()
                }
            }
            multicastLockHeld = false
        }
    }

    private fun generationCounter(type: AdbServiceType): AtomicLong =
        if (type == AdbServiceType.TLS_PAIRING) pairingGeneration else connectGeneration

    private fun createDiscoveryListener(type: AdbServiceType, gen: Long): NsdManager.DiscoveryListener =
        object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (generationCounter(type).get() != gen) return
                val name = serviceInfo.serviceName.orEmpty()
                val key = serviceKey(type, name)
                if (name.isNotEmpty()) {
                    lostServiceKeys.remove(key)
                    if (!queuedServiceKeys.add(key)) return
                }
                resolveQueue.offer(QueuedResolve(type, serviceInfo, gen, key))
                drainResolveQueue()
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (generationCounter(type).get() != gen) return
                handleServiceLost(type, serviceInfo.serviceName)
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                synchronized(this@WirelessAdbDiscovery) {
                    if (generationCounter(type).get() != gen) return
                    if (type == AdbServiceType.TLS_PAIRING) pairingListener = null
                    if (type == AdbServiceType.TLS_CONNECT) connectListener = null
                }
                _state.update {
                    when (type) {
                        AdbServiceType.TLS_PAIRING -> it.copy(isScanningPairing = false)
                        AdbServiceType.TLS_CONNECT -> it.copy(isScanningConnect = false)
                    }
                }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }

    internal fun handleServiceLost(type: AdbServiceType, serviceName: String?) {
        val lostName = serviceName?.takeIf { it.isNotBlank() } ?: return
        val key = serviceKey(type, lostName)
        lostServiceKeys.add(key)
        queuedServiceKeys.remove(key)
        _state.update { cur ->
            when (type) {
                AdbServiceType.TLS_PAIRING -> if (cur.pairingEndpoint?.serviceName == lostName) {
                    cur.copy(pairingEndpoint = null)
                } else cur
                AdbServiceType.TLS_CONNECT -> if (cur.connectEndpoint?.serviceName == lostName) {
                    cur.copy(connectEndpoint = null)
                } else cur
            }
        }
    }

    private fun drainResolveQueue() {
        while (true) {
            if (activeResolveToken.get() != 0L) return
            val nextToken = resolveTokenSeq.incrementAndGet()
            if (!activeResolveToken.compareAndSet(0L, nextToken)) return

            val next = resolveQueue.poll()
            if (next == null) {
                activeResolveToken.compareAndSet(nextToken, 0L)
                if (resolveQueue.isEmpty()) return
                continue
            }
            if (next.info.serviceName.orEmpty().isNotEmpty()) {
                queuedServiceKeys.remove(next.serviceKey)
            }
            if (generationCounter(next.type).get() != next.generation ||
                (next.info.serviceName.orEmpty().isNotEmpty() && lostServiceKeys.contains(next.serviceKey))
            ) {
                activeResolveToken.compareAndSet(nextToken, 0L)
                continue
            }

            val ops = currentNsdOps()
            if (ops == null) {
                activeResolveToken.compareAndSet(nextToken, 0L)
                return
            }
            try {
                ops.resolveService(next.info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        finishResolve(nextToken)
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        if (generationCounter(next.type).get() == next.generation) {
                            val callbackGen = next.generation
                            probeScope.launch {
                                handleResolvedService(next.type, serviceInfo, expectedGeneration = callbackGen)
                            }
                        }
                        finishResolve(nextToken)
                    }
                })
                return
            } catch (_: Throwable) {
                activeResolveToken.compareAndSet(nextToken, 0L)
                // Continue draining remaining entries in queue.
            }
        }
    }

    private fun finishResolve(token: Long) {
        if (activeResolveToken.compareAndSet(token, 0L)) {
            drainResolveQueue()
        }
    }

    internal fun handleResolvedService(
        type: AdbServiceType,
        serviceInfo: NsdServiceInfo,
        expectedGeneration: Long? = null
    ) {
        if (expectedGeneration != null && generationCounter(type).get() != expectedGeneration) return
        val serviceName = serviceInfo.serviceName.orEmpty()
        val key = serviceKey(type, serviceName)
        if (serviceName.isNotEmpty() && lostServiceKeys.contains(key)) return

        val port = serviceInfo.port
        if (port !in 1..65535) return
        val resolvedAddr: InetAddress? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val addrs = serviceInfo.hostAddresses
            addrs.firstOrNull { it is Inet4Address } ?: addrs.firstOrNull() ?: @Suppress("DEPRECATION") serviceInfo.host
        } else {
            @Suppress("DEPRECATION")
            serviceInfo.host
        }
        val resolvedIp = resolvedAddr?.hostAddress?.let { LocalEndpointSelector.stripIpv6Zone(it) }
        val localSet = localAddressesProvider()
        if (!LocalEndpointSelector.isLocalHostAddress(resolvedIp, localSet)) {
            return
        }
        val preferLoopback = resolvedAddr is Inet4Address || resolvedIp == "127.0.0.1"
        val candidates = LocalEndpointSelector.buildConnectCandidates(resolvedIp, preferLoopback)
        val reachableHost = reachabilityProbe(candidates, port) ?: return

        // Re-check after blocking TCP probe so lost/stopped services cannot resurrect.
        if (expectedGeneration != null && generationCounter(type).get() != expectedGeneration) return
        if (serviceName.isNotEmpty() && lostServiceKeys.contains(key)) return

        val endpoint = DiscoveredAdbEndpoint(
            serviceType = type,
            host = reachableHost,
            port = port,
            serviceName = serviceName
        )
        _state.update { cur ->
            when (type) {
                AdbServiceType.TLS_PAIRING -> cur.copy(pairingEndpoint = endpoint)
                AdbServiceType.TLS_CONNECT -> cur.copy(connectEndpoint = endpoint)
            }
        }
    }

    private fun serviceKey(type: AdbServiceType, serviceName: String): String =
        "${type.name}:$serviceName"

    companion object {
        private const val DEFAULT_OWNER = "default"
    }
}
