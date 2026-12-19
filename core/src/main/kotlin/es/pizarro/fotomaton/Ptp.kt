package es.pizarro.fotomaton

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Error del protocolo PTP (la cámara respondió con un código distinto de OK, o no respondió). */
class PtpError(val codigo: Int, mensaje: String) : Exception(mensaje)

/** Lo que el protocolo necesita del USB: enviar bytes a la cámara y recibirlos (endpoints «bulk»). */
interface PtpTransporte {
    fun enviar(datos: ByteArray)
    /** Lee hasta `max` bytes; vacío si no llegó nada a tiempo. */
    fun recibir(max: Int, esperaMs: Int): ByteArray
    fun cerrar()
}

object Ptp {
    // Operaciones estándar
    const val OP_GET_DEVICE_INFO = 0x1001; const val OP_OPEN_SESSION = 0x1002; const val OP_CLOSE_SESSION = 0x1003
    const val OP_GET_OBJECT_INFO = 0x1008; const val OP_GET_OBJECT = 0x1009; const val OP_GET_PARTIAL_OBJECT = 0x101B
    // Respuestas
    const val RC_OK = 0x2001; const val RC_DEVICE_BUSY = 0x2019; const val RC_SESSION_ALREADY_OPEN = 0x201E; const val RC_NOT_SUPPORTED = 0x2005
    // Tipos de contenedor
    const val T_COMANDO = 1; const val T_DATOS = 2; const val T_RESPUESTA = 3; const val T_EVENTO = 4
    const val VENDOR_CANON = 0x0b
    const val OFC_EXIF_JPEG = 0x3801; const val OFC_ASSOCIATION = 0x3001
}

/** Lector/escritor little-endian. */
class Lector(private val b: ByteArray, var pos: Int = 0) {
    fun u8() = b[pos++].toInt() and 0xff
    fun u16() = (u8() or (u8() shl 8))
    fun u32(): Long = (u16().toLong() or (u16().toLong() shl 16))
    fun quedan() = b.size - pos
    /** Cadena PTP: nº de caracteres (con el 0 final) y UTF-16LE. */
    fun cadena(): String {
        val n = u8(); if (n == 0) return ""
        val sb = StringBuilder(); repeat(n) { val c = u16(); if (c != 0) sb.append(c.toChar()) }
        return sb.toString()
    }
    fun array16(): List<Int> { val n = u32().toInt(); return List(n) { u16() } }
}

fun leU16(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
fun leU32(b: ByteArray, o: Int): Long = leU16(b, o).toLong() or (leU16(b, o + 2).toLong() shl 16)
fun leBytes(v: Long, n: Int) = ByteArray(n) { ((v shr (8 * it)) and 0xff).toByte() }

class InfoDispositivo(val vendorExt: Long, val operaciones: Set<Int>, val fabricante: String, val modelo: String, val serie: String)

/**
 * Una sesión PTP sobre un transporte USB: ejecuta operaciones (comando → datos → respuesta).
 * Un solo hilo a la vez (las llamadas se serializan).
 */
class PtpSesion(private val t: PtpTransporte, private val log: (String) -> Unit = {}) {
    private var transaccion = 0L
    private val pendiente = ByteArrayOutputStream()  // bytes recibidos que aún no forman un contenedor completo

    class Resultado(val codigo: Int, val params: List<Long>, val datos: ByteArray)

    @Synchronized
    fun operacion(codigo: Int, params: List<Long> = emptyList(), datosSalida: ByteArray? = null, esperaMs: Int = 5000): Resultado {
        val id = if (codigo == Ptp.OP_OPEN_SESSION) 0L else ++transaccion
        val cmd = ByteBuffer.allocate(12 + 4 * params.size).order(ByteOrder.LITTLE_ENDIAN)
        cmd.putInt(12 + 4 * params.size).putShort(Ptp.T_COMANDO.toShort()).putShort(codigo.toShort()).putInt(id.toInt())
        params.forEach { cmd.putInt(it.toInt()) }
        t.enviar(cmd.array())
        if (datosSalida != null) {
            val d = ByteBuffer.allocate(12 + datosSalida.size).order(ByteOrder.LITTLE_ENDIAN)
            d.putInt(12 + datosSalida.size).putShort(Ptp.T_DATOS.toShort()).putShort(codigo.toShort()).putInt(id.toInt()).put(datosSalida)
            t.enviar(d.array())
        }
        var datos = ByteArray(0)
        while (true) {
            val c = leerContenedor(esperaMs)
            when (c.tipo) {
                Ptp.T_DATOS -> datos += c.carga
                Ptp.T_RESPUESTA -> {
                    val r = Lector(c.carga)
                    val ps = ArrayList<Long>(); while (r.quedan() >= 4) ps.add(r.u32())
                    log("PTP %04x(%s) → %04x, %d bytes".format(codigo, params.joinToString { "%x".format(it) }, c.codigo, datos.size))
                    return Resultado(c.codigo, ps, datos)
                }
                else -> {}   // eventos y otros: se ignoran (Canon EOS usa GetEvent)
            }
        }
    }

    /** Como [operacion] pero exige RC_OK. */
    fun ok(codigo: Int, params: List<Long> = emptyList(), datos: ByteArray? = null, esperaMs: Int = 5000): Resultado {
        val r = operacion(codigo, params, datos, esperaMs)
        if (r.codigo != Ptp.RC_OK) throw PtpError(r.codigo, "La cámara respondió %04x a la operación %04x".format(r.codigo, codigo))
        return r
    }

    private class Contenedor(val tipo: Int, val codigo: Int, val carga: ByteArray)

    private fun leerContenedor(esperaMs: Int): Contenedor {
        val limite = System.currentTimeMillis() + esperaMs
        fun necesito(n: Int) {
            while (pendiente.size() < n) {
                val resto = (limite - System.currentTimeMillis()).toInt()
                if (resto <= 0) throw PtpError(-1, "La cámara no responde")
                val trozo = t.recibir(16384, minOf(resto, 1000))
                if (trozo.isNotEmpty()) pendiente.write(trozo)
            }
        }
        necesito(12)
        val cab = pendiente.toByteArray()
        val largo = leU32(cab, 0).toInt()
        if (largo < 12) { pendiente.reset(); throw PtpError(-2, "Contenedor PTP no válido") }
        necesito(largo)
        val todo = pendiente.toByteArray()
        pendiente.reset(); if (todo.size > largo) pendiente.write(todo, largo, todo.size - largo)
        return Contenedor(leU16(todo, 4), leU16(todo, 6), todo.copyOfRange(12, largo))
    }

    fun abrir(): InfoDispositivo {
        val r = operacion(Ptp.OP_OPEN_SESSION, listOf(1L))
        if (r.codigo != Ptp.RC_OK && r.codigo != Ptp.RC_SESSION_ALREADY_OPEN) throw PtpError(r.codigo, "No se pudo abrir la sesión (%04x)".format(r.codigo))
        val d = Lector(ok(Ptp.OP_GET_DEVICE_INFO).datos)
        d.u16()                                  // versión estándar
        val vendor = d.u32(); d.u16(); d.cadena(); d.u16()
        val ops = d.array16().toSet(); d.array16(); d.array16(); d.array16(); d.array16()
        val fab = d.cadena(); val mod = d.cadena(); d.cadena(); val serie = d.cadena()
        return InfoDispositivo(vendor, ops, fab, mod, serie)
    }

    fun cerrarSesion() { try { operacion(Ptp.OP_CLOSE_SESSION, esperaMs = 1500) } catch (_: Exception) {} ; t.cerrar() }
}
