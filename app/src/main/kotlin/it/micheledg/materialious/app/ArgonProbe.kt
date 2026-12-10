package it.micheledg.materialious.app

import android.util.Log
import it.micheledg.materialious.network.LoginCrypto

/**
 * Debug builds only (`adb shell am start -n … --ez argon_probe true`): runs the account's password
 * hash with libsodium's two parameter sets on this device and logs what happened, to decide whether
 * password sign-in can exist on a phone. No password and no account is involved: a fixed test
 * password and salt, and only the log line leaves.
 */
object ArgonProbe {
    private const val TAG = "ArgonProbe"

    fun start() {
        Thread {
            val rt = Runtime.getRuntime()
            Log.i(TAG, "maxMemory=${rt.maxMemory() shr 20} MiB, totalMemory=${rt.totalMemory() shr 20} MiB")
            run("interactive (2 passes, 64 MiB)", 2, 64 * 1024)
            run("moderate (3 passes, 256 MiB)", 3, 256 * 1024)
            run("sensitive (4 passes, 1 GiB)", LoginCrypto.OPS_LIMIT_SENSITIVE, LoginCrypto.MEM_LIMIT_SENSITIVE_KIB)
        }.start()
    }

    private fun run(name: String, passes: Int, kib: Int) {
        val t0 = System.nanoTime()
        try {
            LoginCrypto.derivePasswordHash("argon-probe".toCharArray(), ByteArray(16) { it.toByte() }, passes, kib)
            Log.i(TAG, "$name: ok in ${(System.nanoTime() - t0) / 1_000_000} ms")
        } catch (t: Throwable) {
            Log.i(TAG, "$name: ${t.javaClass.simpleName} after ${(System.nanoTime() - t0) / 1_000_000} ms: ${t.message?.take(80)}")
        }
    }
}
