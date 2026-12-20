package fr.shellfox.pvemobile

import fr.shellfox.pvemobile.ui.VncKeys
import fr.shellfox.pvemobile.ui.getOpt
import fr.shellfox.pvemobile.ui.setOpt
import fr.shellfox.pvemobile.ui.sizeGb
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class VncKeysTest {
    @Test fun sequences() {
        val ev = VncKeys.text("l'a\n", ctrl = false) + VncKeys.tap("c", "", ctrl = true) + VncKeys.ctrlAltDel + VncKeys.tap("F2", "F2", alt = true)
        File(System.getProperty("java.io.tmpdir"), "vnckeys.js").writeText(VncKeys.js(ev))
        assertEquals(listOf("keydown", "keyup"), VncKeys.tap("a", "").map { it.first })
    }

    @Test fun options() {
        val n = "virtio=BC:24:11:00:00:01,bridge=vmbr0,firewall=1"
        assertEquals("virtio=BC:24:11:00:00:01,bridge=vmbr1,firewall=1,tag=20", setOpt(setOpt(n, "bridge", "vmbr1"), "tag", "20"))
        assertEquals("virtio=BC:24:11:00:00:01,bridge=vmbr0", setOpt(n, "firewall", null))
        assertEquals("vmbr0", getOpt(n, "bridge"))
        assertEquals(32.0, sizeGb("local-lvm:vm-100-disk-0,iothread=1,size=32G")!!, 0.01)
        assertEquals(0.5, sizeGb("local:100/vm.raw,size=512M")!!, 0.01)
    }
}
