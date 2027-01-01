package com.armsx3.core

import androidx.annotation.Keep
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

// The core calls these classes back through JNI (FindClass + GetStaticMethodID), so their
// names, packages and method signatures are fixed by libarmsx3-core.so.

/** One game as the core reports it. Constructor signature: (String, String, String, int). */
@Keep
class GameInfo(val path: String, val name: String, val iconPath: String, val flags: Int)

/** Progress of a long operation (firmware or package install, library scan). */
@Keep
class ProgressRepository {
    fun interface Listener {
        /** [value] < 0 means failure; [max] == 0 means indeterminate. Return false to cancel. */
        fun onProgress(value: Long, max: Long, message: String?): Boolean
    }

    companion object {
        private val next = AtomicLong(1)
        private val listeners = ConcurrentHashMap<Long, Listener>()

        fun create(listener: Listener): Long {
            val id = next.getAndIncrement()
            listeners[id] = listener
            return id
        }

        fun remove(id: Long) {
            listeners.remove(id)
        }

        @JvmStatic
        @Keep
        fun onProgressEvent(id: Long, value: Long, max: Long, message: String?): Boolean =
            listeners[id]?.onProgress(value, max, message) ?: true
    }
}

@Keep
class FirmwareRepository {
    companion object {
        @Volatile var installedVersion: String? = null
        @Volatile var compiledVersion: String? = null
        @Volatile var listener: (() -> Unit)? = null

        @JvmStatic
        @Keep
        fun onFirmwareInstalled(version: String?) {
            installedVersion = version
            listener?.invoke()
        }

        @JvmStatic
        @Keep
        fun onFirmwareCompiled(version: String?) {
            compiledVersion = version
            listener?.invoke()
        }
    }
}

@Keep
class GameRepository {
    companion object {
        private val pending = ConcurrentHashMap<Long, MutableList<GameInfo>>()

        fun begin(progressId: Long) {
            pending[progressId] = java.util.Collections.synchronizedList(ArrayList())
        }

        fun end(progressId: Long): List<GameInfo> = pending.remove(progressId).orEmpty()

        @JvmStatic
        @Keep
        fun add(gameInfos: Array<GameInfo>, progressId: Long) {
            pending[progressId]?.addAll(gameInfos)
        }
    }
}
