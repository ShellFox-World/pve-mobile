package fr.shellfox.pvemobile

import fr.shellfox.pvemobile.api.*
import kotlinx.coroutines.runBlocking
import fr.shellfox.pvemobile.data.ServerConfig
import org.junit.Assert.*
import org.junit.Test

class DemoBackendTest {
    private val c = PveClient(ServerConfig.demo())

    @Test fun parcoursComplet() = runBlocking {
        assertTrue(c.version().startsWith("9.1"))
        val res = c.resources()
        assertEquals(2, res.count { it.type == "node" })
        assertTrue(res.count { it.type == "lxc" } >= 5)
        assertTrue(res.any { it.type == "storage" })
        val st = c.nodeStatus("pve-alpha")
        assertNotNull(st.obj("memory")); assertNotNull(st.obj("cpuinfo"))
        // actions
        val gitea = res.first { it.name == "gitea" }
        assertEquals("stopped", gitea.status)
        val upid = c.guestAction(gitea.node, GuestType.LXC, gitea.vmid, "start")
        assertTrue(upid.startsWith("UPID:"))
        assertEquals("running", c.guestStatus(gitea.node, GuestType.LXC, gitea.vmid).str("status"))
        assertEquals("OK", c.taskStatus(gitea.node, upid).str("exitstatus"))
        assertTrue(c.taskLog(gitea.node, upid).isNotEmpty())
        // snapshots
        c.createSnapshot("pve-alpha", GuestType.LXC, 201, "test", "un test", false)
        assertTrue(c.snapshots("pve-alpha", GuestType.LXC, 201).any { it.name == "test" })
        c.deleteSnapshot("pve-alpha", GuestType.LXC, 201, "test")
        assertFalse(c.snapshots("pve-alpha", GuestType.LXC, 201).any { it.name == "test" })
        // sauvegardes et tâches
        assertTrue(c.backups("pve-alpha", 201).isNotEmpty())
        val n = c.backups("pve-alpha", 201).size
        c.backupNow("pve-alpha", 201, "pbs-backup", "snapshot", "")
        assertEquals(n + 1, c.backups("pve-alpha", 201).size)
        assertTrue(c.clusterTasks().any { it.status?.startsWith("ERROR") == true })
        assertTrue(c.nodeTasks("pve-beta").isNotEmpty())
        assertTrue(c.storages("pve-alpha").size >= 3)
        assertNotNull(c.guestConfig("pve-alpha", GuestType.QEMU, 101).str("description"))
        assertTrue(c.rrd("/nodes/pve-alpha", "day").size > 50)
        assertTrue(c.rrd("/nodes/pve-alpha/lxc/201", "hour").first().containsKey("maxmem"))
        assertTrue(DemoBackend.shellRun("qm list", "pve-alpha").contains("opnsense"))
    }
}

class I18nTest {
    @org.junit.Test fun anglaisEtFormat() {
        I18n.english = true
        org.junit.Assert.assertEquals("Start web?", tr("Démarrer %s ?", "web"))
        org.junit.Assert.assertEquals("Settings", tr("Réglages"))
        org.junit.Assert.assertEquals("texte inconnu", tr("texte inconnu"))
        I18n.english = false
        org.junit.Assert.assertEquals("Démarrer web ?", tr("Démarrer %s ?", "web"))
    }
}

class DemoLot3Test {
    private val c = PveClient(ServerConfig.demo())

    @Test fun cloneMigrationCreation() = runBlocking {
        val id = c.nextId()
        assertTrue(id > 100)
        c.clone("pve-alpha", GuestType.LXC, 201, id, "copie", true, null)
        assertTrue(c.resources().any { it.vmid == id && it.name == "copie" })
        c.migrate("pve-alpha", GuestType.LXC, id, "pve-beta", false)
        assertEquals("pve-beta", c.resources().first { it.vmid == id }.node)
        val tpl = c.ctTemplates("pve-alpha")
        assertTrue(tpl.isNotEmpty())
        val id2 = c.nextId()
        c.createLxc("pve-alpha", mapOf("vmid" to "$id2", "hostname" to "neuf", "ostemplate" to tpl.first(), "rootfs" to "local-lvm:8", "start" to "1"))
        assertEquals("running", c.resources().first { it.vmid == id2 }.status)
    }

    @Test fun catalogueEtAlertes() = runBlocking {
        val cat = c.appStoreCatalog()!!
        assertTrue((cat["apps"] as kotlinx.serialization.json.JsonArray).size >= 5)
        assertNull(c.ntfyTarget())
        c.setupNtfy("https://ntfy.sh", "pvemobile-test123456", listOf("warning", "error"))
        assertNotNull(c.ntfyTarget()); assertNotNull(c.ntfyMatcher())
        c.testNtfy()
        c.setupNtfy("https://ntfy.sh", "pvemobile-test123456", listOf("error")) // mise à jour
        assertEquals("error", c.ntfyMatcher()!!.str("match-severity"))
        c.removeNtfy()
        assertNull(c.ntfyTarget())
    }
}
