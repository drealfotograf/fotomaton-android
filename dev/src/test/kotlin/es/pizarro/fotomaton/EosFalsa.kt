package es.pizarro.fotomaton

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Una «Canon EOS» de mentira que habla PTP por USB como lo describe libgphoto2.
 * Sirve para probar el protocolo en el ordenador; NO demuestra que una Canon real se comporte igual.
 */
class EosFalsa(
    val modelo: String = "Canon EOS 5D Mark IV",
    val vendor: Long = 0x0b,
    val conTarjeta: Boolean = true,
    val foto: ByteArray = ByteArray(2_600_000) { (it * 31).toByte() }.also { it[0] = 0xff.toByte(); it[1] = 0xd8.toByte() },
) : PtpTransporte {
    val operaciones = ArrayList<String>()
    private val porEnviar = ArrayDeque<ByteArray>()
    private var entrada = ByteArrayOutputStream()
    private var esperandoDatos: Triple<Int, List<Long>, Int>? = null   // código, params, transaction
    private val eventos = ArrayDeque<ByteArray>()
    private var primeraVista = true
    private var destino = 4L
    private var arrancado = false
    var cerrada = false

    private fun le(n: Int, v: Long) = ByteArray(n) { ((v shr (8 * it)) and 0xff).toByte() }
    private fun cadena(s: String): ByteArray = if (s.isEmpty()) byteArrayOf(0) else byteArrayOf((s.length + 1).toByte()) + (s + "\u0000").toByteArray(Charsets.UTF_16LE)
    private fun array16(v: Collection<Int>) = le(4, v.size.toLong()) + v.fold(ByteArray(0)) { a, x -> a + le(2, x.toLong()) }

    private fun deviceInfo(): ByteArray {
        val ops = mutableListOf(0x1001, 0x1002, 0x1003, 0x1009, 0x101B, 0x9110, 0x9114, 0x9115, 0x9116, 0x9117, 0x911A, 0x911D, 0x9128, 0x9129, 0x913D, 0x9108, 0x9153)
        return le(2, 100) + le(4, vendor) + le(2, 100) + cadena("Canon") + le(2, 0) + array16(ops) + array16(emptyList()) + array16(emptyList()) +
            array16(emptyList()) + array16(listOf(0x3801)) + cadena("Canon Inc.") + cadena(modelo) + cadena("1.0") + cadena("123456")
    }

    private fun propEvento(dpc: Int, valor: Long, n: Int = 4) = le(4, (12 + n).toLong()) + le(4, 0xC189) + le(4, dpc.toLong()) + le(n, valor)
    private fun listaEvento(dpc: Int, valores: List<Long>) = le(4, (0x14 + 4 * valores.size).toLong()) + le(4, 0xC18A) + le(4, dpc.toLong()) + le(4, 6) + le(4, valores.size.toLong()) + valores.fold(ByteArray(0)) { a, v -> a + le(4, v) }
    private fun objetoEvento(handle: Long, ofc: Int, size: Long, nombre: String): ByteArray {
        val total = 0x28 + nombre.length + 1
        val b = ByteArray(total); le(4, total.toLong()).copyInto(b, 0); le(4, 0xC181).copyInto(b, 4); le(4, handle).copyInto(b, 8); le(4, 0x10001).copyInto(b, 0x0c)
        le(2, ofc.toLong()).copyInto(b, 0x10); le(4, size).copyInto(b, 0x1c); le(4, 0x30000).copyInto(b, 0x20); nombre.toByteArray().copyInto(b, 0x28); return b
    }

    private fun contenedor(tipo: Int, codigo: Int, id: Int, carga: ByteArray) = le(4, (12 + carga.size).toLong()) + le(2, tipo.toLong()) + le(2, codigo.toLong()) + le(4, id.toLong()) + carga

    private fun responder(id: Int, rc: Int, datos: ByteArray? = null, op: Int = 0, params: List<Long> = emptyList()) {
        val bytes = ByteArrayOutputStream()
        if (datos != null) bytes.write(contenedor(Ptp.T_DATOS, op, id, datos))
        bytes.write(contenedor(Ptp.T_RESPUESTA, rc, id, params.fold(ByteArray(0)) { a, p -> a + le(4, p) }))
        val todo = bytes.toByteArray(); var o = 0
        while (o < todo.size) { val n = minOf(512, todo.size - o); porEnviar.addLast(todo.copyOfRange(o, o + n)); o += n }   // en paquetes de 512 bytes
    }

    @Synchronized override fun enviar(datos: ByteArray) {
        entrada.write(datos)
        while (true) {
            val b = entrada.toByteArray()
            if (b.size < 12) return
            val largo = leU32(b, 0).toInt(); if (b.size < largo) return
            val tipo = leU16(b, 4); val cod = leU16(b, 6); val id = leU32(b, 8).toInt()
            val carga = b.copyOfRange(12, largo)
            entrada = ByteArrayOutputStream().also { it.write(b, largo, b.size - largo) }
            if (tipo == Ptp.T_COMANDO) {
                val ps = (0 until carga.size / 4).map { leU32(carga, it * 4) }
                if (cod == 0x9110) { esperandoDatos = Triple(cod, ps, id) } else ejecutar(cod, ps, id, null)
            } else if (tipo == Ptp.T_DATOS) {
                val (c, ps, i) = esperandoDatos!!; esperandoDatos = null; ejecutar(c, ps, i, carga)
            }
        }
    }

    private fun ejecutar(cod: Int, ps: List<Long>, id: Int, datos: ByteArray?) {
        operaciones.add("%04x(%s)".format(cod, ps.joinToString(",") { "%x".format(it) }))
        when (cod) {
            0x1002, 0x1003, 0x9114, 0x9115, 0x913D, 0x911D, 0x911A -> responder(id, Ptp.RC_OK)
            0x1001 -> responder(id, Ptp.RC_OK, deviceInfo(), cod)
            0x9108 -> responder(id, Ptp.RC_OK, ByteArray(8), cod)
            0x9116 -> {
                if (!arrancado) {
                    arrancado = true
                    eventos.addLast(propEvento(0xD1B0, 0) + propEvento(0xD1B1, 0, 2) + propEvento(0xD11C, if (conTarjeta) 4 else 4) +
                        listaEvento(0xD11C, if (conTarjeta) listOf(2, 4) else listOf(4)))
                }
                responder(id, Ptp.RC_OK, if (eventos.isEmpty()) ByteArray(8) else eventos.removeFirst(), cod)
            }
            0x9110 -> {
                val dpc = leU32(datos!!, 4).toInt(); val v = leU32(datos, 8)
                operaciones.add("  set %04x=%x".format(dpc, v)); if (dpc == 0xD11C) destino = v
                responder(id, Ptp.RC_OK)
            }
            0x9128 -> responder(id, Ptp.RC_OK)
            0x9129 -> {
                if (ps[0] == 2L) eventos.addLast(if (destino == 4L) {
                    // memoria del ordenador: «RequestObjectTransfer»
                    val nombre = "capt0000."; val total = 0x1c + nombre.length + 1
                    val b = ByteArray(total); le(4, total.toLong()).copyInto(b, 0); le(4, 0xC186).copyInto(b, 4); le(4, 0x80000001).copyInto(b, 8)
                    le(2, 0x3801).copyInto(b, 0x0c); le(4, foto.size.toLong()).copyInto(b, 0x14); nombre.toByteArray().copyInto(b, 0x1c); b
                } else objetoEvento(0x80000002, 0x3801, foto.size.toLong(), "IMG_0001.JPG"))
                responder(id, Ptp.RC_OK)
            }
            0x101B -> {
                val off = ps[1].toInt(); val n = minOf(ps[2].toInt(), foto.size - off)
                responder(id, Ptp.RC_OK, foto.copyOfRange(off, off + n), cod)
            }
            0x9117 -> responder(id, Ptp.RC_OK)
            0x9153 -> {
                if (primeraVista) { primeraVista = false; responder(id, 0xA102) } else {
                    val jpg = ByteArray(5000) { (it % 251).toByte() }.also { it[0] = 0xff.toByte(); it[1] = 0xd8.toByte() }
                    val af = le(4, 16) + le(4, 8) + ByteArray(8)
                    responder(id, Ptp.RC_OK, af + le(4, (8 + jpg.size).toLong()) + le(4, 1) + jpg, cod)
                }
            }
            else -> responder(id, 0x2005)
        }
    }

    @Synchronized override fun recibir(max: Int, esperaMs: Int): ByteArray {
        val p = porEnviar.removeFirstOrNull() ?: return ByteArray(0)
        return if (p.size <= max) p else { porEnviar.addFirst(p.copyOfRange(max, p.size)); p.copyOfRange(0, max) }
    }

    override fun cerrar() { cerrada = true }
}
