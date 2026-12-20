# PVE Mobile

[![Build](https://github.com/ShellFox-World/pve-mobile/actions/workflows/build.yml/badge.svg)](https://github.com/ShellFox-World/pve-mobile/actions/workflows/build.yml)
[![Licence GPL-3.0](https://img.shields.io/badge/licence-GPL--3.0-orange)](LICENSE)

Application Android (Kotlin + Jetpack Compose) pour gérer plusieurs serveurs **Proxmox VE** depuis le téléphone.
Un projet [ShellFox](https://shellfox.fr).

## Fonctions

- **Multi-serveurs** : liste avec état en direct (nœuds en ligne, invités actifs).
- **Nœuds** : CPU, RAM, swap, disque racine, charge, version PVE, noyau ; redémarrer / éteindre ; shell.
- **VM et LXC** : recherche par nom / VMID / tag, filtres ; démarrer, éteindre, redémarrer, suspendre, reprendre, arrêt forcé (avec confirmation).
- **Console** : noVNC pour les VM, xterm.js pour les LXC et le shell du nœud (console web de PVE dans une WebView).
- **Snapshots** : créer (avec ou sans RAM), restaurer, supprimer.
- **Sauvegardes** : liste par invité sur tous les stockages de sauvegarde actifs (PBS inclus), sauvegarde immédiate (vzdump, zstd).
- **Tâches** : tâches du cluster, journal en direct.
- **Stockage** : occupation de chaque stockage.
- **Alertes** (toutes les 15 min) : serveur injoignable, nœud hors ligne ou de retour, tâche ou sauvegarde en échec.

## Authentification

Pour chaque serveur, au choix :

| Mode | Utilisation |
|---|---|
| **Token API** (recommandé) | API + alertes en arrière-plan. Le mot de passe (optionnel) sert seulement à ouvrir la console, car la console web de PVE n'accepte pas les tokens. |
| **Mot de passe** | Ticket PVE classique, avec 2FA TOTP (code demandé à la connexion, ticket renouvelé toutes les ~100 min). Pas d'alertes en arrière-plan. |

Les identifiants sont stockés chiffrés (EncryptedSharedPreferences / Android Keystore).

### Créer un token (droits limités)

Sur le nœud, en root :

```bash
pveum user add mobile@pve --comment "PVE Mobile"
pveum role add MobileOps --privs "Sys.Audit,Sys.PowerMgmt,Sys.Console,VM.Audit,VM.PowerMgmt,VM.Console,VM.Snapshot,VM.Snapshot.Rollback,VM.Backup,Datastore.Audit,Datastore.AllocateSpace"
pveum acl modify / --users mobile@pve --roles MobileOps
pveum user token add mobile@pve app --privsep 0
```

Dans l'appli : utilisateur `mobile@pve`, ID du token `app`, secret = la valeur affichée (UUID).
Pour la console des VM/LXC, définis un mot de passe : `pveum passwd mobile@pve`.
Le shell du **nœud** est réservé à `root@pam` par Proxmox : pour l'utiliser, mets `root@pam` et son mot de passe dans la fiche du serveur.

## Certificats

Proxmox utilise souvent un certificat auto-signé. Au premier contact, l'appli affiche l'empreinte SHA-256 :
compare-la avec celle de PVE (*Nœud → Système → Certificats*) puis accepte. Elle est ensuite épinglée ;
si le certificat change, l'appli bloque et redemande. Un certificat valide (Let's Encrypt) passe sans question.

## Nouveautés 1.1 et 1.2

- **Thème ShellFox** sombre ou clair, ou couleurs du téléphone (Material You).
- **Verrouillage** par empreinte, visage ou code du téléphone.
- **Favoris** : les VM et conteneurs que tu utilises le plus, en tête de liste.
- **Graphiques d'historique** CPU, RAM et réseau (1 h, 24 h, 7 j, 30 j).
- **Mises à jour des nœuds** : paquets en attente, vérification et mise à jour dans le terminal.
- **Widget** d'écran d'accueil : état de tous tes serveurs.
- **Ajout d'un serveur par QR code**, généré sur le nœud :
  ```bash
  bash <(curl -fsSL https://raw.githubusercontent.com/ShellFox-World/pve-mobile/main/tools/pve-mobile-qr.sh)
  # --readonly : compte dédié en lecture seule ; --host : adresse à mettre dans le QR code
  ```
- **Français et anglais** (selon le téléphone, ou au choix dans les réglages).
- **Mode démo** : un faux cluster pour essayer l'appli sans serveur.

## Installer

- **Play Store** : bientôt (test fermé en cours).
- **APK** : onglet [Releases](https://github.com/ShellFox-World/pve-mobile/releases), à installer en autorisant les sources inconnues.

Android 10 minimum (minSdk 29), cible Android 16 (API 36).

## Compiler

```bash
./gradlew assembleRelease bundleRelease
```

Sans clé de signature, l'APK est signé avec la clé de debug : installable pour tester, pas publiable.
Pour une version signée, crée `keystore.properties` à la racine (ignoré par git) :

```properties
storeFile=C:/chemin/vers/upload-key.jks
storePassword=...
keyAlias=upload
keyPassword=...
```

En CI, la clé passe par les secrets `UPLOAD_KEYSTORE_B64`, `UPLOAD_KEYSTORE_PASSWORD`, `UPLOAD_KEY_ALIAS` et `UPLOAD_KEY_PASSWORD`.
Chaque tag `v*` publie l'APK dans les Releases.

## Licence

[GPL-3.0](LICENSE) © ShellFox

### Nouveautés 1.6

- **Santé de l'infrastructure** : un écran qui liste tout ce qui cloche sur tous les serveurs (nœuds, disques, pools ZFS, tâches ratées, stockages pleins, HA, certificats, mises à jour).
- **Utilisateurs et droits** : comptes, jetons API (création avec QR code d'ajout, lecture seule en un clic), permissions.
- **Console série** des VM (terminal texte natif via serial0).
- **Certificat, abonnement et dépôts** par nœud, alerte 30 jours avant l'expiration du certificat.
- **PBS avancé** : sauvegardes d'un groupe, protection, notes, suppression, vérification et élagage avec simulation.
- **Mode tablette** : liste à gauche, fiche à droite sur grand écran.
- **Sauvegarde de l'appli** : export/import chiffré (AES-256-GCM, PBKDF2) des serveurs, favoris et actions planifiées.
- **Notifications actionnables** : « Journal », « Réessayer » une sauvegarde ratée (même commande vzdump), « Réveiller » un nœud.

### Nouveautés 1.5

- **Recherche globale** sur tous les serveurs : nom, ID, #tag, nœud, et IP des invités allumés.
- **Dans l'invité** : IP (copiables), OS et occupation des systèmes de fichiers via l'agent QEMU ; IP des conteneurs.
- **Disques et ZFS** : santé SMART, usure des SSD, attributs critiques, état des pools et des vdevs.
- **Journal** du nœud : journal systemd ou syslog par service, filtre texte et « erreurs seulement ».
- **Actions groupées** : appui long sur un invité pour en sélectionner plusieurs, puis démarrer, éteindre ou snapshotter.
- **Tags et notes** : modification, suggestions, filtre par tag dans la liste.
- **Wake-on-LAN** : MAC de réveil enregistrée par nœud, bouton « Réveiller » sur un nœud hors ligne.
- **Raccourcis Android** vers les invités favoris (appui long sur l'icône) et tuile de réglages rapides.

### Nouveautés 1.4

- **Console VM au tactile** : barre de touches (Ctrl, Alt, Échap, Tab, flèches, F1-F12, Ctrl+Alt+Suppr), champ de saisie, plein écran paysage. Le flux VNC passe par l'appli (certificat épinglé).
- **Matériel** : cœurs, sockets, RAM, swap, démarrage auto, agent QEMU, agrandissement des disques, pont/VLAN/pare-feu des cartes réseau.
- **Restauration** d'une sauvegarde vzdump ou PBS, sur place ou vers un nouvel ID.
- **Pare-feu** du nœud et des invités : activation, règles (ajout, activation, suppression).
- **Nouvelle VM** depuis une ISO (Linux, Windows 11 avec UEFI/TPM, autre).
- **Stockage et réseau** : contenu des stockages, téléchargement d'ISO ou de modèle CT par URL, modèles CT officiels, interfaces réseau.
- **Ceph, HA et réplication** : santé Ceph, OSD, ressources HA, réplication avec « répliquer maintenant ».
- **Planificateur** : démarrer/éteindre/redémarrer/snapshotter à heure fixe (depuis le téléphone), tâches de sauvegarde du serveur et invités jamais sauvegardés.

### Nouveautés 1.3

- **App Store dans l'appli** : le catalogue de l'addon [pve-appstore](https://github.com/ShellFox-World/pve-appstore) (800+ applis), recherche, catégories, installation rapide ou en mode avancé (terminal).
- **Création, clonage, migration** : nouveau conteneur LXC depuis un modèle, clonage (complet ou lié depuis un modèle), migration à chaud entre nœuds.
- **Alertes instantanées** : PVE Mobile configure une cible webhook Proxmox (PVE 8.3+) vers un sujet [ntfy](https://ntfy.sh) ; l'appli ntfy affiche les alertes aussitôt.
- **Proxmox Backup Server** : ajoute un serveur PBS (port 8007) pour suivre datastores, groupes, GC, vérifications et tâches.
