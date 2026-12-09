package com.umbra.app.data.tor

import IPtProxy.Controller
import IPtProxy.OnTransportEvents
import android.content.Context
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The pluggable transports (obfs4, webtunnel, meek, Snowflake) the built-in Tor reaches bridges
 * through. Each listens on a loopback SOCKS port that Tor's `ClientTransportPlugin` lines point
 * at; they only ever carry Tor's own encrypted connection to its bridge.
 */
interface PluggableTransports {

    /**
     * Starts [transports] and returns the port each listens on; one that fails to start is left
     * out. Blocking (it binds the listeners), so call it off the main thread.
     */
    fun start(transports: Set<String>): Map<String, Int>

    fun stopAll()
}

/** [PluggableTransports] backed by IPtProxy (Lyrebird and Snowflake, compiled from Go). */
@Singleton
class IptProxyTransports @Inject constructor(
    @ApplicationContext private val context: Context
) : PluggableTransports {

    private val logger = UmbraLog.tag("UmbraTransports")
    // Only start()/stop() change it: IPtProxy's stopped callback arrives asynchronously and could
    // otherwise drop a transport that was restarted in the meantime.
    private val running = mutableSetOf<String>()

    // One controller per process, as IPtProxy requires; its state dir is fixed at creation.
    // No logging: IPtProxy's log file would sit on disk with bridge addresses in it.
    private val controller: Controller by lazy {
        val stateDir = File(context.noBackupFilesDir, "pt").apply { mkdirs() }
        Controller(stateDir.path, false, false, "ERROR", Events())
    }

    @Synchronized
    override fun start(transports: Set<String>): Map<String, Int> {
        (running - transports).forEach(::stopOne)
        return transports.mapNotNull { transport ->
            // Listed but not listening: it stopped on its own, so start it again.
            if (transport in running && portOf(transport) == null) stopOne(transport)
            if (transport !in running) {
                runCatching {
                    // Snowflake and meek find their own way out; no upstream proxy is set for any.
                    controller.start(transport, "")
                    running += transport
                }.onFailure {
                    logger.d { "Starting $transport failed: ${scrubThrowableMessageForLogs(it)}" }
                }
            }
            portOf(transport)?.let { transport to it }
        }.toMap()
    }

    @Synchronized
    override fun stopAll() {
        running.toList().forEach(::stopOne)
    }

    // The Go side can fail (or its native library fail to load): a transport without a port is
    // left out, and the caller fails closed, instead of the exception ending the process.
    private fun portOf(transport: String): Int? =
        runCatching { controller.port(transport) }.getOrNull()?.toInt()?.takeIf { it in 1..65535 }

    private fun stopOne(transport: String) {
        runCatching { controller.stop(transport) }
        running -= transport
    }

    private inner class Events : OnTransportEvents {
        override fun connected(name: String?) = Unit

        override fun error(name: String?, error: Exception?) {
            logger.d { "Transport $name error: ${error?.let(::scrubThrowableMessageForLogs)}" }
        }

        override fun stopped(name: String?, error: Exception?) {
            error?.let { logger.d { "Transport $name stopped: ${scrubThrowableMessageForLogs(it)}" } }
        }
    }
}
