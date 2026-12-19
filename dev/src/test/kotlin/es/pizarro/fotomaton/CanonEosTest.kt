package es.pizarro.fotomaton

import kotlinx.serialization.json.*
import java.io.File
import kotlin.test.*

class CanonEosTest {
    private fun eos(f: EosFalsa) = CanonEos(PtpSesion(f)).also { it.abrir() }

    @Test fun `abre la camara, la reconoce y elige la tarjeta como destino`() {
        val f = EosFalsa(); val c = eos(f)
        assertEquals("Canon EOS 5D Mark IV", c.info.modelo)
        assertTrue(c.guardaEnTarjeta)
        assertTrue("  set d11c=2" in f.operaciones, "destino = tarjeta (2), no la memoria (4): ${f.operaciones}")
        assertTrue(f.operaciones.indexOf("9114(1)") < f.operaciones.indexOf("9115(1)"))
    }

    @Test fun `rechaza lo que no es una Canon EOS`() {
        assertFailsWith<CamaraError> { eos(EosFalsa(modelo = "Nikon D850", vendor = 0x0a)) }
    }

    @Test fun `la imagen en directo espera a que la camara la tenga y saca el JPEG`() {
        val f = EosFalsa(); val c = eos(f)
        val v = c.vista()
        assertEquals(5000, v.size); assertEquals(0xff.toByte(), v[0])
        assertTrue("  set d1b1=1" in f.operaciones && "  set d1b0=2" in f.operaciones)
    }

    @Test fun `dispara en dos tiempos, deja la foto en la tarjeta y baja el JPEG entero`() {
        val f = EosFalsa(); val c = eos(f)
        val jpg = c.capturar()
        assertContentEquals(f.foto, jpg)
        val ops = f.operaciones.joinToString(" ")
        assertTrue(ops.indexOf("9128(1,0)") < ops.indexOf("9128(2,0)") && ops.indexOf("9128(2,0)") < ops.indexOf("9129(2)") && ops.indexOf("9129(2)") < ops.lastIndexOf("9129(1)"))
        assertEquals(3, f.operaciones.count { it.startsWith("101b") }, "2,6 MB se bajan en bloques de 1 MB")
        assertTrue(f.operaciones.none { it.startsWith("9117") || it.startsWith("100b") }, "con tarjeta no se borra ni se avisa de transferencia")
    }

    @Test fun `sin tarjeta usa la memoria y avisa de que la transferencia termino`() {
        val f = EosFalsa(conTarjeta = false); val c = eos(f)
        assertFalse(c.guardaEnTarjeta)
        assertContentEquals(f.foto, c.capturar())
        assertTrue(f.operaciones.any { it.startsWith("9117") })
    }

    @Test fun `CamaraUsb conecta al usarla, guarda la foto y cuenta lo de la tarjeta`() {
        val f = EosFalsa()
        val c = CamaraUsb({ f }, { true })
        val dest = File.createTempFile("foto", ".jpg")
        c.capturar(dest)
        assertContentEquals(f.foto, dest.readBytes()); dest.delete()
        val e = c.estado()
        assertTrue(e["connected"]!!.jsonPrimitive.boolean && e["tarjeta"]!!.jsonPrimitive.boolean)
        assertEquals("5dm4", e["perfil"]!!.jsonObject["id"]!!.jsonPrimitive.content)
    }

    @Test fun `si la camara USB falla se considera no disponible un rato y luego se reintenta`() {
        var t = 0L; var n = 0
        val c = CamaraUsb({ n++; throw java.io.IOException("USB") }, { true }, reloj = { t })
        assertTrue(c.disponible())
        assertFailsWith<CamaraError> { c.vista() }
        assertFalse(c.disponible())
        t += 16_000; assertTrue(c.disponible())
    }

    @Test fun `sin camara enchufada no esta disponible`() {
        val c = CamaraUsb({ null }, { false })
        assertFalse(c.disponible())
        assertFalse(c.estado()["connected"]!!.jsonPrimitive.boolean)
    }
}
