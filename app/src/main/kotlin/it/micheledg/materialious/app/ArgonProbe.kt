package it.micheledg.materialious.app

import android.util.Log
import it.micheledg.materialious.network.Argon2
import it.micheledg.materialious.network.LoginCrypto

/**
 * Debug builds only (`adb shell am start -n … --ez argon_probe true`): runs the account's password
 * hash with libsodium's three parameter sets on this device and logs what happened, with the
 * process's peak resident memory. A fixed test password and salt: only the log line leaves.
 */
object ArgonProbe {
    private const val TAG = "ArgonProbe"

    fun start(argon: Argon2 = NativeArgon2()) {
        Thread {
            Log.i(TAG, "totalMem=${memInfo("MemTotal")} availableMem=${memInfo("MemAvailable")} cpus=${Runtime.getRuntime().availableProcessors()}")
            run(argon, "interactive (2 passes, 64 MiB)", 2, 64 * 1024)
            run(argon, "moderate (3 passes, 256 MiB)", 3, 256 * 1024)
            run(argon, "sensitive (4 passes, 1 GiB)", LoginCrypto.OPS_LIMIT_SENSITIVE, LoginCrypto.MEM_LIMIT_SENSITIVE_KIB)
        }.start()
    }

    private fun run(argon: Argon2, name: String, passes: Int, kib: Int) {
        val t0 = System.nanoTime()
        try {
            LoginCrypto.derivePasswordHash("argon-probe".toCharArray(), ByteArray(16) { it.toByte() }, passes, kib, argon)
            Log.i(TAG, "$name: ok in ${(System.nanoTime() - t0) / 1_000_000} ms, peak resident ${status("VmHWM")}, availableMem ${memInfo("MemAvailable")}")
        } catch (t: Throwable) {
            Log.i(TAG, "$name: ${t.javaClass.simpleName} after ${(System.nanoTime() - t0) / 1_000_000} ms: ${t.message?.take(80)}")
        }
    }

    private fun status(key: String) = line("/proc/self/status", key)
    private fun memInfo(key: String) = line("/proc/meminfo", key)
    private fun line(file: String, key: String) =
        runCatching { java.io.File(file).readLines().first { it.startsWith("$key:") }.substringAfter(':').trim() }.getOrDefault("?")
}
