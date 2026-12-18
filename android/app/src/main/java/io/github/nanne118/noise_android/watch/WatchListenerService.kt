package io.github.nanne118.noise_android.watch

import android.util.Log
import io.github.nanne118.noise_android.NoiseApp
import io.rebble.pebblekit2.client.BasePebbleListenerService
import io.rebble.pebblekit2.common.model.DataLogSession
import io.rebble.pebblekit2.common.model.PebbleDictionary
import io.rebble.pebblekit2.common.model.ReceiveResult
import io.rebble.pebblekit2.common.model.WatchIdentifier
import java.util.UUID

/**
 * Receives from the watch, through the Pebble app. Android starts this when needed, also when the
 * phone app is closed, so the watch's levels are kept either way.
 */
class WatchListenerService : BasePebbleListenerService() {
    private val link get() = (application as NoiseApp).watchLink

    override suspend fun onMessageReceived(
        watchappUUID: UUID, data: PebbleDictionary, watch: WatchIdentifier,
    ): ReceiveResult {
        if (watchappUUID != WatchProtocol.APP_UUID) return ReceiveResult.Nack
        return storing { link.onMessage(data) }
    }

    /** The watch keeps a log of every second, which fills in what was measured out of range. */
    override suspend fun onDataLogReceived(
        watchappUUID: UUID, session: DataLogSession, data: ByteArray, itemsLeft: Long, watch: WatchIdentifier,
    ): ReceiveResult {
        if (watchappUUID != WatchProtocol.APP_UUID || session.tag != WatchProtocol.LOG_TAG ||
            session.itemSize != WatchProtocol.LOG_ITEM_SIZE
        ) return ReceiveResult.Nack
        Log.i(TAG, "log: ${data.size / session.itemSize} seconds, $itemsLeft left")
        return storing { link.onLog(data) }
    }

    override suspend fun onDataLogSessionFinished(
        watchappUUID: UUID, session: DataLogSession, watch: WatchIdentifier,
    ): ReceiveResult = ReceiveResult.Ack // nothing to do: every batch is already stored

    override fun onAppOpened(watchappUUID: UUID, watch: WatchIdentifier) {
        if (watchappUUID == WatchProtocol.APP_UUID) link.onAppOpened()
    }

    override fun onAppClosed(watchappUUID: UUID, watch: WatchIdentifier) {
        if (watchappUUID == WatchProtocol.APP_UUID) link.onAppClosed()
    }

    /** Ack only what is safely stored: after an Ack the Pebble app may throw its copy away. */
    private suspend fun storing(block: suspend () -> Unit): ReceiveResult = try {
        block()
        ReceiveResult.Ack
    } catch (e: android.database.SQLException) {
        Log.e(TAG, "could not store data from the watch", e)
        ReceiveResult.Nack
    }

    private companion object {
        const val TAG = "WatchListener"
    }
}
