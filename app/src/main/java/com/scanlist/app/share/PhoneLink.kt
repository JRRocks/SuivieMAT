package com.scanlist.app.share

import android.content.Context
import android.util.Log
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.scanlist.app.domain.share.ShareFrames
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Ce que voit le telephone qui envoie. */
sealed interface SendEvent {
    /** Le code est affiche, l'autre telephone ne s'est pas encore relie. */
    data object Waiting : SendEvent

    data class Sending(val fraction: Float) : SendEvent

    /** L'autre telephone a tout recu et l'a dit. */
    data object Sent : SendEvent

    data class Failed(val reason: LinkFailure) : SendEvent
}

/** Ce que voit le telephone qui recoit. */
sealed interface ReceiveEvent {
    data object Searching : ReceiveEvent

    data class Receiving(val fraction: Float) : ReceiveEvent

    /** Le bloc entier ; c'est seulement alors qu'il est relu, puis resume. */
    data class Received(val block: ByteArray) : ReceiveEvent

    data class Failed(val reason: LinkFailure) : ReceiveEvent
}

enum class LinkFailure {
    /** L'autorisation « Appareils a proximite » manque. */
    PERMISSION,

    /** Bluetooth ou Wi-Fi eteint, et la liaison ne peut pas les allumer. */
    RADIO,

    /** La liaison s'est coupee, ou n'a pas pu s'etablir. */
    DISCONNECTED,
}

/**
 * La liaison entre deux telephones (decision 46) : les services Google « Appareils a
 * proximite », Bluetooth puis Wi-Fi direct, sans reseau ni Internet.
 *
 * Le telephone qui envoie s'annonce sous le jeton de son QR code ; celui qui recoit,
 * apres l'avoir lu, cherche cette annonce et se presente sous le meme jeton. Toute
 * autre demande de connexion est refusee.
 */
interface PhoneLink {
    fun send(token: String, frames: List<ByteArray>): Flow<SendEvent>

    fun receive(token: String): Flow<ReceiveEvent>
}

