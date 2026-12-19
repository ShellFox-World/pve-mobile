package fr.shellfox.pvemobile

import java.util.Locale

/**
 * Traduction légère : le français est la langue de référence (clé), l'anglais est un dictionnaire.
 * tr("Démarrer %s ?", nom) → « Start %s? » si l'appli est en anglais.
 */
object I18n {
    @Volatile var english: Boolean = Locale.getDefault().language != "fr"

    fun apply(language: String) { // "auto" | "fr" | "en"
        english = when (language) { "fr" -> false; "en" -> true; else -> Locale.getDefault().language != "fr" }
    }

    val en: Map<String, String> = mapOf(
        " (RAM incluse)" to " (RAM included)",
        " : droits insuffisants (le shell du nœud est réservé à root@pam)." to ": insufficient permissions (the node shell is reserved for root@pam).",
        " · CPU " to " · CPU ", " · envoi impossible" to " · cannot send", " · modèle" to " · template",
        "%d j %d h" to "%dd %dh", "%d/%d actifs" to "%d/%d running",
        "%d/%d nœud(s) · %d/%d invité(s) actifs" to "%d/%d node(s) · %d/%d guest(s) running",
        "%d/%d nœuds · %d/%d actifs" to "%d/%d nodes · %d/%d running",
        "%s est de nouveau joignable" to "%s is reachable again", "%s injoignable" to "%s unreachable",
        "%s sur %s — %s" to "%s on %s — %s",
        "Accès refusé (%d). Le shell du nœud exige root@pam ; la console d'un conteneur exige le droit VM.Console." to
            "Access denied (%d). The node shell requires root@pam; a container console requires the VM.Console permission.",
        "Actifs" to "Running", "Actions du nœud" to "Node actions", "Activer le verrouillage" to "Enable app lock",
        "Ajoute un hôte Proxmox VE avec un token API (recommandé) ou un identifiant + mot de passe." to
            "Add a Proxmox VE host with an API token (recommended) or a username + password.",
        "Ajouter" to "Add", "Ajouter aux favoris" to "Add to favorites", "Ajouter le serveur de démo" to "Add the demo server",
        "Ajouter un serveur" to "Add a server", "Alertes" to "Alerts", "Alertes serveurs" to "Server alerts", "Annuler" to "Cancel",
        "Apparence" to "Appearance", "Arrêt" to "Stop", "Arrêt forcé" to "Force stop", "Arrêt forcé CT" to "CT force stop",
        "Arrêt forcé VM" to "VM force stop", "Arrêt forcé de %s ?" to "Force stop %s?", "Arrêt global" to "Stop all",
        "Arrêtés" to "Stopped", "Au démarrage" to "Start at boot",
        "Aucun mot de passe enregistré pour %s. Ajoute-le dans la fiche du serveur." to "No password saved for %s. Add it in the server settings.",
        "Aucun serveur" to "No server", "Aucun snapshot" to "No snapshot",
        "Aucun stockage de sauvegarde actif sur %s" to "No active backup storage on %s",
        "Aucun verrouillage d'écran n'est configuré sur ce téléphone." to "No screen lock is set up on this phone.",
        "Aucune connexion 2FA en attente" to "No pending 2FA login",
        "Aucune donnée n'est envoyée au développeur : l'appli ne parle qu'à vos serveurs." to "No data is sent to the developer: the app only talks to your servers.",
        "Aucune sauvegarde trouvée sur les stockages actifs du nœud" to "No backup found on the node's active storages",
        "Aucune tâche" to "No task", "Aucune tâche récente" to "No recent task", "Authentification" to "Authentication",
        "Automatique (langue du téléphone)" to "Automatic (phone language)", "CPU (%d cœurs)" to "CPU (%d cores)",
        "Ce QR code n'est pas un lien PVE Mobile (pvemobile://add?…)." to "This QR code is not a PVE Mobile link (pvemobile://add?…).",
        "Certificat non reconnu" to "Unknown certificate",
        "Certificat refusé : teste d'abord la connexion dans la fiche du serveur pour l'approuver." to "Certificate rejected: test the connection in the server settings first to approve it.",
        "Certificat épinglé : %s…" to "Pinned certificate: %s…", "Charge" to "Load", "Clavier" to "Keyboard",
        "Client Android open source pour Proxmox VE, par ShellFox. Appli non officielle, sans lien avec Proxmox Server Solutions GmbH." to
            "Open source Android client for Proxmox VE, by ShellFox. Unofficial app, not affiliated with Proxmox Server Solutions GmbH.",
        "Code 2FA refusé" to "2FA code rejected", "Code TOTP" to "TOTP code", "Code de double authentification requis" to "Two-factor code required",
        "Code source (GPL-3.0)" to "Source code (GPL-3.0)", "Commande envoyée à %s" to "Command sent to %s",
        "Commande, puis Entrée" to "Command, then Enter", "Confirmer" to "Confirm", "Connecté" to "Connected",
        "Connecté — Proxmox VE %s" to "Connected — Proxmox VE %s", "Connexion impossible : %s" to "Cannot connect: %s",
        "Connexion perdue : %s" to "Connection lost: %s", "Connexion…" to "Connecting…", "Console %s" to "Console %s",
        "Console VNC" to "VNC console", "Copie d'image" to "Image copy", "Couleurs du téléphone (Material You)" to "Phone colors (Material You)",
        "Créer" to "Create", "Disque" to "Disk", "Disque racine" to "Root disk", "Double authentification" to "Two-factor authentication",
        "Déconnecté" to "Disconnected", "Démarrage CT" to "CT start", "Démarrage VM" to "VM start", "Démarrage global" to "Start all",
        "Démarrer" to "Start", "Démarrer %s ?" to "Start %s?", "Désactiver le verrouillage" to "Disable app lock",
        "Déverrouiller" to "Unlock", "Déverrouiller PVE Mobile" to "Unlock PVE Mobile",
        "Empreinte, visage ou code du téléphone à l'ouverture et après 1 min en arrière-plan." to "Fingerprint, face or phone PIN when opening and after 1 min in the background.",
        "Enregistrer" to "Save", "Envoyer" to "Send", "Erreur" to "Error", "Erreur : %s" to "Error: %s",
        "Essayer sans serveur (mode démo)" to "Try without a server (demo mode)", "Extinction CT" to "CT shutdown", "Extinction VM" to "VM shutdown",
        "Extinction propre (ACPI / init)." to "Clean shutdown (ACPI / init).", "Faire confiance à ce certificat" to "Trust this certificate",
        "Fermer" to "Close", "Historique" to "History", "Historique indisponible : %s" to "History unavailable: %s", "Hors ligne" to "Offline",
        "Hôte / IP" to "Host / IP", "ID du token (après le !)" to "Token ID (after the !)", "Identifiants refusés" to "Credentials rejected",
        "Inclure la RAM" to "Include RAM", "Invités" to "Guests", "Invités (%d)" to "Guests (%d)", "Journal de tâche" to "Task log",
        "L'état actuel sera perdu et remplacé par celui du snapshot." to "The current state will be lost and replaced by the snapshot.",
        "La VM sera mise en pause en mémoire." to "The VM will be paused in memory.",
        "La console web de PVE n'accepte pas les tokens : le mot de passe sert seulement à ouvrir la console. Laisse vide pour qu'il soit demandé à chaque fois." to
            "The PVE web console does not accept tokens: the password is only used to open the console. Leave empty to be asked each time.",
        "La console web de Proxmox demande une session ; un token API ne suffit pas." to "The Proxmox web console requires a session; an API token is not enough.",
        "Lancer" to "Run", "Langue" to "Language", "Le %s va démarrer." to "The %s will start.",
        "Le certificat de %s a changé !" to "The certificate of %s has changed!",
        "Le nœud est à jour (d'après la dernière vérification)." to "The node is up to date (as of the last check).",
        "Le nœud sera éteint. Tu ne pourras pas le rallumer depuis l'appli (prévois l'IPMI/iLO ou le WoL)." to
            "The node will be shut down. You won't be able to power it on from the app (plan IPMI/iLO or WoL).",
        "Le snapshot sera supprimé définitivement." to "The snapshot will be permanently deleted.",
        "Les identifiants enregistrés seront effacés du téléphone." to "Saved credentials will be erased from the phone.",
        "Mettre à jour" to "Upgrade", "Migration CT" to "CT migration", "Migration VM" to "VM migration", "Mis à jour à " to "Updated at ",
        "Mise à jour de %s" to "Upgrading %s", "Mise à jour des paquets" to "Package update", "Mises à jour" to "Updates",
        "Mises à jour (%d)" to "Updates (%d)", "Mode démo" to "Demo mode",
        "Mode démo : la console graphique des VM n'est pas simulée. Le terminal des conteneurs et du nœud, lui, l'est." to
            "Demo mode: the VM graphical console is not simulated. The container and node terminal is.",
        "Modifier" to "Edit", "Modifier %s" to "Edit %s", "Modèles" to "Templates", "Mot de passe" to "Password",
        "Mot de passe (optionnel, pour la console)" to "Password (optional, for the console)", "Mot de passe de %s" to "Password for %s",
        "Mot de passe requis pour cette action" to "Password required for this action", "Nom" to "Name", "Nom (ex. Box2)" to "Name (e.g. Box2)",
        "Nom, VMID, tag…" to "Name, VMID, tag…", "Nouveau serveur" to "New server", "Nouveau snapshot" to "New snapshot", "Noyau" to "Kernel",
        "Nœud %s de retour" to "Node %s is back", "Nœud %s hors ligne" to "Node %s offline",
        "Nœud hors ligne, tâche ou sauvegarde en échec (toutes les 15 min)" to "Node offline, failed task or backup (every 15 min)",
        "Nœuds" to "Nodes", "Oublier le certificat" to "Forget the certificate", "Ouvrir la console" to "Open console",
        "PVE Mobile est verrouillé" to "PVE Mobile is locked", "Pas encore de données." to "No data yet.",
        "Politique de confidentialité" to "Privacy policy", "Pour générer le QR code, lance sur le nœud :" to "To generate the QR code, run on the node:",
        "Processeur" to "CPU model",
        "Proxmox utilise souvent un certificat auto-signé. Compare cette empreinte SHA-256 avec celle affichée dans PVE (Nœud → Système → Certificats)." to
            "Proxmox often uses a self-signed certificate. Compare this SHA-256 fingerprint with the one shown in PVE (Node → System → Certificates).",
        "RAM allouée" to "Allocated RAM", "Recharger" to "Reload", "Reconnecter" to "Reconnect", "Redémarrage CT" to "CT reboot",
        "Redémarrage VM" to "VM reboot", "Redémarrage propre." to "Clean reboot.", "Redémarrer" to "Reboot", "Redémarrer %s ?" to "Reboot %s?",
        "Refusé par Proxmox : %s" to "Rejected by Proxmox: %s",
        "Rempli depuis le QR code : vérifie puis enregistre." to "Filled from the QR code: check, then save.",
        "Reprendre" to "Resume", "Reprendre %s ?" to "Resume %s?", "Reprise VM" to "VM resume", "Reprise de l'exécution." to "Resume execution.",
        "Restauration snapshot CT" to "CT snapshot rollback", "Restauration snapshot VM" to "VM snapshot rollback", "Restaurer" to "Restore",
        "Restaurer « %s » ?" to "Restore “%s”?", "Retirer des favoris" to "Remove from favorites", "Retour" to "Back", "Réessayer" to "Retry",
        "Réglages" to "Settings", "Réseau ↓ entrant / ↑ sortant" to "Network ↓ in / ↑ out", "Réseau ↓/↑" to "Network ↓/↑",
        "Sauvegarde" to "Backup", "Sauvegarde en échec" to "Backup failed", "Sauvegarde lancée vers %s" to "Backup started to %s",
        "Sauvegarder" to "Back up", "Sauvegarder maintenant" to "Back up now", "Sauvegardes (%d)" to "Backups (%d)",
        "Scanne le QR code affiché par pve-mobile-qr sur ton nœud" to "Scan the QR code shown by pve-mobile-qr on your node",
        "Scanner un QR code" to "Scan a QR code", "Secret du token (UUID)" to "Token secret (UUID)", "Serveurs Proxmox" to "Proxmox servers",
        "Shell" to "Shell", "Shell %s" to "Shell %s", "ShellFox clair" to "ShellFox light", "ShellFox sombre" to "ShellFox dark",
        "ShellFox, selon le système" to "ShellFox, follow system",
        "Si la 2FA (TOTP) est activée, le code te sera demandé à la connexion. Les alertes en arrière-plan ne marchent qu'avec un token." to
            "If 2FA (TOTP) is enabled, you'll be asked for the code when connecting. Background alerts only work with a token.",
        "Snapshot CT" to "CT snapshot", "Snapshot VM" to "VM snapshot", "Snapshot en cours" to "Snapshot in progress", "Snapshots (%d)" to "Snapshots (%d)",
        "Stockage" to "Storage", "Suppression snapshot CT" to "CT snapshot deletion", "Suppression snapshot VM" to "VM snapshot deletion",
        "Supprimer" to "Delete", "Supprimer %s ?" to "Delete %s?", "Supprimer ce serveur" to "Delete this server", "Supprimer « %s » ?" to "Delete “%s”?",
        "Suspendre" to "Suspend", "Suspendre %s ?" to "Suspend %s?", "Suspendu" to "Suspended", "Suspension VM" to "VM suspend",
        "Sécurité" to "Security", "Terminal" to "Terminal", "Test en cours…" to "Testing…", "Tester la connexion" to "Test connection",
        "Token API" to "API token", "Touche ⟳ pour charger tes serveurs (token API ou démo)." to "Tap ⟳ to load your servers (API token or demo).",
        "Tous %d" to "All %d", "Tous les invités du nœud seront arrêtés puis relancés selon leur config." to "All guests on the node will be stopped, then restarted according to their config.",
        "Tâche en échec : %s" to "Task failed: %s", "Tâche lancée" to "Task started", "Tâches" to "Tasks", "Tâches récentes" to "Recent tasks",
        "Un faux cluster pour découvrir l'appli : rien n'est envoyé nulle part." to "A fake cluster to explore the app: nothing is sent anywhere.",
        "Uptime" to "Uptime", "Uptime %s" to "Uptime %s", "Utilisateur (user@realm)" to "User (user@realm)", "Valider" to "OK",
        "Verrou" to "Lock", "Verrouiller l'appli" to "Lock the app", "Version, confidentialité, code source" to "Version, privacy, source code",
        "Voir les %d paquets" to "Show all %d packages", "Vérification lancée (apt update)" to "Check started (apt update)", "Vérifier" to "Check",
        "injoignable" to "unreachable", "max" to "max", "session terminée" to "session ended",
        "{{guestname}} — depuis PVE Mobile" to "{{guestname}} — from PVE Mobile", "À propos" to "About",
        "Ça peut être un renouvellement normal… ou une interception. Vérifie l'empreinte dans PVE (Nœud → Système → Certificats) avant d'accepter." to
            "It may be a normal renewal… or an interception. Check the fingerprint in PVE (Node → System → Certificates) before accepting.",
        "Échap" to "Esc", "Équivaut à débrancher la prise : risque de perte de données." to "Like pulling the plug: risk of data loss.",
        "État" to "Status", "Éteindre" to "Shut down", "Éteindre %s ?" to "Shut down %s?", "⏎ Entrée" to "⏎ Enter", "★ Favoris" to "★ Favorites",
    )
}

/** Texte traduit (et formaté si des arguments sont fournis). */
fun tr(fr: String, vararg args: Any?): String {
    val s = if (I18n.english) I18n.en[fr] ?: fr else fr
    return if (args.isEmpty()) s else String.format(if (I18n.english) Locale.ENGLISH else Locale.FRANCE, s, *args)
}
