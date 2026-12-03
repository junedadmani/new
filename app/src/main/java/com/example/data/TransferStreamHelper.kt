package com.example.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.Closeable
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

object TransferCancelBus {
    private val _cancelEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val cancelEvents: SharedFlow<Unit> = _cancelEvents.asSharedFlow()

    fun requestCancel() {
        _cancelEvents.tryEmit(Unit)
    }
}

class TransferControl {
    val isCancelled = AtomicBoolean(false)
    private val activeResources = CopyOnWriteArrayList<Closeable>()

    fun checkCancelled() {
        if (isCancelled.get()) {
            throw CancellationException("Transfer cancelled by user")
        }
    }

    fun register(resource: Closeable) {
        if (isCancelled.get()) {
            runCatching { resource.close() }
            throw CancellationException("Transfer cancelled by user")
        }
        activeResources.add(resource)
    }

    fun unregister(resource: Closeable) {
        activeResources.remove(resource)
    }

    fun cancelAll() {
        isCancelled.set(true)
        val toClose = activeResources.toList()
        activeResources.clear()
        if (toClose.isNotEmpty()) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                toClose.forEach { res ->
                    runCatching { res.close() }
                }
            }
        }
    }
}

object TransferStreamHelper {

    fun copyWithProgress(
        input: InputStream,
        output: OutputStream,
        control: TransferControl? = null,
        onBytesDelta: ((Long) -> Unit)? = null,
        bufferSize: Int = 64 * 1024
    ): Long {
        val buffer = ByteArray(bufferSize)
        var total = 0L
        while (true) {
            control?.checkCancelled()
            val read = input.read(buffer)
            if (read == -1) break
            control?.checkCancelled()
            if (read > 0) {
                output.write(buffer, 0, read)
                total += read
                onBytesDelta?.invoke(read.toLong())
            }
        }
        output.flush()
        return total
    }
}

class CountingProgressInputStream(
    delegate: InputStream,
    private val control: TransferControl? = null,
    private val onBytesDelta: ((Long) -> Unit)? = null
) : FilterInputStream(delegate) {

    override fun read(): Int {
        control?.checkCancelled()
        val b = super.read()
        if (b >= 0) onBytesDelta?.invoke(1L)
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        control?.checkCancelled()
        val count = super.read(b, off, len)
        if (count > 0) onBytesDelta?.invoke(count.toLong())
        return count
    }
}

class CountingProgressOutputStream(
    delegate: OutputStream,
    private val control: TransferControl? = null,
    private val onBytesDelta: ((Long) -> Unit)? = null
) : FilterOutputStream(delegate) {

    override fun write(b: Int) {
        control?.checkCancelled()
        out.write(b)
        onBytesDelta?.invoke(1L)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        control?.checkCancelled()
        out.write(b, off, len)
        if (len > 0) onBytesDelta?.invoke(len.toLong())
    }
}