@Singleton
class NearbyPhoneLink @Inject constructor(
    @ApplicationContext private val context: Context,
) : PhoneLink {

    private val client get() = Nearby.getConnectionsClient(context)

    override fun send(token: String, frames: List<ByteArray>): Flow<SendEvent> = callbackFlow {
        val connections = client
        val total = frames.sumOf { it.size.toLong() }.coerceAtLeast(1)
        val payloadSizes = HashMap<Long, Long>()
        val done = HashMap<Long, Long>()
        var finished = false
        lateinit var lifecycle: ConnectionLifecycleCallback

        fun advertise() {
            connections.startAdvertising(
                token,
                SERVICE_ID,
                lifecycle,
                AdvertisingOptions.Builder().setStrategy(STRATEGY).build(),
            )
                .addOnSuccessListener { trySend(SendEvent.Waiting) }
                .addOnFailureListener { error ->
                    // Deja en annonce apres une coupure : on attend, rien d'autre a faire.
                    if ((error as? ApiException)?.statusCode == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING) {
                        trySend(SendEvent.Waiting)
                    } else {
                        trySend(SendEvent.Failed(failureOf(error)))
                    }
                }
        }

        val payloads = object : PayloadCallback() {
            override fun onPayloadReceived(endpointId: String, payload: Payload) {
                val bytes = payload.asBytes() ?: return
                if (ShareFrames.isAck(bytes)) {
                    finished = true
                    trySend(SendEvent.Sent)
                    connections.disconnectFromEndpoint(endpointId)
                }
            }

            override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
                val size = payloadSizes[update.payloadId] ?: return
                done[update.payloadId] = update.bytesTransferred.coerceAtMost(size)
                if (!finished) trySend(SendEvent.Sending((done.values.sum().toFloat() / total).coerceIn(0f, 1f)))
            }
        }

        lifecycle = object : ConnectionLifecycleCallback() {
            override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
                if (info.endpointName == token) {
                    connections.acceptConnection(endpointId, payloads)
                } else {
                    connections.rejectConnection(endpointId)
                }
            }

            override fun onConnectionResult(endpointId: String, resolution: ConnectionResolution) {
                if (!resolution.status.isSuccess) return
                connections.stopAdvertising()
                payloadSizes.clear()
                done.clear()
                trySend(SendEvent.Sending(0f))
                frames.forEach { frame ->
                    val payload = Payload.fromBytes(frame)
                    payloadSizes[payload.id] = frame.size.toLong()
                    connections.sendPayload(endpointId, payload)
                }
            }

            override fun onDisconnected(endpointId: String) {
                // Coupe avant la fin : le code reste affiche, l'autre peut le relire.
                if (!finished) advertise()
            }
        }

        advertise()
        awaitClose {
            connections.stopAdvertising()
            connections.stopAllEndpoints()
        }
    }

    override fun receive(token: String): Flow<ReceiveEvent> = callbackFlow {
        val connections = client
        val assembler = ShareFrames.Assembler()
        var frameCount = 1
        var framesDone = 0
        var complete = false
        var connectedTo: String? = null

        val payloads = object : PayloadCallback() {
            override fun onPayloadReceived(endpointId: String, payload: Payload) {
                val bytes = payload.asBytes() ?: return
                when (val step = assembler.accept(bytes)) {
                    is ShareFrames.Assembler.Step.Progress -> {
                        frameCount = step.count
                        framesDone = step.received
                        trySend(ReceiveEvent.Receiving(step.received.toFloat() / step.count))
                    }

                    is ShareFrames.Assembler.Step.Complete -> {
                        complete = true
                        connections.sendPayload(endpointId, Payload.fromBytes(ShareFrames.ack))
                        trySend(ReceiveEvent.Received(step.block))
                    }

                    ShareFrames.Assembler.Step.Ignored -> Unit
                }
            }

            override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
                if (complete || update.totalBytes <= 0) return
                val part = update.bytesTransferred.toFloat() / update.totalBytes
                trySend(ReceiveEvent.Receiving(((framesDone + part.coerceIn(0f, 1f)) / frameCount).coerceIn(0f, 1f)))
            }
        }

        val lifecycle = object : ConnectionLifecycleCallback() {
            override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
                connections.acceptConnection(endpointId, payloads)
            }

            override fun onConnectionResult(endpointId: String, resolution: ConnectionResolution) {
                if (resolution.status.isSuccess) {
                    connectedTo = endpointId
                    trySend(ReceiveEvent.Receiving(0f))
                } else {
                    trySend(ReceiveEvent.Failed(LinkFailure.DISCONNECTED))
                }
            }

            override fun onDisconnected(endpointId: String) {
                if (!complete) trySend(ReceiveEvent.Failed(LinkFailure.DISCONNECTED))
            }
        }

        val discovery = object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
                if (info.endpointName != token || info.serviceId != SERVICE_ID || connectedTo != null) return
                connections.stopDiscovery()
                connections.requestConnection(token, endpointId, lifecycle)
                    .addOnFailureListener { trySend(ReceiveEvent.Failed(failureOf(it))) }
            }

            override fun onEndpointLost(endpointId: String) = Unit
        }

        connections.startDiscovery(
            SERVICE_ID,
            discovery,
            DiscoveryOptions.Builder().setStrategy(STRATEGY).build(),
        )
            .addOnSuccessListener { trySend(ReceiveEvent.Searching) }
            .addOnFailureListener { trySend(ReceiveEvent.Failed(failureOf(it))) }

        awaitClose {
            connections.stopDiscovery()
            connections.stopAllEndpoints()
        }
    }

    private companion object {
        /** Propre a SuivieMAT : une autre application qui s'annonce n'est jamais vue. */
        const val SERVICE_ID = "com.suiviemat.app.partage"

        const val TAG = "SuivieMAT-partage"

        /**
         * MISSING_SETTING_LOCATION_MUST_BE_ON, marque obsolete par Google mais encore
         * renvoye par les Android d'avant la version 12 quand la localisation est coupee.
         */
        const val LOCATION_SETTING_OFF = 8025

        /** Un telephone en relie un autre : le plus rapide, en Wi-Fi direct des que possible. */
        val STRATEGY: Strategy = Strategy.P2P_POINT_TO_POINT

        fun failureOf(error: Exception): LinkFailure {
            // Pour le diagnostic seulement : le code exact des services Google se lit
            // dans le journal d'Android (verif-suivi l'affiche).
            Log.w(TAG, "liaison refusee : ${(error as? ApiException)?.statusCode} ${error.message}")
            return failureCode((error as? ApiException)?.statusCode)
        }

        fun failureCode(code: Int?): LinkFailure = when (code) {
            ConnectionsStatusCodes.MISSING_PERMISSION_NEARBY_WIFI_DEVICES,
            ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH,
            ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_ADMIN,
            ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_WIFI_STATE,
            ConnectionsStatusCodes.MISSING_PERMISSION_CHANGE_WIFI_STATE,
            ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_COARSE_LOCATION,
            ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_FINE_LOCATION,
            ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_SCAN,
            ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_ADVERTISE,
            ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_CONNECT,
            -> LinkFailure.PERMISSION

            ConnectionsStatusCodes.STATUS_RADIO_ERROR,
            LOCATION_SETTING_OFF,
            -> LinkFailure.RADIO

            else -> LinkFailure.DISCONNECTED
        }
    }
}
