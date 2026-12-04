package com.am24.marketdata.stream

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlin.time.Duration

internal class SlowQuoteSubscriber : CancellationException("Quote subscriber queue is full")

internal class MarketQuoteBroadcaster(private val interval: Duration) {
    private val lock = Any()
    private val subscribers = mutableSetOf<Channel<QuoteStreamMessage>>()
    private var published: Map<String, QuoteStreamState>? = null
    private var stopped = false

    suspend fun run(readStates: () -> List<QuoteStreamState>) {
        try {
            while (true) {
                publish(readStates())
                delay(interval)
            }
        } finally {
            stop()
        }
    }

    fun subscribe(): ReceiveChannel<QuoteStreamMessage>? = synchronized(lock) {
        val states = published ?: return@synchronized null
        Channel<QuoteStreamMessage>(8).also { channel ->
            channel.trySend(QuoteStreamMessage(QuoteMessageType.SNAPSHOT, states.values.toList()))
            subscribers.add(channel)
        }
    }

    fun unsubscribe(channel: ReceiveChannel<QuoteStreamMessage>) = synchronized(lock) {
        subscribers.remove(channel)
        channel.cancel()
    }

    internal fun publish(states: List<QuoteStreamState>) = synchronized(lock) {
        if (stopped) return@synchronized
        val previous = published
        published = states.associateBy(QuoteStreamState::assetId)
        val changed = states.filter { previous?.get(it.assetId) != it }
        if (changed.isEmpty()) return@synchronized

        val update = QuoteStreamMessage(QuoteMessageType.UPDATE, changed)
        val iterator = subscribers.iterator()
        while (iterator.hasNext()) {
            val channel = iterator.next()
            if (channel.trySend(update).isFailure) {
                iterator.remove()
                channel.cancel(SlowQuoteSubscriber())
            }
        }
    }

    fun stop() = synchronized(lock) {
        stopped = true
        published = null
        subscribers.forEach { it.cancel() }
        subscribers.clear()
    }
}
