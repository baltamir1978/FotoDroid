package es.altamirano.foto

import es.altamirano.foto.data.OpenTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Abrir desde otra app: de la URI de «Archivos» a la ruta, y la carpeta de alrededor. */
class OpenTargetTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun idDeArchivosARuta() {
        assertEquals("/storage/emulated/0/DCIM/Camera/a.jpg", OpenTarget.storagePath("primary:DCIM/Camera/a.jpg"))
        assertEquals("/storage/1A2B-3C4D/Fotos/b.mp4", OpenTarget.storagePath("1A2B-3C4D:Fotos/b.mp4"))
        assertEquals("/storage/emulated/0", OpenTarget.storagePath("primary:"))
        assertNull(OpenTarget.storagePath("sin-volumen"))
    }

    @Test fun tipoPorExtension() {
        assertEquals("image/jpeg" to false, OpenTarget.kindOf("IMG_1.JPG"))
        assertEquals("video/mp4" to true, OpenTarget.kindOf("v.mp4"))
        assertNull(OpenTarget.kindOf("notas.txt"))
    }

    @Test fun laCarpetaDeAlrededorDeLoMasNuevoALoMasViejo() {
        val dir = tmp.newFolder("Fotos")
        fun file(name: String, t: Long) = File(dir, name).apply { writeBytes(ByteArray(10)); setLastModified(t) }
        file("viejo.jpg", 1_000_000)
        file("nuevo.mp4", 3_000_000)
        file("medio.png", 2_000_000)
        file("notas.txt", 4_000_000)
        file(".oculto.jpg", 5_000_000)
        File(dir, "vacio.jpg").createNewFile()
        val l = OpenTarget.siblings(dir)
        assertEquals(listOf("nuevo.mp4", "medio.png", "viejo.jpg"), l.map { it.name })
        assertEquals(true, l[0].isVideo)
    }
}
