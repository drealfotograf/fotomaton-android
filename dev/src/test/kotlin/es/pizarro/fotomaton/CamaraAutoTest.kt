package es.pizarro.fotomaton

import kotlinx.serialization.json.*
import java.io.File
import kotlin.test.*

class CamaraAutoTest {
    private class Falsa(val nombre: String, var ok: Boolean) : Camara {
        var vistas = 0
        override fun disponible() = ok
        override fun estado() = buildJsonObject { put("connected", ok); put("model", nombre); put("tarjeta", false) }
        override fun vista(): ByteArray { vistas++; return nombre.toByteArray() }
        override fun capturar(destino: File) { destino.writeText(nombre) }
    }

    private var t = 0L
    private var modo = ModoCamara.AUTO
    private fun auto(usb: Camara?, tablet: Camara?) = CamaraAuto(usb, tablet, { modo }, { t }, reposoMs = 30_000)
    private fun modelo(c: Camara) = c.estado()["model"]!!.jsonPrimitive.content
    private fun reserva(c: Camara) = c.estado()["reserva"]!!.jsonPrimitive.boolean

    @Test fun `con la USB conectada usa la USB y no hay reserva`() {
        val c = auto(Falsa("USB", true), Falsa("Tablet", true))
        assertEquals("USB", modelo(c)); assertFalse(reserva(c))
    }

    @Test fun `sin USB usa la de la tablet y avisa de reserva`() {
        val c = auto(Falsa("USB", false), Falsa("Tablet", true))
        assertEquals("Tablet", modelo(c)); assertTrue(reserva(c))
        assertEquals("Tablet", String(c.vista()))
    }

    @Test fun `si la USB se desconecta pasa a la tablet enseguida`() {
        val usb = Falsa("USB", true); val c = auto(usb, Falsa("Tablet", true))
        c.vista(); usb.ok = false
        assertEquals("Tablet", String(c.vista()))
    }

    @Test fun `al conectar la USB no se cambia a mitad de sesion, sino tras un rato sin usar`() {
        val usb = Falsa("USB", false); val c = auto(usb, Falsa("Tablet", true))
        c.vista(); usb.ok = true
        t += 10_000; assertEquals("Tablet", String(c.vista()))        // hay alguien usándola
        t += 29_000; assertEquals("Tablet", modelo(c))                // el estado no cuenta como uso, pero aún no pasó el reposo desde la última foto
        t += 31_000
        assertEquals("USB", modelo(c)); assertFalse(reserva(c))
        assertEquals("USB", String(c.vista()))
    }

    @Test fun `los modos solo usb y solo tablet`() {
        val c = auto(Falsa("USB", true), Falsa("Tablet", true))
        modo = ModoCamara.TABLET; assertEquals("Tablet", modelo(c)); assertFalse(reserva(c))
        modo = ModoCamara.USB; assertEquals("USB", modelo(c))
        val sinUsb = auto(Falsa("USB", false), Falsa("Tablet", true))
        assertFalse(sinUsb.estado()["connected"]!!.jsonPrimitive.boolean, "en modo USB sin cámara no se usa la de la tablet")
        assertFailsWith<CamaraError> { auto(null, null).vista() }
    }

    @Test fun `sin ninguna cámara el estado dice desconectada`() {
        val c = auto(Falsa("USB", false), null)
        assertFalse(c.estado()["connected"]!!.jsonPrimitive.boolean)
    }
}
