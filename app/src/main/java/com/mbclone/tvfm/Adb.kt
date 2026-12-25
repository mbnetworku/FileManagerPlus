package com.mbclone.tvfm

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec

/** The device's debugging service is switched off, or not reachable from an app. */
class AdbOff : IOException("Debugging is switched off on this device")

/** The user has not approved this app in Android's "Allow debugging?" question. */
class AdbRefused : IOException("Debugging was not allowed for File Manager Plus")

/**
 * A very small client for the debugging service (adbd) of the device this app runs on.
 *
 * Android does not let a normal app switch other apps off. Its own debugging shell may, so with the user's one-time
 * approval we ask that shell. Only 127.0.0.1 (this same device) is ever contacted, and the key made here never
 * leaves the app's private storage.
 */
object Adb {
    private const val PORT = 5555
    private const val CNXN = 0x4e584e43
    private const val AUTH = 0x48545541
    private const val OPEN = 0x4e45504f
    private const val OKAY = 0x59414b4f
    private const val CLSE = 0x45534c43
    private const val WRTE = 0x45545257
    private const val VERSION = 0x01000000
    private const val MAX_DATA = 64 * 1024
    private const val KEY_BYTES = 256                    // a 2048-bit key
    internal val EXPONENT: BigInteger = RSAKeyGenParameterSpec.F4      // public exponent of every key made here (65537)

    private class Msg(val cmd: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    private fun keyFile(ctx: Context) = File(ctx.filesDir, "device_control.key")

    /** Forgets this app's key, so Android has to ask the user again next time. */
    fun forget(ctx: Context) { keyFile(ctx).delete() }

    /**
     * Loads this app's private key, making one the first time. Some Android versions read a saved key back as a plain
     * RSA key without its public half, so only the two numbers that every version offers are used.
     */
    @Synchronized internal fun key(ctx: Context): RSAPrivateKey {
        val f = keyFile(ctx)
        if (f.exists()) try {
            return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(f.readBytes())) as RSAPrivateKey
        } catch (_: Exception) { f.delete() }              // damaged file: make a fresh key below
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(RSAKeyGenParameterSpec(KEY_BYTES * 8, EXPONENT)) }.generateKeyPair()
        f.writeBytes(pair.private.encoded)
        return pair.private as RSAPrivateKey
    }

    /** Returns [n] as exactly [size] bytes, lowest byte first, which is how the debugging service stores numbers. */
    private fun littleEndian(n: BigInteger, size: Int): ByteArray {
        val big = n.toByteArray()
        return ByteArray(size) { i -> if (i < big.size) big[big.size - 1 - i] else 0 }
    }

    /** Encodes the public key in the debugging service's own format, followed by a name shown to the user. */
    internal fun publicKey(modulus: BigInteger, exponent: BigInteger): ByteArray {
        val word = BigInteger.ONE.shiftLeft(32)
        val b = ByteBuffer.allocate(4 + 4 + KEY_BYTES + KEY_BYTES + 4).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(KEY_BYTES / 4)
        b.putInt(word.subtract(modulus.modInverse(word)).toInt())                          // -1 / modulus, mod 2^32
        b.put(littleEndian(modulus, KEY_BYTES))
        b.put(littleEndian(BigInteger.ONE.shiftLeft(KEY_BYTES * 16).mod(modulus), KEY_BYTES))   // (2^2048)^2 mod modulus
        b.putInt(exponent.toInt())
        return (Base64.encodeToString(b.array(), Base64.NO_WRAP) + " MB-Files@this-device\u0000").toByteArray()
    }

    /** Signs the 20-byte challenge from the service (PKCS#1 padding around a SHA-1 sized value). */
    internal fun sign(k: RSAPrivateKey, token: ByteArray): ByteArray {
        val prefix = byteArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14)
        val block = ByteArray(KEY_BYTES) { 0xff.toByte() }
        val at = KEY_BYTES - prefix.size - token.size
        block[0] = 0; block[1] = 1; block[at - 1] = 0
        prefix.copyInto(block, at); token.copyInto(block, at + prefix.size)
        return littleEndian(BigInteger(1, block).modPow(k.privateExponent, k.modulus), KEY_BYTES).reversedArray()
    }

    /** Sends one message: a 24-byte header, then the data. */
    private fun send(s: Socket, cmd: Int, a0: Int, a1: Int, data: ByteArray = ByteArray(0)) {
        val b = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.size).putInt(data.sumOf { it.toInt() and 0xff }).putInt(cmd.inv()).put(data)
        s.getOutputStream().apply { write(b.array()); flush() }
    }

    /** Waits for the next message. */
    private fun receive(i: DataInputStream): Msg {
        val h = ByteArray(24); i.readFully(h)
        val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = b.int; val a0 = b.int; val a1 = b.int; val len = b.int
        if (len < 0 || len > 1024 * 1024) throw IOException("Unexpected answer from the debugging service")
        return Msg(cmd, a0, a1, ByteArray(len).also { i.readFully(it) })
    }

    /** Logs in. If Android does not know our key yet, [onAsk] is called while Android shows its question. */
    private fun login(ctx: Context, s: Socket, i: DataInputStream, onAsk: () -> Unit) {
        val k = key(ctx)
        send(s, CNXN, VERSION, MAX_DATA, "host::\u0000".toByteArray())
        var step = 0
        while (true) {
            val m = try { receive(i) } catch (e: SocketTimeoutException) { throw if (step == 2) AdbRefused() else e }
                    catch (e: java.io.EOFException) { throw if (step > 0) AdbRefused() else e }
            when (m.cmd) {
                CNXN -> return
                AUTH -> when (step++) {
                    0 -> send(s, AUTH, 2, 0, sign(k, m.data))                              // known key: accepted right away
                    1 -> { s.soTimeout = 90_000; onAsk(); send(s, AUTH, 3, 0, publicKey(k.modulus, EXPONENT)) }
                    else -> throw AdbRefused()
                }
                else -> throw IOException("This device uses a newer debugging method that is not supported")
            }
        }
    }

    /** Runs one shell command and returns everything it printed. Call from a background thread. */
    fun shell(ctx: Context, command: String, onAsk: () -> Unit = {}): String {
        Socket().use { s ->
            try { s.connect(InetSocketAddress("127.0.0.1", PORT), 3000) } catch (_: IOException) { throw AdbOff() }
            s.soTimeout = 10_000; s.tcpNoDelay = true
            val i = DataInputStream(s.getInputStream().buffered())
            login(ctx, s, i, onAsk)
            s.soTimeout = 30_000
            send(s, OPEN, 1, 0, "shell:$command\u0000".toByteArray())
            val out = ByteArrayOutputStream()
            while (true) {
                val m = receive(i)
                when (m.cmd) {
                    WRTE -> { out.write(m.data); send(s, OKAY, 1, m.arg0) }
                    CLSE -> { send(s, CLSE, 1, m.arg0); return out.toString("UTF-8").trim() }
                }
            }
        }
        @Suppress("UNREACHABLE_CODE") throw IOException("No answer")
    }
}
