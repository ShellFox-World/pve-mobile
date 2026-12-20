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

class DemoLot4Test {
    private val c = PveClient(ServerConfig.demo())

    @Test fun materielRestaurationVm() = runBlocking {
        val g = c.resources().first { it.type == "qemu" && !it.template }
        c.updateConfig(g.node, GuestType.QEMU, g.vmid, mapOf("cores" to "6", "net0" to "virtio,bridge=vmbr1,tag=30"))
        val cfg = c.guestConfig(g.node, GuestType.QEMU, g.vmid)
        assertEquals("6", cfg.str("cores")); assertEquals("virtio,bridge=vmbr1,tag=30", cfg.str("net0"))
        c.resizeDisk(g.node, GuestType.QEMU, g.vmid, "scsi0", "+8G")
        val id = c.nextId()
        c.restoreBackup(g.node, GuestType.QEMU, id, "pbs-backup:backup/vm/${g.vmid}/x", null, force = false, unique = true, start = false)
        assertTrue(c.resources().any { it.vmid == id })
        val id2 = c.nextId()
        c.createVm(g.node, mapOf("vmid" to "$id2", "name" to "nouvelle", "cores" to "2", "memory" to "2048", "scsi0" to "local-lvm:32,iothread=1"))
        assertTrue(c.resources().any { it.vmid == id2 && it.name == "nouvelle" })
    }

    @Test fun pareFeuEtCluster() = runBlocking {
        val base = "/nodes/pve-alpha/qemu/101"
        val n = c.fwRules(base).size
        c.fwAddRule(base, mapOf("type" to "in", "action" to "ACCEPT", "proto" to "tcp", "dport" to "443", "enable" to "1"))
        assertEquals(n + 1, c.fwRules(base).size)
        c.fwToggleRule(base, 0, false); assertEquals(false, c.fwRules(base)[0].enabled)
        c.fwDeleteRule(base, 0); assertEquals(n, c.fwRules(base).size)
        c.fwSetOption(base, "enable", "1"); assertEquals("1", c.fwOptions(base).str("enable"))
        assertTrue(c.networkIfaces("pve-alpha").any { it.str("iface") == "vmbr0" })
        assertTrue(c.storageContent("pve-alpha", "local", "iso").isNotEmpty())
        assertTrue(c.haStatus().any { it.str("type") == "service" })
        assertEquals(1, c.replicationJobs().size)
        c.setBackupJobEnabled("backup-demo-1", false); assertEquals("0", c.backupJobs()[0].str("enabled"))
        assertTrue(runCatching { c.cephStatus() }.isFailure)
    }
}

class DemoLot5Test {
    private val c = PveClient(ServerConfig.demo())

    @Test fun agentDisquesJournal() = runBlocking {
        val vm = c.resources().first { it.type == "qemu" && it.isRunning }
        assertTrue(c.guestIps(vm.node, GuestType.QEMU, vm.vmid).first().startsWith("192.168.1."))
        assertNotNull(c.agentOsInfo(vm.node, vm.vmid)?.str("pretty-name"))
        assertEquals(1, c.agentFsInfo(vm.node, vm.vmid).size)
        val ct = c.resources().first { it.type == "lxc" && it.isRunning }
        assertTrue(c.guestIps(ct.node, GuestType.LXC, ct.vmid).isNotEmpty())
        assertEquals(3, c.nodeDisks("pve-alpha").size)
        assertEquals("FAILED", c.diskSmart("pve-alpha", "/dev/sdb").str("health"))
        assertEquals("DEGRADED", c.zfsPools("pve-alpha")[0].str("health"))
        assertTrue(c.journal("pve-alpha").size > 50)
        assertTrue(c.syslog("pve-alpha", service = "pveproxy").all { it.t.contains("pveproxy") })
    }

    @Test fun tagsNotesWol() = runBlocking {
        val g = c.resources().first { it.type == "lxc" }
        c.setTagsAndNotes(g.node, GuestType.LXC, g.vmid, listOf("web", "prod"), "Serveur web")
        val cfg = c.guestConfig(g.node, GuestType.LXC, g.vmid)
        assertEquals("web;prod", cfg.str("tags")); assertEquals("Serveur web", cfg.str("description"))
        assertEquals(listOf("a", "b", "c"), splitTags("a;b, c"))
        assertNull(c.nodeWolMac("pve-alpha"))
        c.setNodeWolMac("pve-alpha", "AA:BB:CC:DD:EE:FF"); assertEquals("AA:BB:CC:DD:EE:FF", c.nodeWolMac("pve-alpha"))
        assertEquals("AA:BB:CC:DD:EE:FF", c.wakeNode("pve-alpha"))
    }
}

class DemoLot6Test {
    private val c = PveClient(ServerConfig.demo())

    @Test fun utilisateursJetonsAcl() = runBlocking {
        assertEquals(3, c.users().size)
        c.setUserEnabled("stagiaire@pve", true)
        assertEquals(1, c.users().first { it.str("userid") == "stagiaire@pve" }.int("enable"))
        val secret = c.createToken("leo@pve", "tel", privsep = true, comment = "test")
        assertTrue(secret.length > 10)
        c.setAcl("/", "PVEAuditor", "tokens", "leo@pve!tel")
        assertTrue(c.acl().any { it.str("ugid") == "leo@pve!tel" && it.str("type") == "token" })
        c.setAcl("/", "PVEAuditor", "tokens", "leo@pve!tel", remove = true)
        assertFalse(c.acl().any { it.str("ugid") == "leo@pve!tel" })
        c.deleteToken("leo@pve", "tel")
        assertTrue(c.users().first { it.str("userid") == "leo@pve" }["tokens"].objects().isEmpty())
    }

    @Test fun certificatsEtRelanceSauvegarde() = runBlocking {
        val cert = servedCert(c.certificates("pve-beta"))!!
        assertTrue((cert.lng("notafter") - System.currentTimeMillis() / 1000) / 86400 < 30)
        assertEquals("notfound", c.subscription("pve-alpha").str("status"))
        val failed = c.clusterTasks().first { it.type == "vzdump" && it.status != "OK" }
        val args = c.vzdumpArgs(failed.node, failed.upid)!!
        assertEquals("pbs-backup", args["storage"]); assertEquals("snapshot", args["mode"]); assertEquals(failed.id, args["vmid"])
    }
}
